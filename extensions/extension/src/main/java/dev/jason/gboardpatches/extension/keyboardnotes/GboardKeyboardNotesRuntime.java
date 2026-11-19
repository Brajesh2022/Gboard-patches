package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lifecycle and interaction coordinator for Keyboard Notes inside Gboard. */
public final class GboardKeyboardNotesRuntime {
    private static final long INSERT_TOAST_MS = 2_000L;
    private static final long DELETE_UNDO_TOAST_MS = 3_500L;
    private static final long NOTICE_TOAST_MS = 2_000L;

    private static final NotesEditorBridge BRIDGE = new NotesEditorBridge();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Runnable pendingToastDismiss;
    private static GboardInImeNoteSheet activeNoteSheet;
    private static boolean suppressingSyntheticRestart;

    private GboardKeyboardNotesRuntime() {
    }

    public static boolean isSuppressingSyntheticRestart() {
        return suppressingSyntheticRestart;
    }

    public static void runWithSyntheticRestartGuard(Runnable action) {
        if (action == null) {
            return;
        }
        boolean previous = suppressingSyntheticRestart;
        suppressingSyntheticRestart = true;
        try {
            action.run();
        } finally {
            suppressingSyntheticRestart = previous;
        }
    }

    public static void start(Object receiver) {
        if (suppressingSyntheticRestart) {
            return;
        }
        end();
        try {
            if (receiver instanceof InputMethodService ime) {
                BRIDGE.begin(ime);
            }
        } catch (Throwable ignored) {
            end();
        }
    }

    public static void end() {
        if (suppressingSyntheticRestart) {
            return;
        }
        try {
            cancelToastDismiss();
            if (Looper.myLooper() == Looper.getMainLooper()) {
                dismissNoteSheetSilently(false);
            } else {
                MAIN.post(() -> dismissNoteSheetSilently(false));
            }
            NotesInputConnectionRouter.clearEditorField();
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (host != null && Looper.myLooper() == Looper.getMainLooper()) {
                GboardNotesPanelView.dismiss(host);
            } else if (host != null) {
                MAIN.post(() -> {
                    try {
                        GboardNotesPanelView.dismiss(host);
                    } catch (Throwable ignored) {
                        // Ignore detached teardown.
                    }
                });
            }
            BRIDGE.end();
        } catch (Throwable ignored) {
            // Lifecycle teardown must never throw into Gboard.
        }
    }

    public static InputConnection wrapInputConnection(InputConnection original) {
        try {
            return NotesInputConnectionRouter.wrap(original);
        } catch (Throwable ignored) {
            return original;
        }
    }

    public static EditorInfo wrapEditorInfo(EditorInfo original) {
        try {
            return NotesInputConnectionRouter.wrapEditorInfo(original);
        } catch (Throwable ignored) {
            return original;
        }
    }

    static void markReopenAfterEditor() {
        // Retained for standalone Settings Activity compatibility; IME flow is purely in-window.
    }

    static void clearReopenAfterEditor() {
        // Retained for standalone Settings Activity compatibility; IME flow is purely in-window.
    }

