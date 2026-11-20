package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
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
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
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
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Pure in-IME floating Material 3 Note Editor sheet anchored flush above Gboard's toolbar.
 * The PopupWindow spans strictly from screen top (y=0) down to Gboard's toolbar top with
 * outsideTouchable=false: tapping the dimmed region above closes straight back to WhatsApp,
 * while Gboard's toolbar & keyboard below remain 100% untouched with zero Activity launch.
 */
final class GboardInImeNoteSheet {
    private static final String INLINE_TOAST_TAG = "gboard-in-ime-note-toast";

    interface Listener {
        void onOpenNotesMenu();

        void onCloseToKeyboard();

        void onDeleted();
    }

    private final Context context;
    private final InputMethodService ime;
    private final FrameLayout host;
    private final NotesPalette palette;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String editingNoteId;
    private final String initialTitle;
    private final String initialBody;
    private final boolean pinned;
    private boolean finished;

    private PopupWindow popup;
    private FrameLayout backdrop;
    private FrameLayout sheetContainer;
    private LinearLayout deleteConfirmBar;
    private LinearLayout floatingSelectionPill;
    private InImeMagnifierView magnifierView;
    private InImeEditText titleInput;
    private InImeEditText bodyInput;
    private InImeEditText focusedField;
    private NotesScrollContainer editorScroll;
    private final RectF tempSelRect = new RectF();
    private Runnable dismissToastRunnable;
    private int maxEditorHeightPx;
    private int popupWidthPx;
    private int lastPopupHeightPx;
    private EditorInfo savedHostEditorInfo;
    private InputConnection savedHostInputConnection;
    private String initialHostFieldText;
    private boolean switchedKeyboardMode;
    private ViewTreeObserver.OnGlobalLayoutListener hostGlobalLayoutListener;
    private View.OnLayoutChangeListener hostLayoutChangeListener;
    private final Runnable syncPopupRunnable = this::syncPopupAboveGboard;

    private GboardInImeNoteSheet(
            Context context,
            InputMethodService ime,
            FrameLayout host,
            KeyboardNote existing,
            Listener listener) {
        this.context = context;
        this.ime = ime;
        this.host = host;
        this.palette = NotesPalette.from(context);
        this.listener = listener;
        this.editingNoteId = existing != null ? existing.id : null;
        this.initialTitle = existing != null ? existing.title : "";
        this.initialBody = existing != null ? existing.body : "";
        this.pinned = existing != null && existing.pinned;
    }

    static GboardInImeNoteSheet show(
            Context context,
            InputMethodService ime,
            FrameLayout host,
            KeyboardNote existing,
            Listener listener) {
        if (context == null || ime == null || host == null || !host.isAttachedToWindow()) {
            return null;
        }
        GboardInImeNoteSheet sheet = new GboardInImeNoteSheet(context, ime, host, existing, listener);
        return sheet.open(existing) ? sheet : null;
    }

    boolean isShowing() {
        return popup != null && popup.isShowing();
    }

    void saveAndDismissSilently(boolean restoreHostKeyboard) {
        if (finished) {
            return;
        }
        finished = true;
        saveIfNeeded();
        teardownWindow(restoreHostKeyboard);
    }

