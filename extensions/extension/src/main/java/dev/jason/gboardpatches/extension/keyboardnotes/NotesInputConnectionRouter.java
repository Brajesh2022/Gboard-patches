package dev.jason.gboardpatches.extension.keyboardnotes;

import android.text.Editable;
import android.text.Selection;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;

import java.util.WeakHashMap;

/**
 * Dynamic InputConnectionWrapper that seamlessly redirects Gboard's typing, swipe, predictions,
 * backspace, Enter, and voice input to our in-IME note EditText while open, and immediately
 * switches back to the host app (e.g. WhatsApp) on close — with zero Activity launches.
 */
public final class NotesInputConnectionRouter extends InputConnectionWrapper {
    public interface SelectionSyncCallback {
        void onSelectionChanged(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                int candidatesStart, int candidatesEnd);
    }

    /** Immutable snapshot of an active in-IME editor route so nested sheets can restore it. */
    public static final class ActiveFieldState {
        public final InImeEditText field;
        public final InputConnection inputConnection;
        public final EditorInfo editorInfo;
        final Runnable onNextFieldAction;
        final SelectionSyncCallback selectionSyncCallback;

        ActiveFieldState(
                InImeEditText field,
                InputConnection inputConnection,
                EditorInfo editorInfo,
                Runnable onNextFieldAction,
                SelectionSyncCallback selectionSyncCallback) {
            this.field = field;
            this.inputConnection = inputConnection;
            this.editorInfo = editorInfo;
            this.onNextFieldAction = onNextFieldAction;
            this.selectionSyncCallback = selectionSyncCallback;
        }
    }

    private static final Object LOCK = new Object();
    private static final WeakHashMap<InputConnection, NotesInputConnectionRouter> ROUTER_BY_HOST =
            new WeakHashMap<InputConnection, NotesInputConnectionRouter>();

    private static InImeEditText activeField;
    private static InputConnection activeFieldIc;
    private static EditorInfo activeEditorInfo;
    private static Runnable onNextFieldAction;
    private static SelectionSyncCallback selectionSyncCallback;
    private static Runnable hostTypingListener;
    private static int lastSyncedSelStart = -1;
    private static int lastSyncedSelEnd = -1;

    private final InputConnection hostTarget;

    private NotesInputConnectionRouter(InputConnection hostTarget, InputConnection initialTarget) {
        super(initialTarget, true);
        this.hostTarget = hostTarget;
    }

    public static InputConnection wrap(InputConnection raw) {
        synchronized (LOCK) {
            if (raw instanceof NotesInputConnectionRouter existing) {
                existing.syncTargetLocked();
                return existing;
            }
            if (raw == null) {
                if (activeFieldIc == null) {
                    return null;
                }
                return new NotesInputConnectionRouter(null, activeFieldIc);
            }
            NotesInputConnectionRouter router = ROUTER_BY_HOST.get(raw);
            if (router == null) {
                InputConnection target = activeFieldIc != null ? activeFieldIc : raw;
                router = new NotesInputConnectionRouter(raw, target);
                ROUTER_BY_HOST.put(raw, router);
            } else {
                router.syncTargetLocked();
            }
            return router;
        }
    }

    public static EditorInfo wrapEditorInfo(EditorInfo raw) {
        synchronized (LOCK) {
            return activeEditorInfo != null ? activeEditorInfo : raw;
        }
    }

    public static InputConnection unwrapHost(InputConnection maybeWrapped) {
        if (maybeWrapped instanceof NotesInputConnectionRouter router) {
            return router.hostTarget;
        }
        return maybeWrapped;
    }

    public static boolean isOverrideActive() {
        synchronized (LOCK) {
            return activeField != null && activeFieldIc != null;
        }
    }

    public static EditorInfo activeEditorInfo() {
        synchronized (LOCK) {
            return activeEditorInfo;
        }
    }

    public static InputConnection activeFieldInputConnection() {
        synchronized (LOCK) {
            return activeFieldIc;
        }
    }

    public static ActiveFieldState snapshotActiveField() {
        synchronized (LOCK) {
            if (activeField == null || activeFieldIc == null) {
                return null;
            }
            return new ActiveFieldState(
                    activeField,
                    activeFieldIc,
                    activeEditorInfo,
                    onNextFieldAction,
                    selectionSyncCallback);
        }
    }

    public static boolean restoreActiveField(ActiveFieldState state) {
        return restoreActiveField(state, true);
    }

