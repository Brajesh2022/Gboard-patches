package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.app.Activity;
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
import android.text.InputType;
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
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Lightweight translucent Material 3 bottom-sheet editor Activity.
 * Because it is a real Android Activity, Gboard opens normally underneath with full
 * swipe typing, voice input, autocomplete, and Custom AI Writing Tools.
 */
public final class GboardNotesEditorActivity extends Activity {
    public static final String EXTRA_NOTE_ID =
            "dev.jason.gboardpatches.extension.keyboardnotes.EXTRA_NOTE_ID";
    public static final String EXTRA_FROM_IME_PANEL =
            "dev.jason.gboardpatches.extension.keyboardnotes.EXTRA_FROM_IME_PANEL";

    private NotesPalette palette;
    private String editingNoteId;
    private boolean fromImePanel;
    private boolean pinned;
    private boolean committedOrDiscarded;

    private EditText titleInput;
    private EditText bodyInput;
    private ImageView pinButton;
    private LinearLayout sheet;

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
            pinned = false;
        } else {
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
        updatePinIcon();
        focusAndShowKeyboard();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        saveAndFinish();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        saveIfNeeded();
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
        scrim.setOnClickListener(v -> saveAndFinish());

        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setFocusable(true);
        sheet.setBackground(topRounded(palette.panelSurface, dp(24)));
        sheet.setElevation(dp(8));
        sheet.setPadding(dp(8), dp(6), dp(8), dp(10));

        // Minimal Google top bar: Close (left) · Pin + Delete + Done pill (right)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), dp(2), dp(6), dp(2));

        topBar.addView(buildIconButton(
                NotesIcons.CLOSE, palette.secondaryText, 20, "Close", this::saveAndFinish));

        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        pinButton = buildIconButton(
                pinned ? NotesIcons.PIN_FILLED : NotesIcons.PIN_OUTLINE,
                pinned ? palette.accentTint : palette.secondaryText,
                19,
                "Pin note",
                () -> {
                    pinned = !pinned;
                    updatePinIcon();
                });
        topBar.addView(pinButton);

        if (existing != null) {
            ImageView deleteBtn = buildIconButton(
                    NotesIcons.DELETE, palette.dangerText, 19, "Delete note",
                    this::deleteAndFinish);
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
        doneButton.setOnClickListener(v -> saveAndFinish());
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        doneLp.setMarginStart(dp(8));
        topBar.addView(doneButton, doneLp);

        sheet.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        // Scrollable borderless Google Keep-style Title + Note composer
        ScrollView editorScroll = new ScrollView(this);
        editorScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        editorScroll.setFillViewport(false);

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(12), dp(4), dp(12), dp(8));

        titleInput = new EditText(this);
        titleInput.setBackground(null);
        titleInput.setHint("Title");
        titleInput.setHintTextColor(palette.mutedIcon);
        titleInput.setTextColor(palette.primaryText);
        titleInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        titleInput.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleInput.setSingleLine(true);
        titleInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        titleInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        titleInput.setPadding(0, dp(6), 0, dp(6));
        if (existing != null && existing.hasTitle()) {
            titleInput.setText(existing.title);
        }
        fields.addView(titleInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        bodyInput.setMaxLines(12);
        bodyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bodyInput.setPadding(0, dp(4), 0, dp(8));
        if (existing != null && !existing.body.isEmpty()) {
            bodyInput.setText(existing.body);
            bodyInput.setSelection(existing.body.length());
        }
        fields.addView(bodyInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        editorScroll.addView(fields, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxEditorHeight = Math.max(dp(180),
                Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f));
        sheet.addView(editorScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        editorScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t > maxEditorHeight) {
                ViewGroup.LayoutParams lp = editorScroll.getLayoutParams();
                if (lp != null && lp.height != maxEditorHeight) {
                    lp.height = maxEditorHeight;
                    editorScroll.setLayoutParams(lp);
                }
            }
        });

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM;
        scrim.addView(sheet, sheetLp);

        installInsetHandling(scrim);

        sheet.setAlpha(0f);
        sheet.setTranslationY(dp(24));
        sheet.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        return scrim;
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

    private void updatePinIcon() {
        if (pinButton == null) {
            return;
        }
        pinButton.setImageDrawable(NotesIcons.create(
                this,
                pinned ? NotesIcons.PIN_FILLED : NotesIcons.PIN_OUTLINE,
                pinned ? palette.accentTint : palette.secondaryText,
                19));
        pinButton.setContentDescription(pinned ? "Unpin note" : "Pin note");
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
        KeyboardNote note = editingNoteId != null
                ? new KeyboardNote(editingNoteId, title, body, pinned, now)
                : KeyboardNote.createNew(title, body, pinned, now);
        GboardKeyboardNotesSettings.upsertNote(this, note);
        editingNoteId = note.id;
    }

    private void saveAndFinish() {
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