    @SuppressLint("SetTextI18n")
    private boolean open(KeyboardNote existing) {
        try {
            // Capture the host app's EditorInfo & InputConnection BEFORE routing switches to us.
            try {
                savedHostEditorInfo = ime.getCurrentInputEditorInfo();
                savedHostInputConnection =
                        NotesInputConnectionRouter.unwrapHost(ime.getCurrentInputConnection());
                if (savedHostInputConnection != null) {
                    savedHostInputConnection.finishComposingText();
                    if (!NotesEditorBridge.isPasswordEditor(savedHostEditorInfo)) {
                        NotesEditorBridge.CaptureResult captured =
                                NotesEditorBridge.captureFromConnection(savedHostInputConnection);
                        if (captured.hasText()) {
                            initialHostFieldText = captured.text;
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Best effort.
            }

            popupWidthPx = Math.max(dp(260), host.getWidth());
            int gboardTop = findVisibleGboardTop(host);
            int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
            lastPopupHeightPx = Math.max(dp(120), gboardTop);
            int topSafeInset = dp(40);
            int availableForBody = Math.max(dp(110), lastPopupHeightPx - topSafeInset - dp(72));
            maxEditorHeightPx = Math.min(
                    availableForBody,
                    Math.max(dp(150), Math.round(screenHeight * 0.36f)));

            // Backdrop occupies ONLY the region above Gboard's toolbar.
            // Tapping anywhere in the dimmed space above the sheet closes straight to keyboard.
            backdrop = new FrameLayout(context);
            backdrop.setBackgroundColor(NotesPalette.withAlpha(Color.BLACK, palette.dark ? 0x52 : 0x38));
            backdrop.setPadding(0, topSafeInset, 0, 0);
            backdrop.setClickable(true);
            backdrop.setOnClickListener(v -> saveAndCloseToKeyboard());

            sheetContainer = new FrameLayout(context);
            sheetContainer.setBackground(topRoundedStroke(
                    palette.panelSurface, palette.hairlineStroke, dp(22), dp(1)));
            sheetContainer.setElevation(dp(8));
            sheetContainer.setClickable(true);
            sheetContainer.setFocusable(true);

            LinearLayout content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setClipChildren(false);
            content.setClipToPadding(false);
            content.setPadding(dp(8), dp(6), dp(8), dp(8));

            // Compact header: [⌄ Notes menu] [Title inline] [Import*] [Copy] [Delete*] [Done]
            LinearLayout topBar = new LinearLayout(context);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            topBar.setClipChildren(false);
            topBar.setClipToPadding(false);
            topBar.setPadding(dp(2), dp(2), dp(6), dp(2));

            topBar.addView(buildIconButton(
                    NotesIcons.CHEVRON_DOWN, palette.secondaryText, 20, "Show saved notes",
                    this::saveAndOpenNotesMenu));

            titleInput = new InImeEditText(context, palette.accentTint);
            titleInput.setBackground(null);
            titleInput.setHint("Title");
            titleInput.setHintTextColor(palette.mutedIcon);
            titleInput.setTextColor(palette.primaryText);
            titleInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            titleInput.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            titleInput.setSingleLine(true);
            titleInput.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            titleInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            titleInput.setPadding(dp(6), dp(6), dp(8), dp(6));
            if (existing != null && existing.hasTitle()) {
                titleInput.setText(existing.title);
            }
            topBar.addView(titleInput, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (initialHostFieldText != null && !initialHostFieldText.trim().isEmpty()) {
                topBar.addView(buildIconButton(
                        NotesIcons.CAPTURE, palette.accentTint, 19, "Paste from input",
                        this::pasteFromHostInput));
            }

            topBar.addView(buildIconButton(
                    NotesIcons.COPY, palette.secondaryText, 19, "Copy whole note",
                    this::copyWholeNote));

            if (existing != null) {
                ImageView deleteBtn = buildIconButton(
                        NotesIcons.DELETE, palette.dangerText, 19, "Delete note",
                        this::toggleDeleteConfirmation);
                LinearLayout.LayoutParams delLp =
                        (LinearLayout.LayoutParams) deleteBtn.getLayoutParams();
                delLp.setMarginStart(dp(2));
                topBar.addView(deleteBtn, delLp);
            }

            TextView doneButton = new TextView(context);
            doneButton.setText("Done");
            doneButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            doneButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            doneButton.setTextColor(palette.accentText);
            doneButton.setGravity(Gravity.CENTER);
            doneButton.setPadding(dp(16), 0, dp(16), 0);
            doneButton.setBackground(rippleRounded(palette.accentSurface, palette.ripple, dp(17)));
            doneButton.setClickable(true);
            doneButton.setFocusable(true);
            doneButton.setOnClickListener(v -> saveAndCloseToKeyboard());
            LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
            doneLp.setMarginStart(dp(6));
            topBar.addView(doneButton, doneLp);

            content.addView(topBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

            View hairline = new View(context);
            hairline.setBackgroundColor(palette.hairlineStroke);
            LinearLayout.LayoutParams hairlineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            hairlineLp.setMargins(dp(8), dp(2), dp(8), dp(4));
            content.addView(hairline, hairlineLp);

            if (existing != null) {
                deleteConfirmBar = buildDeleteConfirmationBar();
                deleteConfirmBar.setVisibility(View.GONE);
                LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                confirmLp.setMargins(dp(6), dp(2), dp(6), dp(6));
                content.addView(deleteConfirmBar, confirmLp);
            }

            editorScroll = new NotesScrollContainer(context, palette);
            bodyInput = new InImeEditText(context, palette.accentTint);
            bodyInput.setBackground(null);
            bodyInput.setHint("Note");
            bodyInput.setHintTextColor(palette.mutedIcon);
            bodyInput.setTextColor(palette.primaryText);
            bodyInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            bodyInput.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            bodyInput.setLineSpacing(dp(3), 1f);
            bodyInput.setGravity(Gravity.TOP | Gravity.START);
            bodyInput.setMinLines(4);
            bodyInput.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            bodyInput.setPadding(dp(12), dp(6), dp(16), dp(24));
            if (existing != null && !existing.body.isEmpty()) {
                bodyInput.setText(existing.body);
                bodyInput.setSelection(existing.body.length());
            }

            InImeEditText.CursorListener cursorListener = new InImeEditText.CursorListener() {
                @Override
                public void onFieldTapped(InImeEditText field) {
                    activateField(field);
                }

                @Override
                public void onCursorOrTextChanged(InImeEditText field, int selStart, int selEnd) {
                    NotesInputConnectionRouter.notifyFieldCursorMoved(field, selStart, selEnd);
                    updateSelectionActionBar();
                    if (field == bodyInput) {
                        ensureBodyCursorVisible();
                    }
                }
            };
            titleInput.setCursorListener(cursorListener);
            bodyInput.setCursorListener(cursorListener);

            bodyInput.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    hideDeleteConfirmation();
                }

                @Override
                public void afterTextChanged(Editable s) {
                    mainHandler.post(() -> {
                        clampEditorHeight();
                        ensureBodyCursorVisible();
                    });
                }
            });
            bodyInput.addOnLayoutChangeListener(
                    (v, l, t, r, b, ol, ot, or, ob) -> mainHandler.post(this::clampEditorHeight));

            editorScroll.setContentView(bodyInput);
            editorScroll.scrollView().setOnScrollChangeListener(
                    (v, scrollX, scrollY, oldScrollX, oldScrollY) -> updateSelectionActionBar());
            content.addView(editorScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            sheetContainer.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sheetLp.gravity = Gravity.BOTTOM;
            backdrop.addView(sheetContainer, sheetLp);

            floatingSelectionPill = buildSelectionActionBar();
            floatingSelectionPill.setVisibility(View.GONE);
            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            pillLp.gravity = Gravity.TOP | Gravity.START;
            backdrop.addView(floatingSelectionPill, pillLp);

            magnifierView = new InImeMagnifierView(
                    context, palette.panelSurface, palette.hairlineStroke);
            backdrop.addView(magnifierView, magnifierView.createOverlayLayoutParams());

            InImeEditText.MagnifierListener magnifierListener =
                    new InImeEditText.MagnifierListener() {
                        @Override
                        public void onMagnifierMove(
                                InImeEditText field, float sourceX, float sourceY) {
                            if (magnifierView != null && backdrop != null) {
                                magnifierView.showAt(backdrop, field, sourceX, sourceY);
                            }
                        }

                        @Override
                        public void onMagnifierHide() {
                            if (magnifierView != null) {
                                magnifierView.hide();
                            }
                        }
                    };
            titleInput.setMagnifierListener(magnifierListener);
            bodyInput.setMagnifierListener(magnifierListener);

            popup = new PopupWindow(backdrop, popupWidthPx, lastPopupHeightPx, false);
            popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            popup.setTouchable(true);
            // Critical: never enable outsideTouchable — keyboard taps below the popup would
            // otherwise deliver ACTION_OUTSIDE with zeroed coordinates.
            popup.setOutsideTouchable(false);
            popup.setClippingEnabled(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                popup.setIsLaidOutInScreen(true);
            }

            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            // Layer beneath Gboard's IME window (TYPE_INPUT_METHOD) so Gboard's long-press
            // popups & key previews always render cleanly ON TOP of the Notes sheet, while the
            // sheet still floats above the host app.
            showPopupBelowImePopups(popup, host, hostLoc[0]);
            attachHostLayoutTrackers();

            sheetContainer.setAlpha(0f);
            sheetContainer.setTranslationY(dp(14));
            sheetContainer.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(140L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();

            EditorInfo noteInfo = activateField(bodyInput);
            if (noteInfo != null && needsRichKeyboardSwitch(savedHostEditorInfo)) {
                switchedKeyboardMode = switchImeToEditorInfo(noteInfo);
                if (switchedKeyboardMode) {
                    // Re-align popup height if Gboard's toolbar / voice strip expands upward.
                    mainHandler.postDelayed(this::syncPopupAboveGboard, 80L);
                    mainHandler.postDelayed(this::syncPopupAboveGboard, 220L);
                }
            }
            mainHandler.post(this::clampEditorHeight);
            return true;
        } catch (Throwable ignored) {
            teardownWindow(false);
            return false;
        }
    }

    static boolean needsRichKeyboardSwitch(EditorInfo info) {
        if (info == null) {
            return true;
        }
        int inputType = info.inputType;
        int clazz = inputType & InputType.TYPE_MASK_CLASS;
        if (clazz != InputType.TYPE_CLASS_TEXT) {
            // Termux (TYPE_NULL), numeric, phone, datetime fields suppress voice/text mode.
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
                int availableForBody = Math.max(dp(80), lastPopupHeightPx - topSafeInset - dp(72));
                maxEditorHeightPx = Math.min(
                        availableForBody,
                        Math.max(dp(150), Math.round(screenHeight * 0.36f)));
                int[] hostLoc = new int[2];
                host.getLocationOnScreen(hostLoc);
                popup.update(hostLoc[0], 0, popupWidthPx, lastPopupHeightPx);
                clampEditorHeight();
            }
        } catch (Throwable ignored) {
            // Safe layout sync.
        }
    }

    private void pasteFromHostInput() {
        if (finished || bodyInput == null) {
            return;
        }
        String textToPaste = null;
        if (savedHostInputConnection != null
                && !NotesEditorBridge.isPasswordEditor(savedHostEditorInfo)) {
            NotesEditorBridge.CaptureResult fresh =
                    NotesEditorBridge.captureFromConnection(savedHostInputConnection);
            if (fresh.hasText()) {
                textToPaste = fresh.text;
            }
        }
        if ((textToPaste == null || textToPaste.trim().isEmpty())
                && initialHostFieldText != null && !initialHostFieldText.trim().isEmpty()) {
            textToPaste = initialHostFieldText;
        }
        if (textToPaste == null || textToPaste.trim().isEmpty()) {
            showInlineToast("Nothing in input");
            return;
        }
        Editable editable = bodyInput.getText();
        if (editable == null) {
            return;
        }
        int start = Math.max(0, bodyInput.getSelectionStart());
        int end = Math.max(0, bodyInput.getSelectionEnd());
        if (start > end) {
            int tmp = start;
            start = end;
            end = tmp;
        }
        int len = editable.length();
        start = Math.min(start, len);
        end = Math.min(end, len);
        editable.replace(start, end, textToPaste);
        bodyInput.setSelection(start + textToPaste.length());
        activateField(bodyInput);
        mainHandler.post(() -> {
            clampEditorHeight();
            ensureBodyCursorVisible();
        });
        showInlineToast("Pasted from input");
    }

    private void clampEditorHeight() {
        if (finished || editorScroll == null || bodyInput == null) {
            return;
        }
        int targetHeight = bodyInput.getHeight() > maxEditorHeightPx
                ? maxEditorHeightPx
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        ViewGroup.LayoutParams lp = editorScroll.getLayoutParams();
        if (lp != null && lp.height != targetHeight) {
            lp.height = targetHeight;
            editorScroll.setLayoutParams(lp);
        }
        editorScroll.syncScrollbar();
    }

    private EditorInfo activateField(InImeEditText field) {
        if (finished || field == null) {
            return null;
        }
        focusedField = field;
        boolean isTitle = field == titleInput;
        titleInput.setActiveField(isTitle);
        bodyInput.setActiveField(!isTitle);
        updateSelectionActionBar();
        Runnable nextField = isTitle ? () -> activateField(bodyInput) : null;
        return NotesInputConnectionRouter.attachEditorField(
                field,
                nextField,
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
    private LinearLayout buildSelectionActionBar() {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(roundedStroke(
                palette.cardSurface, palette.hairlineStroke, dp(18), dp(1)));
        bar.setElevation(dp(8));
        bar.setPadding(dp(4), dp(2), dp(4), dp(2));
        bar.setClickable(true);

        bar.addView(buildSelectionChip("Cut", this::cutSelectedText));
        bar.addView(buildSelectionChip("Copy", this::copySelectedText));
        bar.addView(buildSelectionChip("Paste", this::pasteClipboardIntoField));
        bar.addView(buildSelectionChip("Select all", this::selectAllInActiveField));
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        chip.setLayoutParams(lp);
        return chip;
    }

    private void updateSelectionActionBar() {
        if (floatingSelectionPill == null || backdrop == null) {
            return;
        }
        InImeEditText field = activeEditField();
        if (field == null || !field.hasTextSelection() || field.isDraggingSelection()
                || !field.computeSelectionBoundsInView(tempSelRect)) {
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
        field.getLocationInWindow(fieldLoc);
        backdrop.getLocationInWindow(backdropLoc);
        float relX = fieldLoc[0] - backdropLoc[0];
        float relY = fieldLoc[1] - backdropLoc[1];

        float selLeft = relX + tempSelRect.left;
        float selTop = relY + tempSelRect.top;
        float selRight = relX + tempSelRect.right;
        float selBottom = relY + tempSelRect.bottom;

        // If body selection is scrolled completely out of the visible scroll viewport, hide pill.
        if (field == bodyInput && editorScroll != null) {
            int[] scrollLoc = new int[2];
            editorScroll.getLocationInWindow(scrollLoc);
            float scrollTop = scrollLoc[1] - backdropLoc[1];
            float scrollBottom = scrollTop + editorScroll.getHeight();
            if (selBottom < scrollTop || selTop > scrollBottom) {
                floatingSelectionPill.setVisibility(View.GONE);
                return;
            }
            selTop = Math.max(selTop, scrollTop);
            selBottom = Math.min(selBottom, scrollBottom);
        }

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
        // Anchor directly above selected text; flip below handles only if near the top edge.
        int targetY = Math.round(selTop - pillH - dp(10));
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

    private InImeEditText activeEditField() {
        if (focusedField != null) {
            return focusedField;
        }
        return bodyInput;
    }

    private void cutSelectedText() {
        InImeEditText field = activeEditField();
        if (field == null || !field.hasTextSelection()) {
            return;
        }
        Editable editable = field.getText();
        if (editable == null) {
            return;
        }
        int start = Math.max(0, Math.min(field.getSelectionStart(), field.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(field.getSelectionStart(), field.getSelectionEnd()));
        if (start >= end) {
            return;
        }
        String selected = editable.subSequence(start, end).toString();
        copyPlainTextToClipboard(selected);
        editable.delete(start, end);
        field.setSelection(start);
        updateSelectionActionBar();
        showInlineToast("Cut");
    }

    private void copySelectedText() {
        InImeEditText field = activeEditField();
        if (field == null || !field.hasTextSelection()) {
            return;
        }
        Editable editable = field.getText();
        if (editable == null) {
            return;
        }
        int start = Math.max(0, Math.min(field.getSelectionStart(), field.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(field.getSelectionStart(), field.getSelectionEnd()));
        if (start >= end) {
            return;
        }
        String selected = editable.subSequence(start, end).toString();
        if (copyPlainTextToClipboard(selected)) {
            field.setSelection(end);
            updateSelectionActionBar();
            showInlineToast("Copied");
        }
    }

    private void pasteClipboardIntoField() {
        InImeEditText field = activeEditField();
        if (field == null) {
            return;
        }
        Editable editable = field.getText();
        if (editable == null) {
            return;
        }
        String clipText = readClipboardText();
        if (clipText == null || clipText.isEmpty()) {
            showInlineToast("Clipboard empty");
            return;
        }
        int start = Math.max(0, Math.min(field.getSelectionStart(), field.getSelectionEnd()));
        int end = Math.min(editable.length(),
                Math.max(field.getSelectionStart(), field.getSelectionEnd()));
        editable.replace(start, end, clipText);
        field.setSelection(start + clipText.length());
        updateSelectionActionBar();
    }

    private void selectAllInActiveField() {
        InImeEditText field = activeEditField();
        if (field == null || field.length() == 0) {
            return;
        }
        field.setSelection(0, field.length());
        updateSelectionActionBar();
    }

    private boolean copyPlainTextToClipboard(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        try {
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Note", text));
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

    private int findVisibleGboardTop(FrameLayout host) {
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
        int maxBandHeight = Math.round(screenHeight * 0.82f);
        int minBandTop = dp(48);
        int bestTop = Integer.MAX_VALUE;
        if (host.getHeight() >= dp(36) && host.getHeight() < maxBandHeight
                && hostLoc[1] >= minBandTop) {
            bestTop = hostLoc[1];
        }
        int found = findTopmostVisibleBand(
                host, host, hostLoc[1], maxBandHeight, minBandTop, bestTop, 0);
        if (found == Integer.MAX_VALUE) {
            return hostLoc[1];
        }
        return found;
    }

    private int findTopmostVisibleBand(FrameLayout host, View current, int hostTop,
            int maxBandHeight, int minBandTop, int bestTop, int depth) {
        if (current == null || depth > 14 || current.getVisibility() != View.VISIBLE
                || !current.isAttachedToWindow() || current.getAlpha() <= 0.01f) {
            return bestTop;
        }
        if (current != host
                && current.getWidth() >= Math.round(host.getWidth() * 0.80f)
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
                bestTop = findTopmostVisibleBand(host, group.getChildAt(index), hostTop,
                        maxBandHeight, minBandTop, bestTop, depth + 1);
            }
        }
        return bestTop;
    }

    private void ensureBodyCursorVisible() {
        if (editorScroll == null || bodyInput == null) {
            return;
        }
        ScrollView sv = editorScroll.scrollView();
        sv.post(() -> {
            try {
                int viewport = sv.getHeight();
                if (viewport <= 0) {
                    return;
                }
                int lineTop = bodyInput.cursorLineTopPx();
                int lineBottom = bodyInput.cursorLineBottomPx();
                int scrollY = sv.getScrollY();
                if (lineBottom > scrollY + viewport - dp(8)) {
                    sv.scrollTo(0, lineBottom - viewport + dp(12));
                } else if (lineTop < scrollY) {
                    sv.scrollTo(0, Math.max(0, lineTop - dp(6)));
                }
            } catch (Throwable ignored) {
                // Ignore detached state.
            }
        });
    }

    private void copyWholeNote() {
        String title = titleInput == null || titleInput.getText() == null
                ? "" : titleInput.getText().toString();
        String body = bodyInput == null || bodyInput.getText() == null
                ? "" : bodyInput.getText().toString();
        String fullText = KeyboardNote.formatWholeText(title, body);
        if (fullText.trim().isEmpty()) {
            showInlineToast("Nothing to copy");
            return;
        }
        try {
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Note", fullText));
                showInlineToast("Copied");
            }
        } catch (Throwable ignored) {
            // Fail closed.
        }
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
        pill.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        pill.setTextColor(palette.toastText);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.toastSurface);
        bg.setCornerRadius(dp(16));
        pill.setBackground(bg);
        pill.setElevation(dp(4));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(10);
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

    private void saveIfNeeded() {
        if (titleInput == null || bodyInput == null) {
            return;
        }
        String title = titleInput.getText() == null ? "" : titleInput.getText().toString();
        String body = bodyInput.getText() == null ? "" : bodyInput.getText().toString();
        long now = System.currentTimeMillis();

        if (title.trim().isEmpty() && body.trim().isEmpty()) {
            if (editingNoteId != null) {
                GboardKeyboardNotesSettings.deleteNote(context, editingNoteId);
            }
            return;
        }
        String normalizedTitle = title.replace('\r', ' ').replace('\n', ' ').trim();
        if (editingNoteId != null
                && normalizedTitle.equals(initialTitle)
                && body.equals(initialBody)) {
            // Unchanged view/copy should not bump the note to the top.
            return;
        }
        KeyboardNote note = editingNoteId != null
                ? new KeyboardNote(editingNoteId, title, body, pinned, now)
                : KeyboardNote.createNew(title, body, pinned, now);
        GboardKeyboardNotesSettings.upsertNote(context, note);
        editingNoteId = note.id;
    }

    @SuppressLint("SetTextI18n")
    private LinearLayout buildDeleteConfirmationBar() {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(roundedStroke(
                palette.cardSurface,
                NotesPalette.withAlpha(palette.dangerText, 0x44),
                dp(14),
                dp(1)));
        bar.setPadding(dp(12), dp(6), dp(6), dp(6));

        TextView prompt = new TextView(context);
        prompt.setText("Delete this note?");
        prompt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        prompt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        prompt.setTextColor(palette.primaryText);
        prompt.setSingleLine(true);
        bar.addView(prompt, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView cancelBtn = new TextView(context);
        cancelBtn.setText("Cancel");
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cancelBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cancelBtn.setTextColor(palette.secondaryText);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setPadding(dp(12), 0, dp(12), 0);
        cancelBtn.setBackground(rippleRounded(0x00000000, palette.ripple, dp(15)));
        cancelBtn.setClickable(true);
        cancelBtn.setFocusable(true);
        cancelBtn.setOnClickListener(v -> hideDeleteConfirmation());
        bar.addView(cancelBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        TextView confirmBtn = new TextView(context);
        confirmBtn.setText("Delete");
        confirmBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        confirmBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        confirmBtn.setTextColor(palette.dangerText);
        confirmBtn.setGravity(Gravity.CENTER);
        confirmBtn.setPadding(dp(14), 0, dp(14), 0);
        confirmBtn.setBackground(rippleRounded(
                NotesPalette.withAlpha(palette.dangerText, 0x22),
                palette.ripple,
                dp(16)));
        confirmBtn.setClickable(true);
        confirmBtn.setFocusable(true);
        confirmBtn.setOnClickListener(v -> deleteAndClose());
        LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        confirmLp.setMarginStart(dp(4));
        bar.addView(confirmBtn, confirmLp);
        return bar;
    }

    private void toggleDeleteConfirmation() {
        if (deleteConfirmBar == null) {
            return;
        }
        boolean show = deleteConfirmBar.getVisibility() != View.VISIBLE;
        deleteConfirmBar.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void hideDeleteConfirmation() {
        if (deleteConfirmBar != null && deleteConfirmBar.getVisibility() == View.VISIBLE) {
            deleteConfirmBar.setVisibility(View.GONE);
        }
    }

    private void saveAndCloseToKeyboard() {
        if (finished) {
            return;
        }
        finished = true;
        saveIfNeeded();
        teardownWindow(true);
        if (listener != null) {
            listener.onCloseToKeyboard();
        }
    }

    private void saveAndOpenNotesMenu() {
        if (finished) {
            return;
        }
        finished = true;
        saveIfNeeded();
        teardownWindow(true);
        if (listener != null) {
            listener.onOpenNotesMenu();
        }
    }

    private void deleteAndClose() {
        if (finished) {
            return;
        }
        finished = true;
        if (editingNoteId != null) {
            GboardKeyboardNotesSettings.deleteNote(context, editingNoteId);
        }
        teardownWindow(true);
        if (listener != null) {
            listener.onDeleted();
        }
    }

    private void teardownWindow(boolean restoreHostKeyboard) {
        detachHostLayoutTrackers();
        cancelToast();
        mainHandler.removeCallbacksAndMessages(null);
        NotesInputConnectionRouter.clearEditorField();
        if (titleInput != null) {
            titleInput.setActiveField(false);
        }
        if (bodyInput != null) {
            bodyInput.setActiveField(false);
        }
        PopupWindow active = popup;
        popup = null;
        if (active != null) {
            try {
                if (active.isShowing()) {
                    active.dismiss();
                }
            } catch (Throwable ignored) {
                // Safe teardown.
            }
        }
        if (restoreHostKeyboard && switchedKeyboardMode && savedHostEditorInfo != null) {
            switchedKeyboardMode = false;
            switchImeToEditorInfo(savedHostEditorInfo);
        } else {
            switchedKeyboardMode = false;
        }
    }

    private ImageView buildIconButton(int iconId, int tint, int glyphDp, String description,
            Runnable onClick) {
        ImageView button = new ImageView(context);
        button.setImageDrawable(NotesIcons.create(context, iconId, tint, glyphDp));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setBackground(rippleRounded(0x00000000, palette.ripple, dp(18)));
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(v -> onClick.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        return button;
    }

    private GradientDrawable topRoundedStroke(int fillColor, int strokeColor,
            int radiusPx, int strokeWidthPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadii(new float[]{
                radiusPx, radiusPx, radiusPx, radiusPx,
                0f, 0f, 0f, 0f
        });
        drawable.setStroke(strokeWidthPx, strokeColor);
        return drawable;
    }

    private GradientDrawable roundedStroke(int fillColor, int strokeColor,
            int radiusPx, int strokeWidthPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(radiusPx);
        drawable.setStroke(strokeWidthPx, strokeColor);
        return drawable;
    }

    private Drawable rippleRounded(int fillColor, int rippleColor, int radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private int dp(int value) {
        return Math.max(1, Math.round(value * context.getResources().getDisplayMetrics().density));
    }
}
