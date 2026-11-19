package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Minimalist Google Material 3 Notes panel mounted flush over Gboard's keyboard area.
 * Supports 1-column list (default) and 2-column grid, discreet 1-tap edit icon per card,
 * inline contextual header actions on long-press, and non-blocking Undo micro-toasts.
 */
final class GboardNotesPanelView {
    static final String PANEL_TAG = "gboard-patches-keyboard-notes-panel";
    private static final String TOAST_TAG = "gboard-patches-keyboard-notes-toast";
    private static final int MIN_PANEL_HEIGHT_DP = 200;
    private static final long ANIMATION_MS = 140L;

    interface PanelListener {
        void onDismiss();

        void onCreateNew();

        void onCaptureField();

        void onInsert(KeyboardNote note);

        void onEdit(KeyboardNote note);

        void onTogglePin(KeyboardNote note);

        void onCopy(KeyboardNote note);

        void onDelete(KeyboardNote note);
    }

    private static final class KeyboardBounds {
        final int topMargin;
        final int height;

        KeyboardBounds(int topMargin, int height) {
            this.topMargin = topMargin;
            this.height = height;
        }
    }

    private GboardNotesPanelView() {
    }

    static boolean isShowing(FrameLayout host) {
        return findPanel(host) != null;
    }

    static void dismiss(FrameLayout host) {
        if (host == null) {
            return;
        }
        for (int index = host.getChildCount() - 1; index >= 0; index--) {
            View child = host.getChildAt(index);
            if (child != null && PANEL_TAG.equals(child.getTag())) {
                host.removeViewAt(index);
            }
        }
    }