    public static void onAccessPointClicked() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(GboardKeyboardNotesRuntime::onAccessPointClicked);
                return;
            }
            Context context = BRIDGE.context();
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (context == null || host == null) {
                return;
            }
            GboardKeyboardNotesSettings.Snapshot settings =
                    GboardKeyboardNotesSettings.snapshot(context);
            if (!settings.enabled) {
                return;
            }
            if (GboardNotesPanelView.isShowing(host)) {
                dismissPanel(host);
                return;
            }
            if (activeNoteSheet != null && activeNoteSheet.isShowing()) {
                dismissNoteSheetSilently(true);
                return;
            }
            // Single-tap Notes icon opens a blank note directly above Gboard with zero Activity jump.
            openInImeEditor(context, host, null);
        } catch (Throwable ignored) {
            // Access Point callbacks must fail closed.
        }
    }

    private static void openInImeEditor(Context context, FrameLayout host, String noteId) {
        dismissNoteSheetSilently(false);
        dismissPanel(host);
        InputMethodService ime = BRIDGE.service();
        if (ime == null) {
            return;
        }
        KeyboardNote existing = noteId != null
                ? GboardKeyboardNotesSettings.snapshot(context).findNote(noteId) : null;
        activeNoteSheet = GboardInImeNoteSheet.show(
                context,
                ime,
                host,
                existing,
                new GboardInImeNoteSheet.Listener() {
                    @Override
                    public void onOpenNotesMenu() {
                        activeNoteSheet = null;
                        GboardKeyboardNotesSettings.Snapshot refreshed =
                                GboardKeyboardNotesSettings.snapshot(context);
                        openPanel(host, context, refreshed, false);
                    }

                    @Override
                    public void onCloseToKeyboard() {
                        activeNoteSheet = null;
                    }

                    @Override
                    public void onDeleted() {
                        activeNoteSheet = null;
                        GboardKeyboardNotesSettings.Snapshot refreshed =
                                GboardKeyboardNotesSettings.snapshot(context);
                        openPanel(host, context, refreshed, false);
                        showTimedToast(host, "Note deleted", null, null, NOTICE_TOAST_MS);
                    }
                });
    }

    private static void dismissNoteSheetSilently(boolean restoreHostKeyboard) {
        GboardInImeNoteSheet sheet = activeNoteSheet;
        activeNoteSheet = null;
        if (sheet != null) {
            try {
                sheet.saveAndDismissSilently(restoreHostKeyboard);
            } catch (Throwable ignored) {
                // Safe teardown.
            }
        }
    }

    private static void openPanel(FrameLayout host, Context context,
            GboardKeyboardNotesSettings.Snapshot settings, boolean animate) {
        GboardNotesPanelView.show(
                host,
                settings,
                Collections.<String>emptyList(),
                createPanelListener(host, context),
                animate);
    }

    private static GboardNotesPanelView.PanelListener createPanelListener(
            FrameLayout host, Context context) {
        return new GboardNotesPanelView.PanelListener() {
            @Override
            public void onDismiss() {
                dismissPanel(host);
            }

            @Override
            public void onCreateNew() {
                openInImeEditor(context, host, null);
            }

            @Override
            public void onCaptureField() {
                NotesEditorBridge.CaptureResult capture = BRIDGE.captureFieldText();
                if (capture.blockedPassword) {
                    showTimedToast(host, "Disabled in password fields", null, null,
                            NOTICE_TOAST_MS);
                    return;
                }
                if (!capture.hasText()) {
                    showTimedToast(host, "No text to save", null, null, NOTICE_TOAST_MS);
                    return;
                }
                KeyboardNote created = KeyboardNote.createNew(
                        "", capture.text, false, System.currentTimeMillis());
                GboardKeyboardNotesSettings.upsertNote(context, created);
                GboardKeyboardNotesSettings.Snapshot refreshed =
                        GboardKeyboardNotesSettings.snapshot(context);
                openPanel(host, context, refreshed, false);
                showTimedToast(host, "Saved to Notes", null, null, NOTICE_TOAST_MS);
            }

            @Override
            public void onEdit(KeyboardNote note) {
                openInImeEditor(context, host, note.id);
            }

            @Override
            public void onInsertNotes(List<KeyboardNote> orderedNotes) {
                String text = KeyboardNote.joinForInsert(orderedNotes);
                if (text.isEmpty()) {
                    return;
                }
                NotesEditorBridge.InsertUndoRecord undo = BRIDGE.insertText(text);
                if (undo == null) {
                    showTimedToast(host, "Could not insert", "Copy", () -> {
                        if (BRIDGE.copyToClipboard(text)) {
                            showTimedToast(host, "Copied", null, null, NOTICE_TOAST_MS);
                        }
                    }, 2_800L);
                    return;
                }
                GboardKeyboardNotesSettings.Snapshot latest =
                        GboardKeyboardNotesSettings.snapshot(context);
                if (latest.closeAfterInsert) {
                    dismissPanel(host);
                    return;
                }
                int count = orderedNotes.size();
                String message = count > 1 ? "Inserted " + count + " notes" : "Inserted";
                showTimedToast(host, message, "Undo", () -> BRIDGE.undoInsert(undo),
                        INSERT_TOAST_MS);
            }

            @Override
            public void onSetPinnedNotes(List<KeyboardNote> orderedNotes, boolean pinned) {
                List<String> ids = extractIds(orderedNotes);
                GboardKeyboardNotesSettings.setPinnedForNotes(context, ids, pinned);
                GboardKeyboardNotesSettings.Snapshot refreshed =
                        GboardKeyboardNotesSettings.snapshot(context);
                openPanel(host, context, refreshed, false);
                showTimedToast(host, pinned ? "Pinned" : "Unpinned", null, null, NOTICE_TOAST_MS);
            }

            @Override
            public void onCopyNotes(List<KeyboardNote> orderedNotes) {
                String text = KeyboardNote.joinForCopy(orderedNotes);
                if (BRIDGE.copyToClipboard(text)) {
                    int count = orderedNotes.size();
                    String message = count > 1 ? "Copied " + count + " notes" : "Copied";
                    showTimedToast(host, message, null, null, NOTICE_TOAST_MS);
                }
            }

            @Override
            public void onDeleteNotes(List<KeyboardNote> orderedNotes) {
                List<String> ids = extractIds(orderedNotes);
                GboardKeyboardNotesSettings.BatchDeleteResult deleted =
                        GboardKeyboardNotesSettings.deleteNotes(context, ids);
                if (deleted == null) {
                    return;
                }
                GboardKeyboardNotesSettings.Snapshot refreshed =
                        GboardKeyboardNotesSettings.snapshot(context);
                openPanel(host, context, refreshed, false);
                String message = deleted.removedCount > 1
                        ? deleted.removedCount + " notes deleted"
                        : "Note deleted";
                showTimedToast(host, message, "Undo", () -> {
                    GboardKeyboardNotesSettings.saveNotes(context, deleted.previousNotes);
                    GboardKeyboardNotesSettings.Snapshot restored =
                            GboardKeyboardNotesSettings.snapshot(context);
                    openPanel(host, context, restored, false);
                }, DELETE_UNDO_TOAST_MS);
            }
        };
    }

    private static List<String> extractIds(List<KeyboardNote> notes) {
        List<String> ids = new ArrayList<String>();
        if (notes != null) {
            for (KeyboardNote note : notes) {
                if (note != null && note.id != null) {
                    ids.add(note.id);
                }
            }
        }
        return ids;
    }

    private static void showTimedToast(FrameLayout host, String message, String actionLabel,
            Runnable onAction, long durationMs) {
        cancelToastDismiss();
        GboardNotesPanelView.showToast(host, message, actionLabel, onAction);
        pendingToastDismiss = () -> {
            try {
                GboardNotesPanelView.dismissToast(host);
            } catch (Throwable ignored) {
                // Ignore detached host.
            }
        };
        MAIN.postDelayed(pendingToastDismiss, durationMs);
    }

    private static void dismissPanel(FrameLayout host) {
        cancelToastDismiss();
        GboardNotesPanelView.dismiss(host);
    }

    private static void cancelToastDismiss() {
        if (pendingToastDismiss != null) {
            MAIN.removeCallbacks(pendingToastDismiss);
            pendingToastDismiss = null;
        }
    }
}
