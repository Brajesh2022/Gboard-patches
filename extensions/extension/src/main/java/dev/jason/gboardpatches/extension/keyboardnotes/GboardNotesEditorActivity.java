package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Lightweight translucent Material 3 bottom-sheet editor Activity.
 * Compact header places Title inline right after Close, alongside Copy, Delete, and Done.
 * Displays a clear Material 3 vertical scrollbar whenever the note body overflows.
 */
public final class GboardNotesEditorActivity extends Activity {
    public static final String EXTRA_NOTE_ID =
            "dev.jason.gboardpatches.extension.keyboardnotes.EXTRA_NOTE_ID";
    public static final String EXTRA_FROM_IME_PANEL =
            "dev.jason.gboardpatches.extension.keyboardnotes.EXTRA_FROM_IME_PANEL";

    private static final String INLINE_TOAST_TAG = "gboard-notes-editor-toast";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable dismissToastRunnable;

    private NotesPalette palette;
    private String editingNoteId;
    private String initialTitle = "";
    private String initialBody = "";
    private boolean fromImePanel;
    private boolean pinned;
    private boolean committedOrDiscarded;

    private EditText titleInput;
    private EditText bodyInput;
    private ImageView leadingButton;
    private NotesScrollContainer editorScroll;
    private FrameLayout sheetContainer;

    public static Intent createLaunchIntent(Context context, String noteId, boolean fromImePanel) {
        Intent intent = new Intent(context, GboardNotesEditorActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        if (noteId != null && !noteId.isEmpty()) {
            intent.putExtra(EXTRA_NOTE_ID, noteId);
        }
        intent.putExtra(EXTRA_FROM_IME_PANEL, fromImePanel);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        palette = NotesPalette.from(this);
        configureWindow();

        editingNoteId = getIntent() != null ? getIntent().getStringExtra(EXTRA_NOTE_ID) : null;
        fromImePanel = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_FROM_IME_PANEL, false);

        KeyboardNote existing = editingNoteId != null
                ? GboardKeyboardNotesSettings.snapshot(this).findNote(editingNoteId) : null;
        if (existing == null) {
            editingNoteId = null;
            initialTitle = "";
            initialBody = "";
            pinned = false;
        } else {
            initialTitle = existing.title;
            initialBody = existing.body;
            pinned = existing.pinned;
        }

        setContentView(buildContentView(existing));
        focusAndShowKeyboard();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        editingNoteId = intent != null ? intent.getStringExtra(EXTRA_NOTE_ID) : null;
        fromImePanel = intent != null && intent.getBooleanExtra(EXTRA_FROM_IME_PANEL, false);
        committedOrDiscarded = false;

        KeyboardNote existing = editingNoteId != null
                ? GboardKeyboardNotesSettings.snapshot(this).findNote(editingNoteId) : null;
        if (existing == null) {
            editingNoteId = null;
            pinned = false;
            if (titleInput != null) {
                titleInput.setText("");
            }
            if (bodyInput != null) {
                bodyInput.setText("");
            }
        } else {
            pinned = existing.pinned;
            if (titleInput != null) {
                titleInput.setText(existing.title);
            }
            if (bodyInput != null) {
                bodyInput.setText(existing.body);
                bodyInput.setSelection(bodyInput.getText().length());
            }
        }
        updateLeadingButton();
        syncEditorScrollbar();
        focusAndShowKeyboard();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        saveAndCloseToKeyboard();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        saveIfNeeded();
    }

    @Override
    protected void onDestroy() {
        cancelToast();
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    private void configureWindow() {
        Window window = getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
    }

    @SuppressLint("SetTextI18n")
    private View buildContentView(KeyboardNote existing) {
        final FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(palette.scrim);
        scrim.setOnClickListener(v -> saveAndCloseToKeyboard());

        sheetContainer = new FrameLayout(this);
        sheetContainer.setClickable(true);
        sheetContainer.setFocusable(true);
        sheetContainer.setBackground(topRounded(palette.panelSurface, dp(24)));
        sheetContainer.setElevation(dp(8));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(8), dp(6), dp(8), dp(10));

        // Compact header: [⌄ Notes menu / × Close] [Title inline] [Copy] [Delete] [Done]
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(2), dp(2), dp(6), dp(2));

