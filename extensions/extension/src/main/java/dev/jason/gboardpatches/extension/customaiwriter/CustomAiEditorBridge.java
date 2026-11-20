package dev.jason.gboardpatches.extension.customaiwriter;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

import dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter;

/** Safe, generation-guarded InputConnection bridge for reading, replacing, and undoing text. */
public final class CustomAiEditorBridge {
    private static final int MAX_FALLBACK_SURROUNDING = 8192;

    public enum Scope {
        SELECTION,
        FULL_FIELD,
        SURROUNDING
    }

    public static final class CaptureResult {
        public final boolean blockedPassword;
        public final TextSnapshot snapshot;

        private CaptureResult(boolean blockedPassword, TextSnapshot snapshot) {
            this.blockedPassword = blockedPassword;
            this.snapshot = snapshot;
        }

        static CaptureResult passwordBlocked() {
            return new CaptureResult(true, null);
        }

        static CaptureResult empty() {
            return new CaptureResult(false, null);
        }

        static CaptureResult of(TextSnapshot snapshot) {
            return new CaptureResult(false, snapshot);
        }
    }

    public static final class TextSnapshot {
        public final long generation;
        public final Scope scope;
        public final String originalText;
        public final int beforeLength;
        public final int afterLength;
        public final int fullLength;

        TextSnapshot(long generation, Scope scope, String originalText,
                int beforeLength, int afterLength, int fullLength) {
            this.generation = generation;
            this.scope = scope;
            this.originalText = originalText;
            this.beforeLength = beforeLength;
            this.afterLength = afterLength;
            this.fullLength = fullLength;
        }
    }

    public static final class VocabularySelectionCapture {
        public final String rawText;
        public final String query;
        public final String leadingSpaces;
        public final String trailingSpaces;
        public final int selStart;
        public final int selEnd;

        VocabularySelectionCapture(
                String rawText,
                String query,
                String leadingSpaces,
                String trailingSpaces,
                int selStart,
                int selEnd) {
            this.rawText = rawText;
            this.query = query;
            this.leadingSpaces = leadingSpaces;
            this.trailingSpaces = trailingSpaces;
            this.selStart = selStart;
            this.selEnd = selEnd;
        }
    }

    public static final class UndoRecord {
        public final long generation;
        public final Scope scope;
        public final String originalText;
        public final String appliedText;

        UndoRecord(long generation, Scope scope, String originalText, String appliedText) {
            this.generation = generation;
            this.scope = scope;
            this.originalText = originalText;
            this.appliedText = appliedText;
        }
    }

    private WeakReference<InputMethodService> serviceRef = new WeakReference<InputMethodService>(null);
    private long generation = 0L;

    public void begin(InputMethodService service) {
        generation++;
        serviceRef = new WeakReference<InputMethodService>(service);
    }

    public void end() {
        generation++;
        serviceRef.clear();
    }

    public long currentGeneration() {
        return generation;
    }

    public InputMethodService service() {
        return serviceRef.get();
    }

    public Context context() {
        InputMethodService service = serviceRef.get();
        return service == null ? null : service.getApplicationContext();
    }

    public FrameLayout findInputAreaHost() {
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return null;
        }
        try {
            Dialog windowDialog = service.getWindow();
            Window window = windowDialog == null ? null : windowDialog.getWindow();
            View decor = window == null ? null : window.getDecorView();
            if (decor == null) {
                return null;
            }
            View inputArea = decor.findViewById(android.R.id.inputArea);
            if (inputArea instanceof FrameLayout frame) {
                return frame;
            }
            if (decor instanceof FrameLayout frame) {
                return frame;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    public CaptureResult captureText() {
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return CaptureResult.empty();
        }
        EditorInfo info = service.getCurrentInputEditorInfo();
        if (isPasswordEditor(info)) {
            return CaptureResult.passwordBlocked();
        }
        InputConnection connection = service.getCurrentInputConnection();
        if (connection == null) {
            return CaptureResult.empty();
        }
        return captureFromConnection(connection, generation);
    }

    static CaptureResult captureFromConnection(InputConnection connection, long gen) {
        try {
            CharSequence selected = connection.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                String value = selected.toString();
                if (!value.trim().isEmpty()) {
                    return CaptureResult.of(new TextSnapshot(
                            gen, Scope.SELECTION, value, 0, 0, value.length()));
                }
            }

            ExtractedTextRequest request = new ExtractedTextRequest();
            request.flags = 0;
            request.hintMaxChars = MAX_FALLBACK_SURROUNDING * 2;
            request.hintMaxLines = 200;
            ExtractedText extracted = connection.getExtractedText(request, 0);
            if (extracted != null && extracted.text != null) {
                String full = extracted.text.toString();
                if (!full.trim().isEmpty()) {
                    return CaptureResult.of(new TextSnapshot(
                            gen, Scope.FULL_FIELD, full, 0, 0, full.length()));
                }
            }

            CharSequence before = connection.getTextBeforeCursor(MAX_FALLBACK_SURROUNDING, 0);
            CharSequence after = connection.getTextAfterCursor(MAX_FALLBACK_SURROUNDING, 0);
            String beforeStr = before == null ? "" : before.toString();
            String afterStr = after == null ? "" : after.toString();
            String combined = beforeStr + afterStr;
            if (!combined.trim().isEmpty()) {
                return CaptureResult.of(new TextSnapshot(
                        gen, Scope.SURROUNDING, combined,
                        beforeStr.length(), afterStr.length(), combined.length()));
            }
        } catch (Throwable ignored) {
            return CaptureResult.empty();
        }
        return CaptureResult.empty();
    }

