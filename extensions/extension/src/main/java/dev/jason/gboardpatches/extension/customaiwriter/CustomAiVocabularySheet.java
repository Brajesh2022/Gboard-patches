package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

import dev.jason.gboardpatches.extension.keyboardnotes.GboardKeyboardNotesRuntime;
import dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText;
import dev.jason.gboardpatches.extension.keyboardnotes.InImeMagnifierView;
import dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter;

/**
 * Pure in-IME floating Material 3 AI Vocabulary sheet anchored flush above Gboard's toolbar.
 * Supports both direct search on pre-selected text and interactive search/description input
 * in any language using Gboard underneath with zero Activity launch or keyboard blink.
 */
final class CustomAiVocabularySheet {
    private static final String INLINE_TOAST_TAG = "gboard-custom-ai-vocab-toast";
    private static final long ANIMATION_MS = 150L;

    interface Listener {
        void onWordAccepted(
                InputConnection hostConnection,
                CustomAiEditorBridge.VocabularySelectionCapture selectionCapture,
                String word);

        void onDismissed();
    }

    private final Context context;
    private final InputMethodService ime;
    private final FrameLayout host;
    private final CustomAiOverlayPalette palette;
    private final GeminiApiClient client;
    private final ExecutorService executor;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong searchSeq = new AtomicLong(0L);

    private PopupWindow popup;
    private FrameLayout backdrop;
    private FrameLayout sheetContainer;
    private LinearLayout floatingSelectionPill;
    private InImeMagnifierView magnifierView;
    private InImeEditText searchInput;
    private final RectF tempSelRect = new RectF();
    private ImageView clearButton;
    private FrameLayout submitContainer;
    private ImageView submitIcon;
    private ProgressBar submitSpinner;
    private ScrollView resultsScroll;
    private LinearLayout resultsList;

    private EditorInfo savedHostEditorInfo;
    private InputConnection savedHostInputConnection;
    private NotesInputConnectionRouter.ActiveFieldState savedPreviousField;
    private CustomAiEditorBridge.VocabularySelectionCapture initialSelectionCapture;
    private boolean switchedKeyboardMode;
    private boolean finished;
    private int popupWidthPx;
    private int lastPopupHeightPx;
    private int maxResultsHeightPx;

    private GeminiApiClient.CancellationHandle activeSearch;
    private Runnable dismissToastRunnable;
    private ViewTreeObserver.OnGlobalLayoutListener hostGlobalLayoutListener;
    private View.OnLayoutChangeListener hostLayoutChangeListener;
    private final Runnable syncPopupRunnable = this::syncPopupAboveGboard;

    private CustomAiVocabularySheet(
            Context context,
            InputMethodService ime,
            FrameLayout host,
            GeminiApiClient client,
            ExecutorService executor,
            Listener listener) {
        this.context = context;
        this.ime = ime;
        this.host = host;
        this.palette = CustomAiOverlayPalette.from(context);
        this.client = client;
        this.executor = executor;
        this.listener = listener;
    }

    static CustomAiVocabularySheet show(
            Context context,
            InputMethodService ime,
            FrameLayout host,
            GeminiApiClient client,
            ExecutorService executor,
            Listener listener) {
        if (context == null || ime == null || host == null || !host.isAttachedToWindow()) {
            return null;
        }
        CustomAiVocabularySheet sheet = new CustomAiVocabularySheet(
                context, ime, host, client, executor, listener);
        return sheet.open() ? sheet : null;
    }

    boolean isShowing() {
        return !finished && popup != null && popup.isShowing();
    }

    void dismissSilently(boolean restoreHostKeyboard) {
        if (finished) {
            return;
        }
        finished = true;
        cancelActiveSearch();
        teardownWindow(restoreHostKeyboard);
    }