        leadingButton = buildIconButton(
                fromImePanel ? NotesIcons.CHEVRON_DOWN : NotesIcons.CLOSE,
                palette.secondaryText,
                20,
                fromImePanel ? "Show saved notes" : "Close",
                () -> {
                    if (fromImePanel) {
                        saveAndOpenNotesMenu();
                    } else {
                        saveAndCloseToKeyboard();
                    }
                });
        topBar.addView(leadingButton);

        titleInput = new EditText(this);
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

        ImageView copyBtn = buildIconButton(
                NotesIcons.COPY, palette.secondaryText, 19, "Copy whole note",
                this::copyWholeNote);
        topBar.addView(copyBtn);

        if (existing != null) {
            ImageView deleteBtn = buildIconButton(
                    NotesIcons.DELETE, palette.dangerText, 19, "Delete note",
                    this::confirmDelete);
            LinearLayout.LayoutParams delLp = (LinearLayout.LayoutParams) deleteBtn.getLayoutParams();
            delLp.setMarginStart(dp(2));
            topBar.addView(deleteBtn, delLp);
        }

        TextView doneButton = new TextView(this);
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

        sheet.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        View hairline = new View(this);
        hairline.setBackgroundColor(palette.hairlineStroke);
        LinearLayout.LayoutParams hairlineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        hairlineLp.setMargins(dp(8), dp(2), dp(8), dp(4));
        sheet.addView(hairline, hairlineLp);

        // Scrollable note body with visible Material 3 scrollbar whenever content overflows.
        editorScroll = new NotesScrollContainer(this, palette);