    public static boolean restoreActiveField(ActiveFieldState state, boolean requireAttached) {
        if (state == null || state.field == null || state.inputConnection == null
                || (requireAttached && !state.field.isAttachedToWindow())) {
            clearEditorField();
            return false;
        }
        InputConnection outgoingIc;
        int selStart = Math.max(0, state.field.getSelectionStart());
        int selEnd = Math.max(0, state.field.getSelectionEnd());
        synchronized (LOCK) {
            outgoingIc = activeFieldIc;
            activeField = state.field;
            activeFieldIc = state.inputConnection;
            activeEditorInfo = state.editorInfo;
            onNextFieldAction = state.onNextFieldAction;
            selectionSyncCallback = state.selectionSyncCallback;
            lastSyncedSelStart = selStart;
            lastSyncedSelEnd = selEnd;
            for (NotesInputConnectionRouter router : ROUTER_BY_HOST.values()) {
                if (router != null) {
                    router.setTarget(state.inputConnection);
                }
            }
        }
        if (outgoingIc != null && outgoingIc != state.inputConnection) {
            try {
                outgoingIc.finishComposingText();
            } catch (Throwable ignored) {
                // Best-effort cleanup.
            }
        }
        try {
            state.field.setActiveField(true);
        } catch (Throwable ignored) {
            // Best-effort cursor activation.
        }
        if (state.selectionSyncCallback != null) {
            Editable editable = state.field.getText();
            int compStart = editable != null
                    ? BaseInputConnection.getComposingSpanStart(editable) : -1;
            int compEnd = editable != null
                    ? BaseInputConnection.getComposingSpanEnd(editable) : -1;
            state.selectionSyncCallback.onSelectionChanged(
                    0, 0, selStart, selEnd, compStart, compEnd);
        }
        return true;
    }

    public static EditorInfo attachEditorField(InImeEditText field, Runnable onNextField,
            SelectionSyncCallback syncCallback) {
        if (field == null) {
            clearEditorField();
            return null;
        }
        EditorInfo info = new EditorInfo();
        InputConnection ic = field.onCreateInputConnection(info);
        if (ic == null) {
            ic = new BaseInputConnection(field, true);
        }
        int selStart = Math.max(0, field.getSelectionStart());
        int selEnd = Math.max(0, field.getSelectionEnd());
        if (info.packageName == null && field.getContext() != null) {
            info.packageName = field.getContext().getPackageName();
        }
        info.privateImeOptions = null;
        info.initialSelStart = selStart;
        info.initialSelEnd = selEnd;
        synchronized (LOCK) {
            activeField = field;
            activeFieldIc = ic;
            activeEditorInfo = info;
            onNextFieldAction = onNextField;
            selectionSyncCallback = syncCallback;
            lastSyncedSelStart = selStart;
            lastSyncedSelEnd = selEnd;
            for (NotesInputConnectionRouter router : ROUTER_BY_HOST.values()) {
                if (router != null) {
                    router.setTarget(ic);
                }
            }
        }
        if (syncCallback != null) {
            syncCallback.onSelectionChanged(0, 0, selStart, selEnd, -1, -1);
        }
        return info;
    }

    public static void setOnHostTypingListener(Runnable listener) {
        synchronized (LOCK) {
            hostTypingListener = listener;
        }
    }

    public static void clearEditorField() {
        InputConnection previousFieldIc;
        synchronized (LOCK) {
            previousFieldIc = activeFieldIc;
            activeField = null;
            activeFieldIc = null;
            activeEditorInfo = null;
            onNextFieldAction = null;
            selectionSyncCallback = null;
            lastSyncedSelStart = -1;
            lastSyncedSelEnd = -1;
            for (NotesInputConnectionRouter router : ROUTER_BY_HOST.values()) {
                if (router != null && router.hostTarget != null) {
                    router.setTarget(router.hostTarget);
                }
            }
        }
        if (previousFieldIc != null) {
            try {
                previousFieldIc.finishComposingText();
            } catch (Throwable ignored) {
                // Best-effort cleanup.
            }
        }
    }

    public static void notifyFieldCursorMoved(InImeEditText field, int selStart, int selEnd) {
        SelectionSyncCallback callback;
        int prevStart;
        int prevEnd;
        synchronized (LOCK) {
            if (field == null || field != activeField || selectionSyncCallback == null) {
                return;
            }
            if (selStart == lastSyncedSelStart && selEnd == lastSyncedSelEnd) {
                return;
            }
            prevStart = lastSyncedSelStart >= 0 ? lastSyncedSelStart : selStart;
            prevEnd = lastSyncedSelEnd >= 0 ? lastSyncedSelEnd : selEnd;
            lastSyncedSelStart = selStart;
            lastSyncedSelEnd = selEnd;
            callback = selectionSyncCallback;
        }
        Editable editable = field.getText();
        int compStart = editable != null ? BaseInputConnection.getComposingSpanStart(editable) : -1;
        int compEnd = editable != null ? BaseInputConnection.getComposingSpanEnd(editable) : -1;
        callback.onSelectionChanged(prevStart, prevEnd, selStart, selEnd, compStart, compEnd);
    }