    @SuppressLint("SetTextI18n")
    private boolean open() {
        try {
            // Capture the active input target BEFORE routing switches to the Vocabulary search bar.
            // If an in-IME editor (such as Keyboard Notes) is currently active, target it directly
            // and restore it on close instead of unwrapping down to the underlying host app.
            try {
                savedPreviousField = NotesInputConnectionRouter.snapshotActiveField();
                if (savedPreviousField != null) {
                    savedHostEditorInfo = savedPreviousField.editorInfo;
                    savedHostInputConnection = savedPreviousField.inputConnection;
                    savedPreviousField.field.setActiveField(false);
                    initialSelectionCapture = CustomAiEditorBridge.captureAndClearSelection(
                            savedPreviousField.inputConnection,
                            savedPreviousField.editorInfo,
                            false);
                } else {
                    savedHostEditorInfo = ime.getCurrentInputEditorInfo();
                    savedHostInputConnection =
                            NotesInputConnectionRouter.unwrapHost(ime.getCurrentInputConnection());
                    initialSelectionCapture = CustomAiEditorBridge.captureAndClearSelection(
                            savedHostInputConnection, savedHostEditorInfo);
                }
            } catch (Throwable ignored) {
                // Best effort selection capture.
            }
            boolean hasInitialSelection = initialSelectionCapture != null;

            popupWidthPx = Math.max(dp(260), host.getWidth());
            int gboardTop = findVisibleGboardTop(host);
            int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
            lastPopupHeightPx = Math.max(dp(120), gboardTop);
            int topSafeInset = dp(40);
            int availableForResults = Math.max(dp(110), lastPopupHeightPx - topSafeInset - dp(76));
            maxResultsHeightPx = Math.min(
                    availableForResults,
                    Math.max(dp(160), Math.round(screenHeight * 0.36f)));

            // Backdrop occupies ONLY y=0..gboardTop with outsideTouchable=false so Gboard below
            // stays 100% untouched. Tapping the dimmed space above closes the sheet.
            backdrop = new FrameLayout(context);
            backdrop.setClipChildren(false);
            backdrop.setClipToPadding(false);
            backdrop.setBackgroundColor(withAlpha(Color.BLACK, palette.dark ? 0x52 : 0x38));
            backdrop.setPadding(0, topSafeInset, 0, 0);
            backdrop.setClickable(true);
            backdrop.setOnClickListener(v -> closeByUser());

            sheetContainer = new HandleForwardingFrameLayout(context);
            sheetContainer.setClipChildren(false);
            sheetContainer.setClipToPadding(false);
            sheetContainer.setBackground(topRoundedStroke(
                    palette.containerSurface, palette.hairlineStroke, dp(22), dp(1)));
            sheetContainer.setElevation(dp(8));
            sheetContainer.setClickable(true);
            sheetContainer.setFocusable(true);

            LinearLayout content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setClipChildren(false);
            content.setClipToPadding(false);
            content.setPadding(dp(10), dp(8), dp(8), dp(14));

            // Compact Material 3 search bar row: [Search Pill (icon + input + clear + go)] [Close]
            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            topRow.setClipChildren(false);
            topRow.setClipToPadding(false);
            topRow.setTranslationZ(dp(2));

            LinearLayout searchPill = new LinearLayout(context);
            searchPill.setOrientation(LinearLayout.HORIZONTAL);
            searchPill.setGravity(Gravity.CENTER_VERTICAL);
            searchPill.setClipChildren(false);
            searchPill.setClipToPadding(false);
            searchPill.setBackground(roundedStroke(
                    palette.chipSurface, palette.hairlineStroke, dp(22), dp(1)));
            searchPill.setPadding(dp(10), dp(2), dp(4), dp(2));

            ImageView searchGlyph = new ImageView(context);
            searchGlyph.setImageDrawable(new VectorIconDrawable(
                    VectorIconDrawable.SEARCH, palette.secondaryText));
            searchGlyph.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            LinearLayout.LayoutParams glyphLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            glyphLp.setMarginEnd(dp(6));
            searchPill.addView(searchGlyph, glyphLp);

            searchInput = new InImeEditText(context, palette.successTint);
            searchInput.setBackground(null);
            searchInput.setHint("Word, synonym, or describe…");
            searchInput.setHintTextColor(palette.secondaryText);
            searchInput.setTextColor(palette.primaryText);
            searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            searchInput.setSingleLine(true);
            searchInput.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            searchInput.setPadding(dp(2), dp(6), dp(4), dp(6));
            if (hasInitialSelection) {
                searchInput.setText(initialSelectionCapture.query);
                searchInput.setSelection(initialSelectionCapture.query.length());
            }
            searchPill.addView(searchInput, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            clearButton = new ImageView(context);
            clearButton.setImageDrawable(new VectorIconDrawable(
                    VectorIconDrawable.CLOSE, palette.secondaryText));
            clearButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            clearButton.setPadding(dp(6), dp(6), dp(6), dp(6));
            clearButton.setContentDescription("Clear search");
            clearButton.setBackground(rippleCircle(0x00000000, palette.ripple));
            clearButton.setClickable(true);
            clearButton.setFocusable(true);
            clearButton.setVisibility(hasInitialSelection ? View.VISIBLE : View.GONE);
            clearButton.setOnClickListener(v -> {
                cancelActiveSearch();
                setLoadingIndicator(false);
                searchInput.setText("");
                searchInput.setSelection(0);
                activateSearchField();
                hideResultsArea();
            });
            LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            clearLp.setMarginEnd(dp(2));
            searchPill.addView(clearButton, clearLp);

            submitContainer = new FrameLayout(context);
            submitContainer.setBackground(rippleCircle(palette.accentSurface, palette.ripple));
            submitContainer.setClickable(true);
            submitContainer.setFocusable(true);
            submitContainer.setContentDescription("Search vocabulary");

            submitIcon = new ImageView(context);
            submitIcon.setImageDrawable(new VectorIconDrawable(
                    VectorIconDrawable.ARROW_FORWARD, palette.accentText));
            submitIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            submitIcon.setPadding(dp(7), dp(7), dp(7), dp(7));
            submitContainer.addView(submitIcon, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            submitSpinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
            submitSpinner.setIndeterminate(true);
            submitSpinner.setIndeterminateTintList(ColorStateList.valueOf(palette.accentText));
            submitSpinner.setVisibility(View.GONE);
            FrameLayout.LayoutParams spinLp = new FrameLayout.LayoutParams(dp(16), dp(16));
            spinLp.gravity = Gravity.CENTER;
            submitContainer.addView(submitSpinner, spinLp);

            submitContainer.setOnClickListener(v -> {
                if (activeSearch != null) {
                    cancelActiveSearch();
                    setLoadingIndicator(false);
                    hideResultsArea();
                } else {
                    triggerSearch();
                }
            });
            searchPill.addView(submitContainer, new LinearLayout.LayoutParams(dp(32), dp(32)));

            topRow.addView(searchPill, new LinearLayout.LayoutParams(
                    0, dp(40), 1f));

            ImageView closeBtn = new ImageView(context);
            closeBtn.setImageDrawable(new VectorIconDrawable(
                    VectorIconDrawable.CLOSE, palette.secondaryText));
            closeBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            closeBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
            closeBtn.setContentDescription("Close vocabulary");
            closeBtn.setBackground(rippleCircle(0x00000000, palette.ripple));
            closeBtn.setClickable(true);
            closeBtn.setFocusable(true);
            closeBtn.setOnClickListener(v -> closeByUser());
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            closeLp.setMarginStart(dp(4));
            topRow.addView(closeBtn, closeLp);

            content.addView(topRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Scrollable results area below the search bar.
            resultsScroll = new ScrollView(context);
            resultsScroll.setVerticalScrollBarEnabled(true);
            resultsScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            resultsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            resultsScroll.setVerticalFadingEdgeEnabled(true);
            resultsScroll.setFadingEdgeLength(dp(14));
            styleScrollbar(resultsScroll);

            resultsList = new LinearLayout(context);
            resultsList.setOrientation(LinearLayout.VERTICAL);
            resultsList.setPadding(0, dp(8), dp(4), 0);
            resultsScroll.addView(resultsList, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            content.addView(resultsScroll, scrollLp);

            sheetContainer.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sheetLp.gravity = Gravity.BOTTOM;
            backdrop.addView(sheetContainer, sheetLp);

            floatingSelectionPill = buildSelectionActionBar();
            floatingSelectionPill.setVisibility(View.GONE);
            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pillLp.gravity = Gravity.TOP | Gravity.START;
            backdrop.addView(floatingSelectionPill, pillLp);

            magnifierView = new InImeMagnifierView(
                    context, palette.chipSurface, palette.hairlineStroke);
            backdrop.addView(magnifierView, magnifierView.createOverlayLayoutParams());
            searchInput.setMagnifierListener(new InImeEditText.MagnifierListener() {
                @Override
                public void onMagnifierMove(InImeEditText field, float sourceX, float sourceY) {
                    if (magnifierView != null) {
                        magnifierView.showAt(backdrop, field, sourceX, sourceY);
                    }
                }

                @Override
                public void onMagnifierHide() {
                    if (magnifierView != null) {
                        magnifierView.hide();
                    }
                }
            });

            searchInput.setCursorListener(new InImeEditText.CursorListener() {
                @Override
                public void onFieldTapped(InImeEditText field) {
                    activateSearchField();
                }

                @Override
                public void onCursorOrTextChanged(InImeEditText field, int selStart, int selEnd) {
                    NotesInputConnectionRouter.notifyFieldCursorMoved(field, selStart, selEnd);
                    updateSelectionActionBar();
                }
            });
            searchInput.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    boolean hasText = s != null && s.length() > 0;
                    if (clearButton != null) {
                        clearButton.setVisibility(hasText ? View.VISIBLE : View.GONE);
                    }
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });

            popup = new PopupWindow(backdrop, popupWidthPx, lastPopupHeightPx, false);
            popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            popup.setFocusable(false);
            popup.setTouchable(true);
            popup.setOutsideTouchable(false);
            popup.setClippingEnabled(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                popup.setIsLaidOutInScreen(true);
            }

            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            // Layer beneath Gboard's IME window (TYPE_INPUT_METHOD) so Gboard's long-press
            // popups & key previews always draw cleanly ON TOP of the Vocabulary sheet.
            showPopupBelowImePopups(popup, host, hostLoc[0]);
            attachHostLayoutTrackers();

            sheetContainer.setAlpha(0f);
            sheetContainer.setTranslationY(dp(12));
            sheetContainer.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(ANIMATION_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();

            EditorInfo searchEditorInfo = activateSearchField();
            if (needsRichKeyboardSwitch(savedHostEditorInfo) && searchEditorInfo != null) {
                switchedKeyboardMode = switchImeToEditorInfo(searchEditorInfo);
                if (switchedKeyboardMode) {
                    mainHandler.postDelayed(this::syncPopupAboveGboard, 80L);
                    mainHandler.postDelayed(this::syncPopupAboveGboard, 220L);
                }
            }

            if (hasInitialSelection) {
                triggerSearch();
            } else {
                hideResultsArea();
            }
            return true;
        } catch (Throwable ignored) {
            teardownWindow(false);
            return false;
        }
    }

    private EditorInfo activateSearchField() {
        if (finished || searchInput == null) {
            return null;
        }
        searchInput.setActiveField(true);
        updateSelectionActionBar();
        return NotesInputConnectionRouter.attachEditorField(
                searchInput,
                this::triggerSearch,
                (oldStart, oldEnd, newStart, newEnd, compStart, compEnd) -> {
                    try {
                        ime.onUpdateSelection(oldStart, oldEnd, newStart, newEnd,
                                compStart, compEnd);
                    } catch (Throwable ignored) {
                        // Ignore decoder sync errors.
                    }
                });
    }

    @SuppressLint("SetTextI18n")
    private void triggerSearch() {
        if (finished || searchInput == null) {
            return;
        }
        String query = searchInput.getText() == null
                ? "" : searchInput.getText().toString().trim();
        if (query.isEmpty()) {
            hideResultsArea();
            return;
        }

        GboardCustomAiWriterSettings.Snapshot settings =
                GboardCustomAiWriterSettings.snapshot(context);
        if (settings.providerSpec.requiresApiKey && settings.apiKey.isEmpty()) {
            renderStatusMessage(
                    "Add " + settings.providerSpec.displayName + " API key in Settings", false);
            return;
        }
        if (settings.effectiveBaseUrl.isEmpty()) {
            renderStatusMessage("Set custom endpoint URL in Settings", false);
            return;
        }

        cancelActiveSearch();
        final long reqId = searchSeq.incrementAndGet();
        final GeminiApiClient.CancellationHandle handle = new GeminiApiClient.CancellationHandle();
        activeSearch = handle;
        setLoadingIndicator(true);
        renderLoadingState();

        executor.execute(() -> {
            GeminiApiClient.VocabularyResult result = client.searchVocabulary(
                    settings.providerSpec,
                    settings.effectiveBaseUrl,
                    settings.apiKey,
                    settings.model,
                    settings.vocabularyPrompt,
                    query,
                    settings.thinkingMode,
                    handle);
            mainHandler.post(() -> handleSearchResult(reqId, result));
        });
    }

    private void handleSearchResult(long reqId, GeminiApiClient.VocabularyResult result) {
        if (finished || reqId != searchSeq.get()) {
            return;
        }
        activeSearch = null;
        setLoadingIndicator(false);

        if (result.errorKind == GeminiApiClient.ErrorKind.CANCELLED) {
            return;
        }
        if (!result.success) {
            boolean retryable = result.errorKind == GeminiApiClient.ErrorKind.RATE_LIMITED
                    || result.errorKind == GeminiApiClient.ErrorKind.OFFLINE
                    || result.errorKind == GeminiApiClient.ErrorKind.TIMEOUT
                    || result.errorKind == GeminiApiClient.ErrorKind.API_ERROR;
            renderStatusMessage(
                    result.errorMessage.isEmpty() ? "Request failed" : result.errorMessage,
                    retryable);
            return;
        }
        if (result.items.isEmpty()) {
            renderStatusMessage("No matching words found — try rephrasing.", false);
            return;
        }
        renderResults(result.items);
    }

    private void hideResultsArea() {
        if (resultsList != null) {
            resultsList.removeAllViews();
        }
        if (resultsScroll != null) {
            resultsScroll.setVisibility(View.GONE);
        }
    }

    @SuppressLint("SetTextI18n")
    private void renderLoadingState() {
        if (resultsList == null || resultsScroll == null) {
            return;
        }
        resultsScroll.setVisibility(View.VISIBLE);
        resultsList.removeAllViews();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(4), dp(8), dp(4));

        ProgressBar spinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(palette.successTint));
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        spinLp.setMarginEnd(dp(8));
        row.addView(spinner, spinLp);

        TextView label = new TextView(context);
        label.setText("Finding words…");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        label.setTextColor(palette.secondaryText);
        row.addView(label);

        resultsList.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        clampResultsHeight();
    }

    @SuppressLint("SetTextI18n")
    private void renderStatusMessage(String message, boolean showRetry) {
        if (resultsList == null || resultsScroll == null) {
            return;
        }
        resultsScroll.setVisibility(View.VISIBLE);
        resultsList.removeAllViews();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(4), dp(4), dp(4));

        TextView label = new TextView(context);
        label.setText(message);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        label.setTextColor(palette.secondaryText);
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (showRetry) {
            TextView retry = new TextView(context);
            retry.setText("Retry");
            retry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            retry.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            retry.setTextColor(palette.accentText);
            retry.setGravity(Gravity.CENTER);
            retry.setPadding(dp(12), dp(4), dp(12), dp(4));
            retry.setBackground(rippleRounded(palette.accentSurface, palette.ripple, dp(16)));
            retry.setClickable(true);
            retry.setFocusable(true);
            retry.setOnClickListener(v -> triggerSearch());
            LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
            retryLp.setMarginStart(dp(8));
            row.addView(retry, retryLp);
        }

        resultsList.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        clampResultsHeight();
    }