    static void show(FrameLayout host, GboardKeyboardNotesSettings.Snapshot settings,
            String selectedNoteId, PanelListener listener, boolean animate) {
        if (host == null || settings == null || listener == null) {
            return;
        }
        Context context = host.getContext();
        NotesPalette palette = NotesPalette.from(context);
        KeyboardBounds bounds = resolveKeyboardBounds(host);

        KeyboardNote selectedNote = selectedNoteId == null ? null : settings.findNote(selectedNoteId);
        String activeSelectionId = selectedNote != null ? selectedNote.id : null;

        FrameLayout panelRoot = new FrameLayout(context);
        panelRoot.setTag(PANEL_TAG);
        panelRoot.setBackgroundColor(palette.panelSurface);
        // Consume touches so taps on empty space never bleed through to keyboard keys underneath.
        panelRoot.setClickable(true);
        panelRoot.setFocusable(true);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(
                buildHeader(context, palette, settings, selectedNote, listener,
                        () -> show(host, settings, null, listener, false)),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 46)));

        View hairline = new View(context);
        hairline.setBackgroundColor(palette.hairlineStroke);
        column.addView(hairline, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));

        if (settings.notes.isEmpty()) {
            column.addView(
                    buildEmptyState(context, palette, listener),
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            ScrollView scroll = buildNotesScroll(
                    context, palette, settings, activeSelectionId, listener,
                    nextSelectedId -> show(host, settings, nextSelectedId, listener, false));
            column.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        panelRoot.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View existingPanel = findPanel(host);
        int savedScrollY = extractScrollY(existingPanel);
        dismiss(host);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bounds.height);
        params.gravity = Gravity.TOP;
        params.topMargin = bounds.topMargin;

        if (animate) {
            panelRoot.setAlpha(0f);
            panelRoot.setTranslationY(dp(context, 6));
            panelRoot.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(ANIMATION_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        host.addView(panelRoot, params);
        panelRoot.bringToFront();

        if (!animate && savedScrollY > 0) {
            restoreScrollY(panelRoot, savedScrollY);
        }
    }

    static void showToast(FrameLayout host, String message, String actionLabel, Runnable onAction) {
        FrameLayout panelRoot = findPanel(host);
        if (panelRoot == null || message == null || message.isEmpty()) {
            return;
        }
        dismissToast(host);
        Context context = panelRoot.getContext();
        NotesPalette palette = NotesPalette.from(context);

        LinearLayout pill = new LinearLayout(context);
        pill.setTag(TOAST_TAG);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(context, 14), 0, dp(context, actionLabel != null ? 8 : 14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.toastSurface);
        bg.setCornerRadius(dp(context, 18));
        pill.setBackground(bg);
        pill.setElevation(dp(context, 4));

        TextView label = new TextView(context);
        label.setText(message);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        label.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        label.setTextColor(palette.toastText);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        pill.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (actionLabel != null && !actionLabel.isEmpty() && onAction != null) {
            TextView action = new TextView(context);
            action.setText(actionLabel);
            action.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            action.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            action.setTextColor(palette.toastActionText);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6));
            action.setBackground(rippleRounded(0x00000000, palette.ripple, dp(context, 14)));
            action.setClickable(true);
            action.setFocusable(true);
            action.setOnClickListener(v -> {
                dismissToast(host);
                onAction.run();
            });
            LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionLp.setMarginStart(dp(context, 6));
            pill.addView(action, actionLp);
        }

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 34));
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = dp(context, 10);
        params.leftMargin = dp(context, 16);
        params.rightMargin = dp(context, 16);

        pill.setAlpha(0f);
        pill.setTranslationY(dp(context, 6));
        panelRoot.addView(pill, params);
        pill.bringToFront();
        pill.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(120L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    static void dismissToast(FrameLayout host) {
        FrameLayout panelRoot = findPanel(host);
        if (panelRoot == null) {
            return;
        }
        for (int index = panelRoot.getChildCount() - 1; index >= 0; index--) {
            View child = panelRoot.getChildAt(index);
            if (child != null && TOAST_TAG.equals(child.getTag())) {
                panelRoot.removeViewAt(index);
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private static LinearLayout buildHeader(
            Context context,
            NotesPalette palette,
            GboardKeyboardNotesSettings.Snapshot settings,
            KeyboardNote selectedNote,
            PanelListener listener,
            Runnable clearSelection) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 6), 0, dp(context, 10), 0);

        if (selectedNote != null) {
            header.addView(buildIconButton(
                    context, palette, NotesIcons.CLOSE, palette.primaryText, 20, "Cancel selection",
                    clearSelection));

            TextView selectedLabel = new TextView(context);
            selectedLabel.setText("Note selected");
            selectedLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            selectedLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            selectedLabel.setTextColor(palette.primaryText);
            selectedLabel.setSingleLine(true);
            selectedLabel.setPadding(dp(context, 4), 0, dp(context, 8), 0);
            header.addView(selectedLabel, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            header.addView(buildIconButton(
                    context, palette, NotesIcons.EDIT, palette.primaryText, 19, "Edit note",
                    () -> listener.onEdit(selectedNote)));
            header.addView(buildIconButton(
                    context, palette,
                    selectedNote.pinned ? NotesIcons.PIN_FILLED : NotesIcons.PIN_OUTLINE,
                    selectedNote.pinned ? palette.accentTint : palette.primaryText,
                    19,
                    selectedNote.pinned ? "Unpin note" : "Pin note",
                    () -> listener.onTogglePin(selectedNote)));
            header.addView(buildIconButton(
                    context, palette, NotesIcons.COPY, palette.primaryText, 19, "Copy note",
                    () -> {
                        clearSelection.run();
                        listener.onCopy(selectedNote);
                    }));
            header.addView(buildIconButton(
                    context, palette, NotesIcons.DELETE, palette.dangerText, 19, "Delete note",
                    () -> listener.onDelete(selectedNote)));
            return header;
        }

        header.addView(buildIconButton(
                context, palette, NotesIcons.ARROW_BACK, palette.primaryText, 20,
                "Back to keyboard", listener::onDismiss));

        TextView title = new TextView(context);
        title.setText("Notes");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(palette.primaryText);
        title.setSingleLine(true);
        title.setPadding(dp(context, 4), 0, dp(context, 8), 0);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (settings.showCaptureButton) {
            View capture = buildIconButton(
                    context, palette, NotesIcons.CAPTURE, palette.secondaryText, 20,
                    "Save text from field", listener::onCaptureField);
            LinearLayout.LayoutParams captureLp =
                    (LinearLayout.LayoutParams) capture.getLayoutParams();
            captureLp.setMarginEnd(dp(context, 4));
            header.addView(capture, captureLp);
        }

        header.addView(buildTonalNewButton(context, palette, "New", listener::onCreateNew));
        return header;
    }

    @SuppressLint("SetTextI18n")
    private static LinearLayout buildEmptyState(Context context, NotesPalette palette,
            PanelListener listener) {
        LinearLayout empty = new LinearLayout(context);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 16));

        ImageView icon = new ImageView(context);
        icon.setImageDrawable(NotesIcons.create(context, NotesIcons.NOTE_OUTLINE,
                palette.mutedIcon, 28));
        empty.addView(icon, new LinearLayout.LayoutParams(dp(context, 28), dp(context, 28)));

        TextView message = new TextView(context);
        message.setText("No notes yet");
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        message.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        message.setTextColor(palette.secondaryText);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = dp(context, 8);
        msgLp.bottomMargin = dp(context, 14);
        empty.addView(message, msgLp);

        empty.addView(buildTonalNewButton(context, palette, "New note", listener::onCreateNew));
        return empty;
    }

    private interface SelectionCallback {
        void onSelect(String noteId);
    }

    private static ScrollView buildNotesScroll(
            Context context,
            NotesPalette palette,
            GboardKeyboardNotesSettings.Snapshot settings,
            String selectedNoteId,
            PanelListener listener,
            SelectionCallback selectionCallback) {
        final ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setClipToPadding(false);
        styleScrollbar(context, scroll, palette);

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 48));

        List<KeyboardNote> pinned = settings.pinnedNotes();
        List<KeyboardNote> others = settings.unpinnedNotes();
        boolean grid = settings.isGridLayout();

        if (!pinned.isEmpty()) {
            content.addView(buildSectionLabel(context, palette, "Pinned", false));
            appendNotesGroup(content, context, palette, pinned, grid, selectedNoteId,
                    listener, selectionCallback);
        }
        if (!others.isEmpty()) {
            if (!pinned.isEmpty()) {
                content.addView(buildSectionLabel(context, palette, "Others", true));
            }
            appendNotesGroup(content, context, palette, others, grid, selectedNoteId,
                    listener, selectionCallback);
        }

        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.post(() -> {
            try {
                boolean overflows = content.getHeight() > scroll.getHeight();
                scroll.setScrollbarFadingEnabled(!overflows);
            } catch (Throwable ignored) {
                // Ignore detached state.
            }
        });
        return scroll;
    }

    private static void appendNotesGroup(
            LinearLayout container,
            Context context,
            NotesPalette palette,
            List<KeyboardNote> notes,
            boolean grid,
            String selectedNoteId,
            PanelListener listener,
            SelectionCallback selectionCallback) {
        int gap = dp(context, 8);
        if (!grid) {
            for (int index = 0; index < notes.size(); index++) {
                View card = buildNoteCard(
                        context, palette, notes.get(index), false, selectedNoteId,
                        listener, selectionCallback);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (index > 0) {
                    lp.topMargin = gap;
                }
                container.addView(card, lp);
            }
            return;
        }

        for (int index = 0; index < notes.size(); index += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);

            View left = buildNoteCard(
                    context, palette, notes.get(index), true, selectedNoteId,
                    listener, selectionCallback);
            row.addView(left, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            View spacer = new View(context);
            row.addView(spacer, new LinearLayout.LayoutParams(gap, 1));

            if (index + 1 < notes.size()) {
                View right = buildNoteCard(
                        context, palette, notes.get(index + 1), true, selectedNoteId,
                        listener, selectionCallback);
                row.addView(right, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            } else {
                View emptySlot = new View(context);
                row.addView(emptySlot, new LinearLayout.LayoutParams(0, 1, 1f));
            }

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (index > 0) {
                rowLp.topMargin = gap;
            }
            container.addView(row, rowLp);
        }
    }

    private static View buildNoteCard(
            Context context,
            NotesPalette palette,
            KeyboardNote note,
            boolean grid,
            String selectedNoteId,
            PanelListener listener,
            SelectionCallback selectionCallback) {
        boolean selected = note.id.equals(selectedNoteId);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 9), dp(context, 6), dp(context, 10));
        card.setBackground(selected
                ? rippleRoundedStroke(palette.cardSurface, palette.accentTint,
                        palette.ripple, dp(context, 14), dp(context, 2))
                : rippleRounded(palette.cardSurface, palette.ripple, dp(context, 14)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            if (selectedNoteId != null) {
                selectionCallback.onSelect(selected ? null : note.id);
                return;
            }
            listener.onInsert(note);
        });
        card.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            selectionCallback.onSelect(selected ? null : note.id);
            return true;
        });

        int maxBodyLines = grid ? 4 : 3;

        if (note.hasTitle()) {
            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView titleView = new TextView(context);
            titleView.setText(note.title);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            titleView.setTextColor(palette.primaryText);
            titleView.setSingleLine(true);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            topRow.addView(titleView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (note.pinned) {
                topRow.addView(buildTinyPinGlyph(context, palette));
            }
            topRow.addView(buildCardEditButton(context, palette, () -> listener.onEdit(note)));
            card.addView(topRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (!note.body.isEmpty()) {
                TextView bodyView = new TextView(context);
                bodyView.setText(note.body);
                bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                bodyView.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                bodyView.setTextColor(palette.secondaryText);
                bodyView.setLineSpacing(dp(context, 2), 1f);
                bodyView.setMaxLines(maxBodyLines);
                bodyView.setEllipsize(TextUtils.TruncateAt.END);
                bodyView.setPadding(0, dp(context, 2), dp(context, 6), 0);
                card.addView(bodyView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        } else {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            TextView bodyView = new TextView(context);
            bodyView.setText(note.body);
            bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            bodyView.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            bodyView.setTextColor(palette.primaryText);
            bodyView.setLineSpacing(dp(context, 2), 1f);
            bodyView.setMaxLines(maxBodyLines);
            bodyView.setEllipsize(TextUtils.TruncateAt.END);
            bodyView.setPadding(0, dp(context, 2), dp(context, 4), 0);
            row.addView(bodyView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout trailing = new LinearLayout(context);
            trailing.setOrientation(LinearLayout.HORIZONTAL);
            trailing.setGravity(Gravity.CENTER_VERTICAL);
            if (note.pinned) {
                trailing.addView(buildTinyPinGlyph(context, palette));
            }
            trailing.addView(buildCardEditButton(context, palette, () -> listener.onEdit(note)));
            row.addView(trailing, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            card.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        return card;
    }

    private static TextView buildSectionLabel(Context context, NotesPalette palette,
            String text, boolean extraTopSpace) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(palette.secondaryText);
        label.setPadding(dp(context, 4), dp(context, extraTopSpace ? 12 : 2),
                dp(context, 4), dp(context, 6));
        return label;
    }

    private static ImageView buildTinyPinGlyph(Context context, NotesPalette palette) {
        ImageView pin = new ImageView(context);
        pin.setImageDrawable(NotesIcons.create(context, NotesIcons.PIN_FILLED,
                NotesPalette.withAlpha(palette.accentTint, 0xD8), 13));
        pin.setScaleType(ImageView.ScaleType.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(context, 18), dp(context, 18));
        lp.setMarginEnd(dp(context, 2));
        pin.setLayoutParams(lp);
        return pin;
    }

    private static ImageView buildCardEditButton(Context context, NotesPalette palette,
            Runnable onClick) {
        ImageView edit = new ImageView(context);
        edit.setImageDrawable(NotesIcons.create(context, NotesIcons.EDIT, palette.mutedIcon, 14));
        edit.setScaleType(ImageView.ScaleType.CENTER);
        edit.setContentDescription("Edit note");
        edit.setBackground(rippleRounded(0x00000000, palette.ripple, dp(context, 15)));
        edit.setClickable(true);
        edit.setFocusable(true);
        edit.setOnClickListener(v -> onClick.run());
        edit.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 28), dp(context, 28)));
        return edit;
    }

    private static ImageView buildIconButton(Context context, NotesPalette palette,
            int iconId, int tint, int glyphDp, String description, Runnable onClick) {
        ImageView button = new ImageView(context);
        button.setImageDrawable(NotesIcons.create(context, iconId, tint, glyphDp));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setBackground(rippleRounded(0x00000000, palette.ripple, dp(context, 18)));
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(v -> onClick.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)));
        return button;
    }

    private static LinearLayout buildTonalNewButton(Context context, NotesPalette palette,
            String labelText, Runnable onClick) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(context, 10), 0, dp(context, 13), 0);
        pill.setBackground(rippleRounded(palette.accentSurface, palette.ripple, dp(context, 16)));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setOnClickListener(v -> onClick.run());

        ImageView plus = new ImageView(context);
        plus.setImageDrawable(NotesIcons.create(context, NotesIcons.ADD, palette.accentText, 16));
        plus.setScaleType(ImageView.ScaleType.CENTER);
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(
                dp(context, 16), dp(context, 16));
        plusLp.setMarginEnd(dp(context, 4));
        pill.addView(plus, plusLp);

        TextView label = new TextView(context);
        label.setText(labelText);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(palette.accentText);
        label.setSingleLine(true);
        pill.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pill.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 32)));
        return pill;
    }

    private static void styleScrollbar(Context context, ScrollView scroll, NotesPalette palette) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                GradientDrawable thumb = new GradientDrawable();
                thumb.setColor(NotesPalette.withAlpha(palette.secondaryText, 0x66));
                thumb.setCornerRadius(dp(context, 3));
                thumb.setSize(dp(context, 3), dp(context, 28));
                scroll.setVerticalScrollbarThumbDrawable(thumb);
            } catch (Throwable ignored) {
                // Keep platform default scrollbar.
            }
        }
    }

    private static KeyboardBounds resolveKeyboardBounds(FrameLayout host) {
        Context context = host.getContext();
        int[] hostLocation = new int[2];
        host.getLocationOnScreen(hostLocation);
        int hostHeight = host.getHeight();
        int hostBottom = hostLocation[1] + hostHeight;
        int keyboardTop = findKeyboardPanelTop(host, host, hostLocation[1], Integer.MAX_VALUE, 0);
        if (keyboardTop == Integer.MAX_VALUE) {
            int fallbackHeight = Math.max(dp(context, MIN_PANEL_HEIGHT_DP), hostHeight);
            return new KeyboardBounds(0, fallbackHeight);
        }
        int topMargin = Math.max(0, keyboardTop - hostLocation[1]);
        int height = Math.max(dp(context, MIN_PANEL_HEIGHT_DP), hostBottom - keyboardTop);
        if (hostHeight > 0) {
            height = Math.min(height, Math.max(dp(context, MIN_PANEL_HEIGHT_DP),
                    hostHeight - topMargin));
        }
        return new KeyboardBounds(topMargin, height);
    }

    private static int findKeyboardPanelTop(FrameLayout host, View current,
            int hostScreenTop, int bestScreenTop, int depth) {
        if (current == null || depth > 16 || current.getVisibility() != View.VISIBLE
                || !current.isAttachedToWindow()) {
            return bestScreenTop;
        }
        if (current != host
                && !PANEL_TAG.equals(current.getTag())
                && current.getWidth() >= Math.round(host.getWidth() * 0.85f)
                && current.getHeight() >= dp(host.getContext(), 160)) {
            int[] location = new int[2];
            current.getLocationOnScreen(location);
            int hostBottom = hostScreenTop + host.getHeight();
            int minimumTop = hostScreenTop + host.getHeight() / 3;
            if (location[1] >= minimumTop
                    && location[1] + current.getHeight()
                    >= hostBottom - dp(host.getContext(), 48)) {
                bestScreenTop = Math.min(bestScreenTop, location[1]);
            }
        }
        if (current instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                bestScreenTop = findKeyboardPanelTop(
                        host, group.getChildAt(index), hostScreenTop,
                        bestScreenTop, depth + 1);
            }
        }
        return bestScreenTop;
    }

    private static FrameLayout findPanel(FrameLayout host) {
        if (host == null) {
            return null;
        }
        for (int index = host.getChildCount() - 1; index >= 0; index--) {
            View child = host.getChildAt(index);
            if (child instanceof FrameLayout frame && PANEL_TAG.equals(frame.getTag())) {
                return frame;
            }
        }
        return null;
    }

    private static int extractScrollY(View root) {
        ScrollView scroll = findScrollView(root);
        return scroll == null ? 0 : scroll.getScrollY();
    }

    private static void restoreScrollY(View root, int scrollY) {
        ScrollView scroll = findScrollView(root);
        if (scroll != null) {
            scroll.post(() -> scroll.scrollTo(0, scrollY));
        }
    }

    private static ScrollView findScrollView(View view) {
        if (view instanceof ScrollView scroll) {
            return scroll;
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                ScrollView found = findScrollView(group.getChildAt(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Drawable rippleRounded(int fillColor, int rippleColor, int radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private static Drawable rippleRoundedStroke(int fillColor, int strokeColor, int rippleColor,
            int radiusPx, int strokeWidthPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        content.setStroke(strokeWidthPx, strokeColor);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private static int dp(Context context, int value) {
        float density = context != null
                ? context.getResources().getDisplayMetrics().density : 1f;
        return Math.max(1, Math.round(value * density));
    }
}