    public UndoRecord applyReplacement(TextSnapshot snapshot, String replacement) {
        if (snapshot == null || replacement == null || snapshot.generation != generation) {
            return null;
        }
        InputMethodService service = serviceRef.get();
        if (service == null || isPasswordEditor(service.getCurrentInputEditorInfo())) {
            return null;
        }
        InputConnection connection = service.getCurrentInputConnection();
        if (connection == null) {
            return null;
        }
        boolean applied = applyToConnection(connection, snapshot, replacement);
        if (!applied) {
            return null;
        }
        return new UndoRecord(generation, snapshot.scope, snapshot.originalText, replacement);
    }

    static boolean applyToConnection(InputConnection connection, TextSnapshot snapshot,
            String replacement) {
        try {
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                if (snapshot.scope == Scope.SELECTION) {
                    CharSequence currentSelection = connection.getSelectedText(0);
                    if (currentSelection != null && currentSelection.length() > 0) {
                        return connection.commitText(replacement, 1);
                    }
                    // Selection was cleared; fall through to deleteSurroundingText if needed.
                }
                if (snapshot.scope == Scope.FULL_FIELD) {
                    boolean selectedAll = connection.setSelection(0, snapshot.fullLength);
                    if (!selectedAll) {
                        connection.performContextMenuAction(android.R.id.selectAll);
                    }
                    return connection.commitText(replacement, 1);
                }
                if (snapshot.scope == Scope.SURROUNDING) {
                    connection.deleteSurroundingText(snapshot.beforeLength, snapshot.afterLength);
                    return connection.commitText(replacement, 1);
                }
                return connection.commitText(replacement, 1);
            } finally {
                connection.endBatchEdit();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Captures the currently selected text in the host app and immediately collapses the host
     * selection to its end offset so Android dismisses the host app's floating Cut/Copy/Paste
     * menu before the Vocabulary sheet opens.
     */
    public static VocabularySelectionCapture captureAndClearSelection(
            InputConnection hostConnection,
            EditorInfo info) {
        return captureAndClearSelection(hostConnection, info, true);
    }

    public static VocabularySelectionCapture captureAndClearSelection(
            InputConnection targetConnection,
            EditorInfo info,
            boolean unwrapHost) {
        if (targetConnection == null || isPasswordEditor(info)) {
            return null;
        }
        InputConnection ic = unwrapHost
                ? NotesInputConnectionRouter.unwrapHost(targetConnection)
                : targetConnection;
        if (ic == null) {
            return null;
        }
        try {
            CharSequence sel = ic.getSelectedText(0);
            if (sel == null || sel.length() == 0) {
                return null;
            }
            String raw = sel.toString();
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            int firstNonSpace = 0;
            while (firstNonSpace < raw.length()
                    && Character.isWhitespace(raw.charAt(firstNonSpace))) {
                firstNonSpace++;
            }
            int lastNonSpace = raw.length();
            while (lastNonSpace > firstNonSpace
                    && Character.isWhitespace(raw.charAt(lastNonSpace - 1))) {
                lastNonSpace--;
            }
            String leading = raw.substring(0, firstNonSpace);
            String trailing = raw.substring(lastNonSpace);

            int selStart = -1;
            int selEnd = -1;
            try {
                ExtractedTextRequest req = new ExtractedTextRequest();
                req.flags = 0;
                req.hintMaxChars = MAX_FALLBACK_SURROUNDING * 2;
                req.hintMaxLines = 200;
                ExtractedText extracted = ic.getExtractedText(req, 0);
                if (extracted != null
                        && extracted.selectionStart >= 0
                        && extracted.selectionEnd >= 0
                        && extracted.selectionStart != extracted.selectionEnd) {
                    selStart = Math.min(extracted.selectionStart, extracted.selectionEnd);
                    selEnd = Math.max(extracted.selectionStart, extracted.selectionEnd);
                }
            } catch (Throwable ignored) {
                // Fall back to commit-same-text selection collapse below.
            }

            // Immediately collapse host selection to dismiss the host Cut/Copy/Paste ActionMode.
            ic.beginBatchEdit();
            try {
                ic.finishComposingText();
                if (selEnd >= 0) {
                    ic.setSelection(selEnd, selEnd);
                } else {
                    ic.commitText(raw, 1);
                }
            } finally {
                ic.endBatchEdit();
            }

            return new VocabularySelectionCapture(
                    raw, trimmed, leading, trailing, selStart, selEnd);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public UndoRecord commitVocabularyWord(
            InputConnection preferredHostConnection,
            VocabularySelectionCapture selectionCapture,
            String word) {
        if (word == null || word.isEmpty()) {
            return null;
        }
        InputMethodService service = serviceRef.get();
        if (service != null && isPasswordEditor(service.getCurrentInputEditorInfo())) {
            return null;
        }
        InputConnection connection;
        if (NotesInputConnectionRouter.isOverrideActive()) {
            // Route into the active in-IME editor (e.g. Keyboard Notes) rather than unwrapping
            // to the underlying host app input field.
            InputConnection routed = service != null ? service.getCurrentInputConnection() : null;
            connection = routed != null
                    ? routed
                    : NotesInputConnectionRouter.activeFieldInputConnection();
        } else {
            // Prefer the live host InputConnection in case the host refreshed its IC after ActionMode closed.
            InputConnection liveHost = service != null
                    ? NotesInputConnectionRouter.unwrapHost(service.getCurrentInputConnection())
                    : null;
            connection = liveHost != null
                    ? liveHost
                    : (preferredHostConnection != null
                            ? NotesInputConnectionRouter.unwrapHost(preferredHostConnection)
                            : null);
        }
        if (connection == null) {
            return null;
        }
        try {
            boolean replaced = false;
            String committedText = word;
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                if (selectionCapture != null) {
                    String replacement = selectionCapture.leadingSpaces
                            + word
                            + selectionCapture.trailingSpaces;
                    CharSequence liveSel = connection.getSelectedText(0);
                    if (liveSel != null && liveSel.length() > 0) {
                        if (!connection.commitText(replacement, 1)) {
                            return null;
                        }
                        replaced = true;
                        committedText = replacement;
                    } else {
                        int rawLen = selectionCapture.rawText.length();
                        CharSequence before = connection.getTextBeforeCursor(rawLen, 0);
                        if (before != null && selectionCapture.rawText.contentEquals(before)) {
                            connection.deleteSurroundingText(rawLen, 0);
                            if (!connection.commitText(replacement, 1)) {
                                return null;
                            }
                            replaced = true;
                            committedText = replacement;
                        } else if (selectionCapture.selStart >= 0
                                && selectionCapture.selEnd > selectionCapture.selStart
                                && connection.setSelection(
                                        selectionCapture.selStart, selectionCapture.selEnd)) {
                            CharSequence reselected = connection.getSelectedText(0);
                            if (reselected != null
                                    && selectionCapture.rawText.contentEquals(reselected)) {
                                if (!connection.commitText(replacement, 1)) {
                                    return null;
                                }
                                replaced = true;
                                committedText = replacement;
                            } else {
                                // External text changed; fall back cleanly to insert at end.
                                connection.setSelection(
                                        selectionCapture.selEnd, selectionCapture.selEnd);
                                if (!connection.commitText(word, 1)) {
                                    return null;
                                }
                            }
                        } else {
                            if (!connection.commitText(word, 1)) {
                                return null;
                            }
                        }
                    }
                } else {
                    if (!connection.commitText(word, 1)) {
                        return null;
                    }
                }
            } finally {
                connection.endBatchEdit();
            }
            return new UndoRecord(
                    generation,
                    Scope.SELECTION,
                    replaced ? selectionCapture.rawText : "",
                    committedText);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean undo(UndoRecord record) {
        if (record == null || record.generation != generation) {
            return false;
        }
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return false;
        }
        InputConnection connection = service.getCurrentInputConnection();
        if (connection == null) {
            return false;
        }
        return undoOnConnection(connection, record);
    }

    static boolean undoOnConnection(InputConnection connection, UndoRecord record) {
        try {
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                if (record.scope == Scope.FULL_FIELD) {
                    boolean selected = connection.setSelection(0, record.appliedText.length());
                    if (!selected) {
                        connection.performContextMenuAction(android.R.id.selectAll);
                    }
                    return connection.commitText(record.originalText, 1);
                }
                CharSequence before = connection.getTextBeforeCursor(record.appliedText.length(), 0);
                if (before != null && record.appliedText.contentEquals(before)) {
                    boolean deleted = connection.deleteSurroundingText(
                            record.appliedText.length(), 0);
                    if (record.originalText == null || record.originalText.isEmpty()) {
                        return deleted;
                    }
                    return connection.commitText(record.originalText, 1);
                }
                return false;
            } finally {
                connection.endBatchEdit();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean copyToClipboard(String text) {
        InputMethodService service = serviceRef.get();
        if (service == null || text == null || text.isEmpty()) {
            return false;
        }
        try {
            ClipboardManager clipboard = service.getSystemService(ClipboardManager.class);
            if (clipboard == null) {
                return false;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("AI Suggestion", text));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isPasswordEditor(EditorInfo info) {
        if (info == null) {
            return false;
        }
        int inputType = info.inputType;
        int clazz = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (clazz == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        }
        if (clazz == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }
}
