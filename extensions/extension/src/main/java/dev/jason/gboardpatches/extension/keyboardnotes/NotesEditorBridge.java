package dev.jason.gboardpatches.extension.keyboardnotes;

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

/**
 * Generation-guarded InputConnection bridge for inserting notes, undoing inserts,
 * and safely capturing selected/full-field text while blocking password editors.
 */
public final class NotesEditorBridge {
    private static final int MAX_CAPTURE_CHARS = 8192;

    public static final class InsertUndoRecord {
        public final long generation;
        public final String insertedText;

        InsertUndoRecord(long generation, String insertedText) {
            this.generation = generation;
            this.insertedText = insertedText;
        }
    }

    public static final class CaptureResult {
        public final boolean blockedPassword;
        public final String text;

        private CaptureResult(boolean blockedPassword, String text) {
            this.blockedPassword = blockedPassword;
            this.text = text;
        }

        static CaptureResult passwordBlocked() {
            return new CaptureResult(true, "");
        }

        static CaptureResult empty() {
            return new CaptureResult(false, "");
        }

        static CaptureResult of(String value) {
            return new CaptureResult(false, value == null ? "" : value);
        }

        public boolean hasText() {
            return !blockedPassword && text != null && !text.trim().isEmpty();
        }
    }

    private WeakReference<InputMethodService> serviceRef =
            new WeakReference<InputMethodService>(null);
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

    public InsertUndoRecord insertText(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return null;
        }
        InputConnection connection =
                NotesInputConnectionRouter.unwrapHost(service.getCurrentInputConnection());
        if (connection == null) {
            return null;
        }
        if (!commitToConnection(connection, text)) {
            return null;
        }
        return new InsertUndoRecord(generation, text);
    }

    static boolean commitToConnection(InputConnection connection, String text) {
        if (connection == null || text == null || text.isEmpty()) {
            return false;
        }
        try {
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                return connection.commitText(text, 1);
            } finally {
                connection.endBatchEdit();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean undoInsert(InsertUndoRecord record) {
        if (record == null || record.generation != generation) {
            return false;
        }
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return false;
        }
        InputConnection connection =
                NotesInputConnectionRouter.unwrapHost(service.getCurrentInputConnection());
        if (connection == null) {
            return false;
        }
        return undoOnConnection(connection, record);
    }

    static boolean undoOnConnection(InputConnection connection, InsertUndoRecord record) {
        if (connection == null || record == null || record.insertedText == null
                || record.insertedText.isEmpty()) {
            return false;
        }
        try {
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                CharSequence before = connection.getTextBeforeCursor(
                        record.insertedText.length(), 0);
                if (before != null && record.insertedText.contentEquals(before)) {
                    return connection.deleteSurroundingText(record.insertedText.length(), 0);
                }
                return false;
            } finally {
                connection.endBatchEdit();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public CaptureResult captureFieldText() {
        InputMethodService service = serviceRef.get();
        if (service == null) {
            return CaptureResult.empty();
        }
        EditorInfo info = service.getCurrentInputEditorInfo();
        if (isPasswordEditor(info)) {
            return CaptureResult.passwordBlocked();
        }
        InputConnection connection =
                NotesInputConnectionRouter.unwrapHost(service.getCurrentInputConnection());
        if (connection == null) {
            return CaptureResult.empty();
        }
        return captureFromConnection(connection);
    }

    static CaptureResult captureFromConnection(InputConnection connection) {
        if (connection == null) {
            return CaptureResult.empty();
        }
        try {
            CharSequence selected = connection.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                String value = selected.toString();
                if (!value.trim().isEmpty()) {
                    return CaptureResult.of(value);
                }
            }

            ExtractedTextRequest request = new ExtractedTextRequest();
            request.flags = 0;
            request.hintMaxChars = MAX_CAPTURE_CHARS * 2;
            request.hintMaxLines = 200;
            ExtractedText extracted = connection.getExtractedText(request, 0);
            if (extracted != null && extracted.text != null) {
                String full = extracted.text.toString();
                if (!full.trim().isEmpty()) {
                    return CaptureResult.of(full);
                }
            }

            CharSequence before = connection.getTextBeforeCursor(MAX_CAPTURE_CHARS, 0);
            CharSequence after = connection.getTextAfterCursor(MAX_CAPTURE_CHARS, 0);
            String combined = (before == null ? "" : before.toString())
                    + (after == null ? "" : after.toString());
            if (!combined.trim().isEmpty()) {
                return CaptureResult.of(combined);
            }
        } catch (Throwable ignored) {
            return CaptureResult.empty();
        }
        return CaptureResult.empty();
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
            clipboard.setPrimaryClip(ClipData.newPlainText("Note", text));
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