    private void renderResults(List<GeminiApiClient.VocabularyItem> items) {
        if (resultsList == null || resultsScroll == null) {
            return;
        }
        resultsScroll.setVisibility(View.VISIBLE);
        resultsList.removeAllViews();
        for (int index = 0; index < items.size(); index++) {
            final GeminiApiClient.VocabularyItem item = items.get(index);
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(rippleRounded(palette.chipSurface, palette.ripple, dp(14)));
            card.setPadding(dp(14), dp(8), dp(6), dp(8));
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> acceptWord(item.word));
            card.setOnLongClickListener(v -> {
                copyWord(item.word);
                return true;
            });

            LinearLayout headerRow = new LinearLayout(context);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView wordView = new TextView(context);
            wordView.setText(item.word);
            wordView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            wordView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            wordView.setTextColor(palette.primaryText);
            wordView.setSingleLine(false);
            wordView.setPadding(0, dp(2), dp(6), dp(2));
            headerRow.addView(wordView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView descView = null;
            if (item.hasDescription()) {
                descView = new TextView(context);
                descView.setText(item.description);
                descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                descView.setLineSpacing(dp(2), 1f);
                descView.setTextColor(palette.secondaryText);
                descView.setPadding(0, dp(4), dp(8), dp(2));
                descView.setVisibility(View.GONE);

                final TextView expandableDesc = descView;
                final boolean[] expanded = new boolean[]{false};
                final ImageView chevron = new ImageView(context);
                chevron.setImageDrawable(new VectorIconDrawable(
                        VectorIconDrawable.CHEVRON_DOWN, palette.secondaryText));
                chevron.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                chevron.setPadding(dp(8), dp(8), dp(8), dp(8));
                chevron.setContentDescription("Show description");
                chevron.setBackground(rippleCircle(0x00000000, palette.ripple));
                chevron.setClickable(true);
                chevron.setFocusable(true);
                chevron.setOnClickListener(v -> {
                    expanded[0] = !expanded[0];
                    expandableDesc.setVisibility(expanded[0] ? View.VISIBLE : View.GONE);
                    chevron.setImageDrawable(new VectorIconDrawable(
                            expanded[0]
                                    ? VectorIconDrawable.CHEVRON_UP
                                    : VectorIconDrawable.CHEVRON_DOWN,
                            expanded[0] ? palette.successTint : palette.secondaryText));
                    chevron.setContentDescription(
                            expanded[0] ? "Hide description" : "Show description");
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    clampResultsHeight();
                });
                headerRow.addView(chevron, new LinearLayout.LayoutParams(dp(34), dp(34)));
            } else {
                // Keep vertical touch height comfortable even when no chevron is present.
                headerRow.setMinimumHeight(dp(30));
            }

            card.addView(headerRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (descView != null) {
                card.addView(descView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (index > 0) {
                cardLp.topMargin = dp(6);
            }
            resultsList.addView(card, cardLp);
        }
        clampResultsHeight();
    }

    private void acceptWord(String word) {
        if (finished || word == null || word.isEmpty()) {
            return;
        }
        finished = true;
        cancelActiveSearch();
        InputConnection hostIc = savedHostInputConnection;
        CustomAiEditorBridge.VocabularySelectionCapture capture = initialSelectionCapture;
        teardownWindow(true);
        if (listener != null) {
            listener.onWordAccepted(hostIc, capture, word);
        }
    }

    private void copyWord(String word) {
        if (copyPlainTextToClipboard(word)) {
            showInlineToast("Copied");
        }
    }

    @SuppressLint("SetTextI18n")
    private LinearLayout buildSelectionActionBar() {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(roundedStroke(
                palette.chipSurface, palette.hairlineStroke, dp(18), dp(1)));
        bar.setElevation(dp(8));
        bar.setPadding(dp(4), dp(2), dp(4), dp(2));
        bar.setClickable(true);

        bar.addView(buildSelectionChip("Cut", this::cutSelectedSearchText));
        bar.addView(buildSelectionChip("Copy", this::copySelectedSearchText));
        bar.addView(buildSelectionChip("Paste", this::pasteClipboardIntoSearch));
        bar.addView(buildSelectionChip("Select all", this::selectAllInSearch));
        return bar;
    }

    private TextView buildSelectionChip(String label, Runnable action) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setTextColor(palette.primaryText);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(11), 0, dp(11), 0);
        chip.setBackground(rippleRounded(0x00000000, palette.ripple, dp(14)));
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(v -> {
            if (action != null) {
                action.run();
            }
        });
        chip.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        return chip;
    }

    private void updateSelectionActionBar() {
        if (floatingSelectionPill == null || backdrop == null || searchInput == null) {
            return;
        }
        if (!searchInput.hasTextSelection() || searchInput.isDraggingSelection()
                || !searchInput.computeSelectionBoundsInView(tempSelRect)) {
            floatingSelectionPill.setVisibility(View.GONE);
            return;
        }
        int backdropWidth = backdrop.getWidth();
        int backdropHeight = backdrop.getHeight();
        if (backdropWidth <= 0 || backdropHeight <= 0) {
            backdrop.post(this::updateSelectionActionBar);
            return;
        }

        int[] fieldLoc = new int[2];
        int[] backdropLoc = new int[2];
        searchInput.getLocationInWindow(fieldLoc);
        backdrop.getLocationInWindow(backdropLoc);
        float relX = fieldLoc[0] - backdropLoc[0];
        float relY = fieldLoc[1] - backdropLoc[1];

        float selLeft = relX + tempSelRect.left;
        float selTop = relY + tempSelRect.top;
        float selRight = relX + tempSelRect.right;
        float selBottom = relY + tempSelRect.bottom;

        floatingSelectionPill.measure(
                View.MeasureSpec.makeMeasureSpec(backdropWidth - dp(16), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(dp(36), View.MeasureSpec.EXACTLY));
        int pillW = floatingSelectionPill.getMeasuredWidth();
        int pillH = floatingSelectionPill.getMeasuredHeight();
        if (pillW <= 0 || pillH <= 0) {
            return;
        }

        float centerX = (selLeft + selRight) * 0.5f;
        int minX = dp(8);
        int maxX = Math.max(minX, backdropWidth - pillW - dp(8));
        int targetX = Math.max(minX, Math.min(maxX, Math.round(centerX - pillW * 0.5f)));

        int topPadding = backdrop.getPaddingTop();
        int minY = topPadding + dp(6);
        int maxY = Math.max(minY, backdropHeight - pillH - dp(8));
        int targetY = Math.round(selTop - pillH - dp(14));
        if (targetY < minY) {
            targetY = Math.min(maxY, Math.round(selBottom + dp(24)));
        }

        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) floatingSelectionPill.getLayoutParams();
        lp.leftMargin = targetX;
        lp.topMargin = targetY - topPadding;
        floatingSelectionPill.setLayoutParams(lp);
        floatingSelectionPill.setVisibility(View.VISIBLE);
        floatingSelectionPill.bringToFront();
    }

    private void cutSelectedSearchText() {
        if (searchInput == null || !searchInput.hasTextSelection()) {
            return;
        }
        Editable editable = searchInput.getText();
        if (editable == null) {
            return;
        }
        int start = Math.max(0, Math.min(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        if (start >= end) {
            return;
        }
        String selected = editable.subSequence(start, end).toString();
        copyPlainTextToClipboard(selected);
        editable.delete(start, end);
        searchInput.setSelection(start);
        updateSelectionActionBar();
        showInlineToast("Cut");
    }

    private void copySelectedSearchText() {
        if (searchInput == null || !searchInput.hasTextSelection()) {
            return;
        }
        Editable editable = searchInput.getText();
        if (editable == null) {
            return;
        }
        int start = Math.max(0, Math.min(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        if (start >= end) {
            return;
        }
        String selected = editable.subSequence(start, end).toString();
        if (copyPlainTextToClipboard(selected)) {
            searchInput.setSelection(end);
            updateSelectionActionBar();
            showInlineToast("Copied");
        }
    }

    private void pasteClipboardIntoSearch() {
        if (searchInput == null) {
            return;
        }
        Editable editable = searchInput.getText();
        if (editable == null) {
            return;
        }
        String clipText = readClipboardText();
        if (clipText == null || clipText.isEmpty()) {
            showInlineToast("Clipboard empty");
            return;
        }
        String sanitized = clipText.replace('\n', ' ').replace('\r', ' ');
        int start = Math.max(0, Math.min(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(searchInput.getSelectionStart(), searchInput.getSelectionEnd()));
        editable.replace(start, end, sanitized);
        searchInput.setSelection(start + sanitized.length());
        updateSelectionActionBar();
    }

    private void selectAllInSearch() {
        if (searchInput == null || searchInput.length() == 0) {
            return;
        }
        searchInput.setSelection(0, searchInput.length());
        updateSelectionActionBar();
    }

    private boolean copyPlainTextToClipboard(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        try {
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Vocabulary", text));
                return true;
            }
        } catch (Throwable ignored) {
            // Fail closed.
        }
        return false;
    }

    private String readClipboardText() {
        try {
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard == null || !clipboard.hasPrimaryClip()) {
                return null;
            }
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                return null;
            }
            CharSequence text = clip.getItemAt(0).coerceToText(context);
            return text == null ? null : text.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Forwards touches landing on {@link #searchInput}'s overhanging selection/insertion teardrop
     * handles (which extend below the compact single-line search pill) directly into
     * {@link #searchInput} so grabbing and dragging handles works smoothly.
     */
    private final class HandleForwardingFrameLayout extends FrameLayout {
        private boolean forwardingToSearch;
        private final int[] selfLoc = new int[2];
        private final int[] inputLoc = new int[2];

        HandleForwardingFrameLayout(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN
                    && searchInput != null && searchInput.isActiveField()) {
                getLocationInWindow(selfLoc);
                searchInput.getLocationInWindow(inputLoc);
                float localX = ev.getX() + (selfLoc[0] - inputLoc[0]);
                float localY = ev.getY() + (selfLoc[1] - inputLoc[1]);
                boolean insideInput = localX >= 0f && localX <= searchInput.getWidth()
                        && localY >= 0f && localY <= searchInput.getHeight();
                if (!insideInput && searchInput.isPointOnSelectionHandle(localX, localY)) {
                    forwardingToSearch = true;
                    return true;
                }
            }
            if (ev != null && (ev.getActionMasked() == MotionEvent.ACTION_UP
                    || ev.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                forwardingToSearch = false;
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        @SuppressLint("ClickableViewAccessibility")
        public boolean onTouchEvent(MotionEvent ev) {
            if (forwardingToSearch && ev != null && searchInput != null) {
                getLocationInWindow(selfLoc);
                searchInput.getLocationInWindow(inputLoc);
                float dx = selfLoc[0] - inputLoc[0];
                float dy = selfLoc[1] - inputLoc[1];
                MotionEvent copy = MotionEvent.obtain(ev);
                copy.offsetLocation(dx, dy);
                boolean handled;
                try {
                    handled = searchInput.onTouchEvent(copy);
                } finally {
                    copy.recycle();
                }
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    forwardingToSearch = false;
                }
                return handled;
            }
            return super.onTouchEvent(ev);
        }
    }

    private void closeByUser() {
        if (finished) {
            return;
        }
        finished = true;
        cancelActiveSearch();
        teardownWindow(true);
        if (listener != null) {
            listener.onDismissed();
        }
    }

    private void setLoadingIndicator(boolean loading) {
        if (submitIcon != null) {
            submitIcon.setVisibility(loading ? View.GONE : View.VISIBLE);
        }
        if (submitSpinner != null) {
            submitSpinner.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (submitContainer != null) {
            submitContainer.setContentDescription(loading ? "Cancel search" : "Search vocabulary");
        }
    }

    private void cancelActiveSearch() {
        searchSeq.incrementAndGet();
        GeminiApiClient.CancellationHandle current = activeSearch;
        activeSearch = null;
        if (current != null) {
            current.cancel();
        }
    }

    private void clampResultsHeight() {
        if (finished || resultsScroll == null || resultsList == null) {
            return;
        }
        resultsScroll.post(() -> {
            if (finished || resultsScroll == null || resultsList == null) {
                return;
            }
            try {
                int innerWidth = Math.max(dp(220), popupWidthPx - dp(24));
                resultsList.measure(
                        View.MeasureSpec.makeMeasureSpec(innerWidth, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int measured = resultsList.getMeasuredHeight();
                int targetHeight = measured > maxResultsHeightPx
                        ? maxResultsHeightPx
                        : ViewGroup.LayoutParams.WRAP_CONTENT;
                ViewGroup.LayoutParams lp = resultsScroll.getLayoutParams();
                if (lp != null && lp.height != targetHeight) {
                    lp.height = targetHeight;
                    resultsScroll.setLayoutParams(lp);
                }
                boolean overflows = measured > maxResultsHeightPx;
                resultsScroll.setScrollbarFadingEnabled(!overflows);
                resultsScroll.invalidate();
            } catch (Throwable ignored) {
                // Ignore detached measurement.
            }
        });
    }

    private void teardownWindow(boolean restoreHostKeyboard) {
        detachHostLayoutTrackers();
        cancelToast();
        if (floatingSelectionPill != null) {
            floatingSelectionPill.setVisibility(View.GONE);
        }
        if (searchInput != null) {
            searchInput.setActiveField(false);
        }
        NotesInputConnectionRouter.ActiveFieldState previousField = savedPreviousField;
        savedPreviousField = null;
        boolean restoredPreviousInIme = false;
        if (previousField != null && restoreHostKeyboard) {
            restoredPreviousInIme = NotesInputConnectionRouter.restoreActiveField(previousField);
        } else {
            NotesInputConnectionRouter.clearEditorField();
        }
        if (restoreHostKeyboard && switchedKeyboardMode && savedHostEditorInfo != null) {
            switchedKeyboardMode = false;
            if (previousField == null || restoredPreviousInIme) {
                switchImeToEditorInfo(savedHostEditorInfo);
            }
        }
        if (popup != null) {
            try {
                if (popup.isShowing()) {
                    popup.dismiss();
                }
            } catch (Throwable ignored) {
                // Ignore already-detached window.
            }
            popup = null;
        }
    }

    private void showPopupBelowImePopups(PopupWindow target, View anchor, int x) {
        try {
            target.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA);
            target.showAtLocation(anchor, Gravity.TOP | Gravity.START, x, 0);
        } catch (Throwable ignored) {
            target.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
            target.showAtLocation(anchor, Gravity.TOP | Gravity.START, x, 0);
        }
    }

    private void attachHostLayoutTrackers() {
        detachHostLayoutTrackers();
        if (host == null) {
            return;
        }
        hostLayoutChangeListener = (v, l, t, r, b, ol, ot, orr, ob) -> schedulePopupSync();
        host.addOnLayoutChangeListener(hostLayoutChangeListener);
        try {
            ViewTreeObserver vto = host.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                hostGlobalLayoutListener = this::schedulePopupSync;
                vto.addOnGlobalLayoutListener(hostGlobalLayoutListener);
            }
        } catch (Throwable ignored) {
            // Layout change listener remains active.
        }
    }

    private void detachHostLayoutTrackers() {
        mainHandler.removeCallbacks(syncPopupRunnable);
        if (host != null && hostLayoutChangeListener != null) {
            try {
                host.removeOnLayoutChangeListener(hostLayoutChangeListener);
            } catch (Throwable ignored) {
                // Safe detach.
            }
            hostLayoutChangeListener = null;
        }
        if (host != null && hostGlobalLayoutListener != null) {
            try {
                ViewTreeObserver vto = host.getViewTreeObserver();
                if (vto != null && vto.isAlive()) {
                    vto.removeOnGlobalLayoutListener(hostGlobalLayoutListener);
                }
            } catch (Throwable ignored) {
                // Safe detach.
            }
            hostGlobalLayoutListener = null;
        }
    }

    private void schedulePopupSync() {
        if (finished || popup == null || !popup.isShowing()) {
            return;
        }
        mainHandler.removeCallbacks(syncPopupRunnable);
        mainHandler.post(syncPopupRunnable);
    }

    private void syncPopupAboveGboard() {
        if (finished || popup == null || !popup.isShowing() || host == null
                || !host.isAttachedToWindow()) {
            return;
        }
        try {
            int gboardTop = findVisibleGboardTop(host);
            int newPopupHeight = Math.max(dp(120), gboardTop);
            int newWidth = Math.max(dp(260), host.getWidth());
            if (Math.abs(newPopupHeight - lastPopupHeightPx) > dp(2)
                    || newWidth != popupWidthPx) {
                lastPopupHeightPx = newPopupHeight;
                popupWidthPx = newWidth;
                int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
                int topSafeInset = dp(40);
                int availableForResults = Math.max(
                        dp(80), lastPopupHeightPx - topSafeInset - dp(76));
                maxResultsHeightPx = Math.min(
                        availableForResults,
                        Math.max(dp(160), Math.round(screenHeight * 0.36f)));
                int[] hostLoc = new int[2];
                host.getLocationOnScreen(hostLoc);
                popup.update(hostLoc[0], 0, popupWidthPx, lastPopupHeightPx);
                clampResultsHeight();
                backdrop.post(this::updateSelectionActionBar);
            }
        } catch (Throwable ignored) {
            // Safe layout sync.
        }
    }

    private boolean switchImeToEditorInfo(EditorInfo targetInfo) {
        if (ime == null || targetInfo == null) {
            return false;
        }
        final boolean[] succeeded = new boolean[1];
        GboardKeyboardNotesRuntime.runWithSyntheticRestartGuard(() -> {
            try {
                ime.onStartInput(targetInfo, true);
                ime.onStartInputView(targetInfo, true);
                succeeded[0] = true;
            } catch (Throwable ignored) {
                succeeded[0] = false;
            }
        });
        return succeeded[0];
    }

    static boolean needsRichKeyboardSwitch(EditorInfo info) {
        if (info == null) {
            return true;
        }
        int inputType = info.inputType;
        int clazz = inputType & InputType.TYPE_MASK_CLASS;
        if (clazz != InputType.TYPE_CLASS_TEXT) {
            return true;
        }
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_URI
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) {
            return true;
        }
        if ((inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) {
            return true;
        }
        return info.privateImeOptions != null && info.privateImeOptions.contains("nm");
    }

    private int findVisibleGboardTop(FrameLayout root) {
        int[] hostLoc = new int[2];
        root.getLocationOnScreen(hostLoc);
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
        int maxBandHeight = Math.round(screenHeight * 0.82f);
        int minBandTop = dp(48);
        int bestTop = Integer.MAX_VALUE;
        if (root.getHeight() >= dp(36) && root.getHeight() < maxBandHeight
                && hostLoc[1] >= minBandTop) {
            bestTop = hostLoc[1];
        }
        int found = findTopmostVisibleBand(
                root, root, hostLoc[1], maxBandHeight, minBandTop, bestTop, 0);
        return found == Integer.MAX_VALUE ? hostLoc[1] : found;
    }

    private int findTopmostVisibleBand(FrameLayout root, View current, int hostTop,
            int maxBandHeight, int minBandTop, int bestTop, int depth) {
        if (current == null || depth > 14 || current.getVisibility() != View.VISIBLE
                || !current.isAttachedToWindow() || current.getAlpha() <= 0.01f) {
            return bestTop;
        }
        if (current != root
                && current.getWidth() >= Math.round(root.getWidth() * 0.80f)
                && current.getHeight() >= dp(32)
                && current.getHeight() < maxBandHeight) {
            int[] loc = new int[2];
            current.getLocationOnScreen(loc);
            if (loc[1] >= hostTop && loc[1] >= minBandTop) {
                bestTop = Math.min(bestTop, loc[1]);
            }
        }
        if (current instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                bestTop = findTopmostVisibleBand(root, group.getChildAt(index), hostTop,
                        maxBandHeight, minBandTop, bestTop, depth + 1);
            }
        }
        return bestTop;
    }

    private void showInlineToast(String message) {
        if (sheetContainer == null || message == null || message.isEmpty()) {
            return;
        }
        cancelToast();
        removeInlineToastView();

        TextView pill = new TextView(context);
        pill.setTag(INLINE_TOAST_TAG);
        pill.setText(message);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        pill.setTextColor(palette.accentText);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.accentSurface);
        bg.setCornerRadius(dp(16));
        pill.setBackground(bg);
        pill.setElevation(dp(4));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(8);
        sheetContainer.addView(pill, lp);
        pill.bringToFront();

        dismissToastRunnable = this::removeInlineToastView;
        mainHandler.postDelayed(dismissToastRunnable, 1_400L);
    }

    private void removeInlineToastView() {
        if (sheetContainer == null) {
            return;
        }
        for (int i = sheetContainer.getChildCount() - 1; i >= 0; i--) {
            View child = sheetContainer.getChildAt(i);
            if (child != null && INLINE_TOAST_TAG.equals(child.getTag())) {
                sheetContainer.removeViewAt(i);
            }
        }
    }

    private void cancelToast() {
        if (dismissToastRunnable != null) {
            mainHandler.removeCallbacks(dismissToastRunnable);
            dismissToastRunnable = null;
        }
    }

    private void styleScrollbar(ScrollView scroll) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                GradientDrawable thumb = new GradientDrawable();
                thumb.setColor(withAlpha(palette.secondaryText, 0x70));
                thumb.setCornerRadius(dp(3));
                thumb.setSize(dp(4), dp(28));
                scroll.setVerticalScrollbarThumbDrawable(thumb);
            } catch (Throwable ignored) {
                // Keep platform default scrollbar thumb.
            }
        }
    }

    private Drawable rippleRounded(int fillColor, int rippleColor, int radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private Drawable rippleCircle(int fillColor, int rippleColor) {
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.OVAL);
        content.setColor(fillColor);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private GradientDrawable roundedStroke(int fillColor, int strokeColor, int radiusPx,
            int strokeWidthPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(radiusPx);
        drawable.setStroke(strokeWidthPx, strokeColor);
        return drawable;
    }

    private GradientDrawable topRoundedStroke(int fillColor, int strokeColor, int radiusPx,
            int strokeWidthPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadii(new float[]{
                radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f
        });
        drawable.setStroke(strokeWidthPx, strokeColor);
        return drawable;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private int dp(int value) {
        float density = context != null
                ? context.getResources().getDisplayMetrics().density : 1f;
        return Math.max(1, Math.round(value * density));
    }

    /** Crisp monochrome Material Symbols vector glyphs drawn directly on Canvas (zero emojis). */
    private static final class VectorIconDrawable extends Drawable {
        static final int SEARCH = 1;
        static final int ARROW_FORWARD = 2;
        static final int CLOSE = 3;
        static final int CHEVRON_DOWN = 4;
        static final int CHEVRON_UP = 5;

        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        VectorIconDrawable(int kind, int color) {
            this.kind = kind;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float size = Math.min(b.width(), b.height());
            if (size <= 0f) {
                return;
            }
            float scale = size / 24f;
            float ox = b.left + (b.width() - size) * 0.5f;
            float oy = b.top + (b.height() - size) * 0.5f;
            paint.setStrokeWidth(Math.max(1.5f, 2.0f * scale));

            canvas.save();
            canvas.translate(ox, oy);
            canvas.scale(scale, scale);
            path.reset();
            switch (kind) {
                case SEARCH:
                    canvas.drawCircle(10.5f, 10.5f, 6.5f, paint);
                    canvas.drawLine(15.3f, 15.3f, 20.5f, 20.5f, paint);
                    break;
                case ARROW_FORWARD:
                    canvas.drawLine(5f, 12f, 19f, 12f, paint);
                    path.moveTo(13f, 6f);
                    path.lineTo(19f, 12f);
                    path.lineTo(13f, 18f);
                    canvas.drawPath(path, paint);
                    break;
                case CLOSE:
                    canvas.drawLine(6.5f, 6.5f, 17.5f, 17.5f, paint);
                    canvas.drawLine(17.5f, 6.5f, 6.5f, 17.5f, paint);
                    break;
                case CHEVRON_DOWN:
                    path.moveTo(6.5f, 9.5f);
                    path.lineTo(12f, 15f);
                    path.lineTo(17.5f, 9.5f);
                    canvas.drawPath(path, paint);
                    break;
                case CHEVRON_UP:
                    path.moveTo(6.5f, 14.5f);
                    path.lineTo(12f, 9f);
                    path.lineTo(17.5f, 14.5f);
                    canvas.drawPath(path, paint);
                    break;
                default:
                    break;
            }
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
