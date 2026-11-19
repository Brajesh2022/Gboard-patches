package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Pure in-IME floating Material 3 Note Editor sheet anchored flush above Gboard's toolbar.
 * Never launches an Activity, never pauses the host app (e.g. WhatsApp), and never closes
 * or flickers the keyboard.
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
    private final boolean pinned;
    private boolean finished;

    private PopupWindow popup;
    private FrameLayout sheetContainer;
    private InImeEditText titleInput;
    private InImeEditText bodyInput;
    private NotesScrollContainer editorScroll;
    private Runnable dismissToastRunnable;
    private int currentPopupY;
    private int currentPopupHeight;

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

    void saveAndDismissSilently() {
        if (finished) {
            return;
        }
        finished = true;
        saveIfNeeded();
        teardownWindow();
    }

    @SuppressLint({"SetTextI18n", "ClickableViewAccessibility"})
    private boolean open(KeyboardNote existing) {
        try {
            // Finish any composing word in the host app before redirecting input to our note.
            try {
                var hostIc = NotesInputConnectionRouter.unwrapHost(ime.getCurrentInputConnection());
                if (hostIc != null) {
                    hostIc.finishComposingText();
                }
            } catch (Throwable ignored) {
                // Best effort.
            }

            sheetContainer = new FrameLayout(context);
            sheetContainer.setBackground(topRoundedStroke(
                    palette.panelSurface, palette.hairlineStroke, dp(22), dp(1)));
            sheetContainer.setElevation(dp(8));
            sheetContainer.setClickable(true);
            sheetContainer.setFocusable(true);

            LinearLayout content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(8), dp(6), dp(8), dp(8));

            // Compact header: [⌄ Notes menu] [Title inline] [Copy] [Delete] [Done]
            LinearLayout topBar = new LinearLayout(context);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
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

            topBar.addView(buildIconButton(
                    NotesIcons.COPY, palette.secondaryText, 19, "Copy whole note",
                    this::copyWholeNote));

            if (existing != null) {
                ImageView deleteBtn = buildIconButton(
                        NotesIcons.DELETE, palette.dangerText, 19, "Delete note",
                        this::deleteAndClose);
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
            bodyInput.setPadding(dp(12), dp(6), dp(16), dp(12));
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
                }

                @Override
                public void afterTextChanged(Editable s) {
                    mainHandler.post(() -> {
                        updateSheetBounds();
                        ensureBodyCursorVisible();
                    });
                }
            });

            editorScroll.setContentView(bodyInput);
            content.addView(editorScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            sheetContainer.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            int width = Math.max(dp(260), host.getWidth());
            int[] bounds = computePopupBounds(width);
            currentPopupY = bounds[0];
            currentPopupHeight = bounds[1];

            popup = new PopupWindow(sheetContainer, width, currentPopupHeight, false);
            popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            popup.setTouchable(true);
            popup.setOutsideTouchable(true);
            popup.setClippingEnabled(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                popup.setIsLaidOutInScreen(true);
            }
            popup.setTouchInterceptor((view, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    int[] sheetLoc = new int[2];
                    sheetContainer.getLocationOnScreen(sheetLoc);
                    // Only dismiss when tapping the space ABOVE the note sheet;
                    // touches below belong to Gboard's keyboard keys.
                    if (event.getRawY() < sheetLoc[1]) {
                        saveAndCloseToKeyboard();
                    }
                    return false;
                }
                return false;
            });

            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            popup.showAtLocation(host, Gravity.TOP | Gravity.START, hostLoc[0], currentPopupY);

            sheetContainer.setAlpha(0f);
            sheetContainer.setTranslationY(dp(12));
            sheetContainer.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(140L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();

            activateField(bodyInput);
            mainHandler.post(() -> {
                updateSheetBounds();
                editorScroll.syncScrollbar();
            });
            return true;
        } catch (Throwable ignored) {
            teardownWindow();
            return false;
        }
    }

    private void activateField(InImeEditText field) {
        if (finished || field == null) {
            return;
        }
        boolean isTitle = field == titleInput;
        titleInput.setActiveField(isTitle);
        bodyInput.setActiveField(!isTitle);
        Runnable nextField = isTitle ? () -> activateField(bodyInput) : null;
        NotesInputConnectionRouter.attachEditorField(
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

    private void updateSheetBounds() {
        if (finished || popup == null || !popup.isShowing() || !host.isAttachedToWindow()) {
            return;
        }
        int width = Math.max(dp(260), host.getWidth());
        int[] bounds = computePopupBounds(width);
        int nextY = bounds[0];
        int nextHeight = bounds[1];
        if (nextY != currentPopupY || nextHeight != currentPopupHeight) {
            currentPopupY = nextY;
            currentPopupHeight = nextHeight;
            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            popup.update(hostLoc[0], currentPopupY, width, currentPopupHeight);
        }
        editorScroll.syncScrollbar();
    }

    private int[] computePopupBounds(int width) {
        int gboardTop = findVisibleGboardTop(host);
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
        int topSafe = dp(40);
        int availableAbove = Math.max(dp(150), gboardTop - topSafe);
        int maxSheetHeight = Math.min(
                availableAbove,
                Math.max(dp(190), Math.round(screenHeight * 0.40f)));
        int minSheetHeight = Math.min(maxSheetHeight, dp(168));

        int desiredBodyHeight = dp(104);
        if (bodyInput != null) {
            int bodyWidth = Math.max(dp(160), width - dp(16));
            bodyInput.measure(
                    View.MeasureSpec.makeMeasureSpec(bodyWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            desiredBodyHeight = Math.max(dp(104), bodyInput.getMeasuredHeight());
        }
        int chromeHeight = dp(68);
        int desiredHeight = Math.max(minSheetHeight, Math.min(maxSheetHeight,
                desiredBodyHeight + chromeHeight));
        int y = Math.max(topSafe, gboardTop - desiredHeight);
        return new int[]{y, desiredHeight};
    }

    private int findVisibleGboardTop(FrameLayout host) {
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        int found = findTopmostVisibleBand(host, host, hostLoc[1], Integer.MAX_VALUE, 0);
        if (found == Integer.MAX_VALUE) {
            return hostLoc[1];
        }
        return found;
    }

    private int findTopmostVisibleBand(FrameLayout host, View current, int hostTop,
            int bestTop, int depth) {
        if (current == null || depth > 14 || current.getVisibility() != View.VISIBLE
                || !current.isAttachedToWindow()) {
            return bestTop;
        }
        if (current != host
                && current.getWidth() >= Math.round(host.getWidth() * 0.85f)
                && current.getHeight() >= dp(36)
                && current.getHeight() < Math.round(host.getHeight() * 0.98f)) {
            int[] loc = new int[2];
            current.getLocationOnScreen(loc);
            if (loc[1] >= hostTop) {
                bestTop = Math.min(bestTop, loc[1]);
            }
        }
        if (current instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                bestTop = findTopmostVisibleBand(host, group.getChildAt(index), hostTop,
                        bestTop, depth + 1);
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
        KeyboardNote note = editingNoteId != null
                ? new KeyboardNote(editingNoteId, title, body, pinned, now)
                : KeyboardNote.createNew(title, body, pinned, now);
        GboardKeyboardNotesSettings.upsertNote(context, note);
        editingNoteId = note.id;
    }

    private void saveAndCloseToKeyboard() {
        if (finished) {
            return;
        }
        finished = true;
        saveIfNeeded();
        teardownWindow();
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
        teardownWindow();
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
        teardownWindow();
        if (listener != null) {
            listener.onDeleted();
        }
    }

    private void teardownWindow() {
        cancelToast();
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
