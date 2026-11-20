package dev.jason.gboardpatches.extension.customaiwriter;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import dev.jason.gboardpatches.extension.keyboardnotes.GboardKeyboardNotesRuntime;
import dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter;

/** Lifecycle and single-flight execution coordinator for Custom AI Writing Tools. */
public final class GboardCustomAiWriterRuntime {
    private static final long NO_ISSUES_DISMISS_MS = 1_400L;
    private static final long UNDO_DISMISS_MS = 3_500L;
    private static final long NOTICE_DISMISS_MS = 2_400L;

    private static final CustomAiEditorBridge BRIDGE = new CustomAiEditorBridge();
    private static final GeminiApiClient CLIENT = new GeminiApiClient();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "gboard-custom-ai-writer");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicLong REQUEST_SEQ = new AtomicLong(0L);

    private static GeminiApiClient.CancellationHandle activeRequest;
    private static CustomAiVocabularySheet activeVocabularySheet;
    private static Runnable pendingAutoDismiss;

    private GboardCustomAiWriterRuntime() {
    }

    public static void start(Object receiver) {
        if (GboardKeyboardNotesRuntime.isSuppressingSyntheticRestart()) {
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
        if (GboardKeyboardNotesRuntime.isSuppressingSyntheticRestart()) {
            return;
        }
        try {
            cancelActiveRequest();
            cancelAutoDismiss();
            if (Looper.myLooper() == Looper.getMainLooper()) {
                dismissVocabularySheetSilently(false);
            } else {
                MAIN.post(() -> dismissVocabularySheetSilently(false));
            }
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (host != null && Looper.myLooper() == Looper.getMainLooper()) {
                CustomAiOverlayView.dismiss(host);
            } else if (host != null) {
                MAIN.post(() -> {
                    try {
                        CustomAiOverlayView.dismiss(host);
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

    public static void onCollectiveButtonClicked() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(GboardCustomAiWriterRuntime::onCollectiveButtonClicked);
                return;
            }
            Context context = BRIDGE.context();
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (context == null || host == null) {
                return;
            }
            GboardCustomAiWriterSettings.Snapshot settings =
                    GboardCustomAiWriterSettings.snapshot(context);
            if (!settings.enabled) {
                return;
            }
            if (CustomAiOverlayView.isShowingPromptPicker(host)) {
                dismissOverlay(host);
                return;
            }
            cancelActiveRequest();
            cancelAutoDismiss();
            dismissVocabularySheetSilently(true);
            CustomAiOverlayView.showPromptPicker(host, settings.prompts,
                    new CustomAiOverlayView.PromptPickerListener() {
                        @Override
                        public void onPromptSelected(CustomAiPrompt prompt) {
                            runPrompt(prompt.id);
                        }

                        @Override
                        public void onDismiss() {
                            dismissOverlay(host);
                        }
                    });
        } catch (Throwable ignored) {
            // Access Point click callbacks must fail closed.
        }
    }

    public static void onPromptButtonClicked(String promptId) {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(() -> onPromptButtonClicked(promptId));
                return;
            }
            dismissVocabularySheetSilently(true);
            runPrompt(promptId);
        } catch (Throwable ignored) {
            // Access Point click callbacks must fail closed.
        }
    }

    public static void onVocabularyButtonClicked() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                MAIN.post(GboardCustomAiWriterRuntime::onVocabularyButtonClicked);
                return;
            }
            if (activeVocabularySheet != null && activeVocabularySheet.isShowing()) {
                dismissVocabularySheetSilently(true);
                return;
            }
            Context context = BRIDGE.context();
            InputMethodService ime = BRIDGE.service();
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (context == null || ime == null || host == null) {
                return;
            }
            GboardCustomAiWriterSettings.Snapshot settings =
                    GboardCustomAiWriterSettings.snapshot(context);
            if (!settings.enabled || !settings.showVocabularyButton) {
                return;
            }
            cancelActiveRequest();
            cancelAutoDismiss();
            CustomAiOverlayView.dismiss(host);

            if (CustomAiEditorBridge.isPasswordEditor(ime.getCurrentInputEditorInfo())) {
                showTransientStatus(host, "Disabled in password fields", null, null,
                        NOTICE_DISMISS_MS);
                return;
            }
            if (settings.providerSpec.requiresApiKey && settings.apiKey.isEmpty()) {
                showTransientStatus(host,
                        "Add " + settings.providerSpec.displayName + " API key in Settings",
                        null, null, NOTICE_DISMISS_MS);
                return;
            }
            if (settings.effectiveBaseUrl.isEmpty()) {
                showTransientStatus(host, "Set custom endpoint URL in Settings", null, null,
                        NOTICE_DISMISS_MS);
                return;
            }

            activeVocabularySheet = CustomAiVocabularySheet.show(
                    context,
                    ime,
                    host,
                    CLIENT,
                    EXECUTOR,
                    new CustomAiVocabularySheet.Listener() {
                        @Override
                        public void onWordAccepted(
                                InputConnection hostConnection,
                                CustomAiEditorBridge.VocabularySelectionCapture selectionCapture,
                                String word) {
                            activeVocabularySheet = null;
                            CustomAiEditorBridge.UndoRecord undo = BRIDGE.commitVocabularyWord(
                                    hostConnection, selectionCapture, word);
                            if (undo == null) {
                                showTransientStatus(host, "Could not insert word", "Copy", () -> {
                                    BRIDGE.copyToClipboard(word);
                                    showTransientStatus(host, "Copied", null, null,
                                            NO_ISSUES_DISMISS_MS);
                                }, 3_000L);
                                return;
                            }
                            GboardCustomAiWriterSettings.Snapshot latest =
                                    GboardCustomAiWriterSettings.snapshot(context);
                            if (latest.showUndoChip) {
                                boolean replaced = undo.originalText != null
                                        && !undo.originalText.isEmpty();
                                showUndoPill(
                                        host,
                                        replaced ? "Replaced" : "Inserted",
                                        undo);
                            }
                        }

                        @Override
                        public void onDismissed() {
                            activeVocabularySheet = null;
                        }
                    });
        } catch (Throwable ignored) {
            // Access Point click callbacks must fail closed.
        }
    }

    private static void dismissVocabularySheetSilently(boolean restoreHostKeyboard) {
        CustomAiVocabularySheet sheet = activeVocabularySheet;
        activeVocabularySheet = null;
        if (sheet != null) {
            try {
                sheet.dismissSilently(restoreHostKeyboard);
            } catch (Throwable ignored) {
                // Best-effort cleanup.
            }
        }
    }

    private static void runPrompt(String promptId) {
        Context context = BRIDGE.context();
        FrameLayout host = BRIDGE.findInputAreaHost();
        if (context == null || host == null) {
            return;
        }
        GboardCustomAiWriterSettings.Snapshot settings =
                GboardCustomAiWriterSettings.snapshot(context);
        if (!settings.enabled) {
            return;
        }
        CustomAiPrompt prompt = settings.findPrompt(promptId);
        if (prompt == null) {
            return;
        }
        cancelActiveRequest();
        cancelAutoDismiss();

        if (settings.providerSpec.requiresApiKey && settings.apiKey.isEmpty()) {
            showTransientStatus(host,
                    "Add " + settings.providerSpec.displayName + " API key in Settings",
                    null, null, NOTICE_DISMISS_MS);
            return;
        }
        if (settings.effectiveBaseUrl.isEmpty()) {
            showTransientStatus(host, "Set custom endpoint URL in Settings", null, null,
                    NOTICE_DISMISS_MS);
            return;
        }

        CustomAiEditorBridge.CaptureResult capture = BRIDGE.captureText();
        if (capture.blockedPassword) {
            showTransientStatus(host, "Disabled in password fields", null, null,
                    NOTICE_DISMISS_MS);
            return;
        }
        if (capture.snapshot == null) {
            showTransientStatus(host, "No text to check", null, null, NOTICE_DISMISS_MS);
            return;
        }

        final CustomAiEditorBridge.TextSnapshot snapshot = capture.snapshot;
        final long requestId = REQUEST_SEQ.incrementAndGet();
        final GeminiApiClient.CancellationHandle cancellation =
                new GeminiApiClient.CancellationHandle();
        activeRequest = cancellation;

        CustomAiOverlayView.showLoading(host, prompt.name, () -> {
            cancellation.cancel();
            dismissOverlay(host);
        });

        EXECUTOR.execute(() -> {
            GeminiApiClient.GenerationResult result = CLIENT.generate(
                    settings.providerSpec,
                    settings.effectiveBaseUrl,
                    settings.apiKey,
                    settings.model,
                    prompt,
                    snapshot.originalText,
                    settings.thinkingMode,
                    cancellation);
            MAIN.post(() -> handleResult(requestId, settings, prompt, snapshot, result));
        });
    }

    private static void handleResult(
            long requestId,
            GboardCustomAiWriterSettings.Snapshot settings,
            CustomAiPrompt prompt,
            CustomAiEditorBridge.TextSnapshot snapshot,
            GeminiApiClient.GenerationResult result) {
        try {
            if (requestId != REQUEST_SEQ.get() || snapshot.generation != BRIDGE.currentGeneration()) {
                return;
            }
            FrameLayout host = BRIDGE.findInputAreaHost();
            if (host == null) {
                return;
            }
            if (result.errorKind == GeminiApiClient.ErrorKind.CANCELLED) {
                dismissOverlay(host);
                return;
            }
            if (!result.success) {
                boolean retryable = result.errorKind == GeminiApiClient.ErrorKind.RATE_LIMITED
                        || result.errorKind == GeminiApiClient.ErrorKind.OFFLINE
                        || result.errorKind == GeminiApiClient.ErrorKind.TIMEOUT
                        || result.errorKind == GeminiApiClient.ErrorKind.API_ERROR;
                CustomAiOverlayView.showStatusPill(
                        host,
                        result.errorMessage.isEmpty() ? "Request failed" : result.errorMessage,
                        retryable ? "Retry" : null,
                        retryable ? () -> runPrompt(prompt.id) : null,
                        () -> dismissOverlay(host));
                scheduleAutoDismiss(host, 5_000L);
                return;
            }

            if (!result.changed || result.suggestions.isEmpty()) {
                if (GboardCustomAiWriterSettings.FEEDBACK_SILENT.equals(
                        settings.noChangeFeedbackMode)) {
                    dismissOverlay(host);
                } else {
                    showTransientStatus(host, "✓ No issues", null, null, NO_ISSUES_DISMISS_MS);
                }
                return;
            }

            CustomAiOverlayView.showSuggestions(
                    host,
                    prompt.name,
                    snapshot.originalText,
                    result.suggestions,
                    settings.highlightDiffs,
                    new CustomAiOverlayView.SuggestionListener() {
                        @Override
                        public void onAccept(String suggestion) {
                            CustomAiEditorBridge.UndoRecord undo =
                                    BRIDGE.applyReplacement(snapshot, suggestion);
                            if (undo == null) {
                                showTransientStatus(host, "Could not update text", "Copy",
                                        () -> {
                                            BRIDGE.copyToClipboard(suggestion);
                                            showTransientStatus(host, "Copied", null, null,
                                                    NO_ISSUES_DISMISS_MS);
                                        }, 3_000L);
                                return;
                            }
                            if (settings.showUndoChip) {
                                showUndoPill(host, "Replaced", undo);
                            } else {
                                dismissOverlay(host);
                            }
                        }

                        @Override
                        public void onCopy(String suggestion) {
                            if (BRIDGE.copyToClipboard(suggestion)) {
                                showTransientStatus(host, "Copied to clipboard", null, null,
                                        NO_ISSUES_DISMISS_MS);
                            }
                        }

                        @Override
                        public void onDismiss() {
                            dismissOverlay(host);
                        }
                    });
        } catch (Throwable ignored) {
            // Never propagate UI errors into Gboard.
        }
    }

    private static void showUndoPill(FrameLayout host, String message,
            CustomAiEditorBridge.UndoRecord undo) {
        showTransientStatus(host, message, "Undo", () -> {
            NotesInputConnectionRouter.setOnHostTypingListener(null);
            BRIDGE.undo(undo);
            dismissOverlay(host);
        }, UNDO_DISMISS_MS);
        NotesInputConnectionRouter.setOnHostTypingListener(() -> {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                dismissOverlay(host);
            } else {
                MAIN.post(() -> dismissOverlay(host));
            }
        });
    }

    private static void showTransientStatus(FrameLayout host, String message, String actionLabel,
            Runnable onAction, long durationMs) {
        cancelAutoDismiss();
        CustomAiOverlayView.showStatusPill(host, message, actionLabel, onAction,
                () -> dismissOverlay(host));
        scheduleAutoDismiss(host, durationMs);
    }

    private static void scheduleAutoDismiss(FrameLayout host, long delayMs) {
        cancelAutoDismiss();
        pendingAutoDismiss = () -> {
            try {
                NotesInputConnectionRouter.setOnHostTypingListener(null);
                CustomAiOverlayView.dismiss(host);
            } catch (Throwable ignored) {
                // Best-effort cleanup.
            }
        };
        MAIN.postDelayed(pendingAutoDismiss, delayMs);
    }

    private static void dismissOverlay(FrameLayout host) {
        cancelAutoDismiss();
        CustomAiOverlayView.dismiss(host);
    }

    private static void cancelAutoDismiss() {
        NotesInputConnectionRouter.setOnHostTypingListener(null);
        if (pendingAutoDismiss != null) {
            MAIN.removeCallbacks(pendingAutoDismiss);
            pendingAutoDismiss = null;
        }
    }

    private static void cancelActiveRequest() {
        REQUEST_SEQ.incrementAndGet();
        GeminiApiClient.CancellationHandle current = activeRequest;
        activeRequest = null;
        if (current != null) {
            current.cancel();
        }
    }
}