    private void syncTargetLocked() {
        InputConnection desired = activeFieldIc != null ? activeFieldIc : hostTarget;
        if (desired != null) {
            setTarget(desired);
        }
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        boolean result = super.commitText(text, newCursorPosition);
        if (text != null && text.length() > 0) {
            notifyHostTypingIfNeeded();
        }
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        boolean result = super.setComposingText(text, newCursorPosition);
        if (text != null && text.length() > 0) {
            notifyHostTypingIfNeeded();
        }
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean finishComposingText() {
        boolean result = super.finishComposingText();
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        boolean result = super.deleteSurroundingText(beforeLength, afterLength);
        if (beforeLength > 0 || afterLength > 0) {
            notifyHostTypingIfNeeded();
        }
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        boolean result = super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
        if (beforeLength > 0 || afterLength > 0) {
            notifyHostTypingIfNeeded();
        }
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean setSelection(int start, int end) {
        boolean result = super.setSelection(start, end);
        syncActiveFieldIfNeeded();
        return result;
    }

    @Override
    public boolean performEditorAction(int editorAction) {
        InImeEditText field;
        Runnable nextField;
        synchronized (LOCK) {
            field = activeField;
            nextField = onNextFieldAction;
        }
        if (field == null) {
            return super.performEditorAction(editorAction);
        }
        if (nextField != null) {
            nextField.run();
            return true;
        }
        insertNewline(field);
        return true;
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        InImeEditText field;
        Runnable nextField;
        synchronized (LOCK) {
            field = activeField;
            nextField = onNextFieldAction;
        }
        if (field == null) {
            if (isTypingKeyDown(event)) {
                notifyHostTypingIfNeeded();
            }
            return super.sendKeyEvent(event);
        }
        if (event == null) {
            return false;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return true;
        }
        return handleKeyDown(field, event, nextField);
    }

    static boolean handleKeyDown(InImeEditText field, KeyEvent event, Runnable onNextField) {
        Editable text = field.getText();
        if (text == null) {
            return false;
        }
        int keyCode = event.getKeyCode();
        int start = Math.max(0, field.getSelectionStart());
        int end = Math.max(0, field.getSelectionEnd());
        int selMin = Math.min(start, end);
        int selMax = Math.max(start, end);

        if (keyCode == KeyEvent.KEYCODE_DEL) {
            BaseInputConnection.removeComposingSpans(text);
            if (selMax > selMin) {
                text.delete(selMin, selMax);
                Selection.setSelection(text, selMin);
            } else if (selMin > 0) {
                int deleteStart = Character.isLowSurrogate(text.charAt(selMin - 1)) && selMin > 1
                        ? selMin - 2 : selMin - 1;
                text.delete(deleteStart, selMin);
                Selection.setSelection(text, deleteStart);
            }
            notifyFieldCursorMoved(field, field.getSelectionStart(), field.getSelectionEnd());
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
            BaseInputConnection.removeComposingSpans(text);
            if (selMax > selMin) {
                text.delete(selMin, selMax);
                Selection.setSelection(text, selMin);
            } else if (selMax < text.length()) {
                int deleteEnd = Character.isHighSurrogate(text.charAt(selMax))
                        && selMax + 1 < text.length() ? selMax + 2 : selMax + 1;
                text.delete(selMax, deleteEnd);
                Selection.setSelection(text, selMax);
            }
            notifyFieldCursorMoved(field, field.getSelectionStart(), field.getSelectionEnd());
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            BaseInputConnection.removeComposingSpans(text);
            if (onNextField != null) {
                onNextField.run();
            } else {
                insertNewline(field);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            int next = Math.max(0, selMin - 1);
            Selection.setSelection(text, next);
            notifyFieldCursorMoved(field, next, next);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int next = Math.min(text.length(), selMax + 1);
            Selection.setSelection(text, next);
            notifyFieldCursorMoved(field, next, next);
            return true;
        }
        int unicode = event.getUnicodeChar();
        if (unicode != 0 && !Character.isISOControl(unicode)) {
            BaseInputConnection.removeComposingSpans(text);
            String inserted = new String(Character.toChars(unicode));
            text.replace(selMin, selMax, inserted);
            int next = selMin + inserted.length();
            Selection.setSelection(text, next);
            notifyFieldCursorMoved(field, next, next);
            return true;
        }
        return false;
    }

    private static void insertNewline(InImeEditText field) {
        Editable text = field.getText();
        if (text == null) {
            return;
        }
        int start = Math.max(0, field.getSelectionStart());
        int end = Math.max(0, field.getSelectionEnd());
        int selMin = Math.min(start, end);
        int selMax = Math.max(start, end);
        text.replace(selMin, selMax, "\n");
        int next = selMin + 1;
        Selection.setSelection(text, next);
        notifyFieldCursorMoved(field, next, next);
    }

    private static void syncActiveFieldIfNeeded() {
        InImeEditText field;
        synchronized (LOCK) {
            field = activeField;
        }
        if (field != null) {
            notifyFieldCursorMoved(field, field.getSelectionStart(), field.getSelectionEnd());
        }
    }

    private static void notifyHostTypingIfNeeded() {
        Runnable listener;
        synchronized (LOCK) {
            if (activeField != null || hostTypingListener == null) {
                return;
            }
            listener = hostTypingListener;
            hostTypingListener = null;
        }
        try {
            listener.run();
        } catch (Throwable ignored) {
            // Never propagate listener failures into Gboard's InputConnection.
        }
    }

    private static boolean isTypingKeyDown(KeyEvent event) {
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_DEL
                || code == KeyEvent.KEYCODE_FORWARD_DEL
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                || code == KeyEvent.KEYCODE_SPACE) {
            return true;
        }
        int unicode = event.getUnicodeChar();
        return unicode != 0 && !Character.isISOControl(unicode);
    }
}