        bodyInput = new EditText(this);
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
        bodyInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                syncEditorScrollbar();
            }
        });

        editorScroll.setContentView(bodyInput);

        final int defaultMaxHeight = Math.max(dp(160),
                Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f));
        sheet.addView(editorScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Runnable updateHeightAndScrollbar = () -> {
            if (editorScroll == null || bodyInput == null) {
                return;
            }
            int availableAboveIme = scrim.getHeight() - scrim.getPaddingTop()
                    - scrim.getPaddingBottom() - dp(72);
            int maxEditorHeight = availableAboveIme > dp(120)
                    ? Math.min(defaultMaxHeight, availableAboveIme)
                    : defaultMaxHeight;
            int targetHeight = bodyInput.getHeight() > maxEditorHeight
                    ? maxEditorHeight
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            ViewGroup.LayoutParams lp = editorScroll.getLayoutParams();
            if (lp != null && lp.height != targetHeight) {
                lp.height = targetHeight;
                editorScroll.setLayoutParams(lp);
            }
            editorScroll.syncScrollbar();
        };
        View.OnLayoutChangeListener heightAndScrollbarListener =
                (v, l, t, r, b, ol, ot, or, ob) -> editorScroll.post(updateHeightAndScrollbar);
        scrim.addOnLayoutChangeListener(heightAndScrollbarListener);
        editorScroll.addOnLayoutChangeListener(heightAndScrollbarListener);
        bodyInput.addOnLayoutChangeListener(heightAndScrollbarListener);

        sheetContainer.addView(sheet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM;
        scrim.addView(sheetContainer, sheetLp);

        installInsetHandling(scrim);

        sheetContainer.setAlpha(0f);
        sheetContainer.setTranslationY(dp(24));
        sheetContainer.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        return scrim;
    }

    private void syncEditorScrollbar() {
        if (editorScroll != null) {
            editorScroll.syncScrollbar();
        }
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
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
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

        TextView pill = new TextView(this);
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

    private void installInsetHandling(FrameLayout scrim) {
        scrim.setOnApplyWindowInsetsListener((view, insets) -> {
            int topInset = 0;
            int bottomInset = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                topInset = bars.top;
                bottomInset = Math.max(bars.bottom, ime.bottom);
            } else {
                topInset = insets.getSystemWindowInsetTop();
                bottomInset = insets.getSystemWindowInsetBottom();
            }
            scrim.setPadding(0, topInset + dp(16), 0, bottomInset);
            return insets;
        });
    }

    private void focusAndShowKeyboard() {
        if (bodyInput == null) {
            return;
        }
        bodyInput.requestFocus();
        bodyInput.setSelection(bodyInput.getText().length());
        bodyInput.post(() -> {
            try {
                InputMethodManager imm = getSystemService(InputMethodManager.class);
                if (imm != null) {
                    imm.showSoftInput(bodyInput, InputMethodManager.SHOW_IMPLICIT);
                }
            } catch (Throwable ignored) {
                // Soft input already requested via windowSoftInputMode.
            }
        });
    }

    private void saveIfNeeded() {
        if (committedOrDiscarded || titleInput == null || bodyInput == null) {
            return;
        }
        String title = titleInput.getText() == null ? "" : titleInput.getText().toString();
        String body = bodyInput.getText() == null ? "" : bodyInput.getText().toString();
        long now = System.currentTimeMillis();

        if (title.trim().isEmpty() && body.trim().isEmpty()) {
            if (editingNoteId != null) {
                GboardKeyboardNotesSettings.deleteNote(this, editingNoteId);
            }
            return;
        }
        String normalizedTitle = title.replace('\r', ' ').replace('\n', ' ').trim();
        if (editingNoteId != null
                && normalizedTitle.equals(initialTitle)
                && body.equals(initialBody)) {
            return;
        }
        KeyboardNote note = editingNoteId != null
                ? new KeyboardNote(editingNoteId, title, body, pinned, now)
                : KeyboardNote.createNew(title, body, pinned, now);
        GboardKeyboardNotesSettings.upsertNote(this, note);
        editingNoteId = note.id;
    }

    private void confirmDelete() {
        if (isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete this note?")
                .setMessage("This note will be permanently deleted.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> deleteAndFinish())
                .show();
    }

    private void updateLeadingButton() {
        if (leadingButton == null) {
            return;
        }
        leadingButton.setImageDrawable(NotesIcons.create(
                this,
                fromImePanel ? NotesIcons.CHEVRON_DOWN : NotesIcons.CLOSE,
                palette.secondaryText,
                20));
        leadingButton.setContentDescription(fromImePanel ? "Show saved notes" : "Close");
    }

    private void saveAndCloseToKeyboard() {
        saveIfNeeded();
        committedOrDiscarded = true;
        GboardKeyboardNotesRuntime.clearReopenAfterEditor();
        finish();
    }

    private void saveAndOpenNotesMenu() {
        saveIfNeeded();
        committedOrDiscarded = true;
        if (fromImePanel) {
            GboardKeyboardNotesRuntime.markReopenAfterEditor();
        }
        finish();
    }

    private void deleteAndFinish() {
        committedOrDiscarded = true;
        if (editingNoteId != null) {
            GboardKeyboardNotesSettings.deleteNote(this, editingNoteId);
        }
        if (fromImePanel) {
            GboardKeyboardNotesRuntime.markReopenAfterEditor();
        }
        finish();
    }

    private ImageView buildIconButton(int iconId, int tint, int glyphDp, String description,
            Runnable onClick) {
        ImageView button = new ImageView(this);
        button.setImageDrawable(NotesIcons.create(this, iconId, tint, glyphDp));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setBackground(rippleRounded(0x00000000, palette.ripple, dp(18)));
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(v -> onClick.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        return button;
    }

    private GradientDrawable topRounded(int fillColor, int radiusPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadii(new float[]{
                radiusPx, radiusPx, radiusPx, radiusPx,
                0f, 0f, 0f, 0f
        });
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
        return Math.max(1, Math.round(value * getResources().getDisplayMetrics().density));
    }
}
