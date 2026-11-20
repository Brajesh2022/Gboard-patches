package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimalist Google Material 3 Notes panel mounted flush over Gboard's keyboard area.
 * Tap a note to open & edit; long-press to enter ordered multi-select (1, 2, 3...) for
 * sequential multi-insert, batch pin/unpin, sequential copy, and batch delete with Undo.
 */
final class GboardNotesPanelView {
    static final String PANEL_TAG = "gboard-patches-keyboard-notes-panel";
    private static final String TOAST_TAG = "gboard-patches-keyboard-notes-toast";
    private static final int MIN_PANEL_HEIGHT_DP = 200;
    private static final int FALLBACK_PANEL_HEIGHT_DP = 300;
    private static final long ANIMATION_MS = 140L;

    interface PanelListener {
        void onDismiss();

        void onCreateNew();

        void onCaptureField();

        void onEdit(KeyboardNote note);

        void onInsertNotes(List<KeyboardNote> orderedNotes);

        void onSetPinnedNotes(List<KeyboardNote> orderedNotes, boolean pinned);

        void onCopyNotes(List<KeyboardNote> orderedNotes);

        void onDeleteNotes(List<KeyboardNote> orderedNotes);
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
            List<String> selectedNoteIds, PanelListener listener, boolean animate) {
        if (host == null || settings == null || listener == null) {
            return;
        }
        Context context = host.getContext();
        NotesPalette palette = NotesPalette.from(context);

        FrameLayout existingPanel = findPanel(host);
        int savedScrollY = extractScrollY(existingPanel);
        // Lock bounds to the existing panel during in-place updates (e.g. multi-select)
        // so the panel can never drift or expand above Gboard's touchable region.
        KeyboardBounds bounds = existingBoundsOrResolve(host, existingPanel);

        List<KeyboardNote> selectedNotes = new ArrayList<KeyboardNote>();
        Map<String, Integer> selectionOrderById = new LinkedHashMap<String, Integer>();
        if (selectedNoteIds != null) {
            for (String id : selectedNoteIds) {
                if (id == null || selectionOrderById.containsKey(id)) {
                    continue;
                }
                KeyboardNote found = settings.findNote(id);
                if (found != null) {
                    selectedNotes.add(found);
                    selectionOrderById.put(found.id, selectedNotes.size());
                }
            }
        }
        final List<String> activeSelectedIds = new ArrayList<String>(selectionOrderById.keySet());

        FrameLayout panelRoot = new FrameLayout(context);
        panelRoot.setTag(PANEL_TAG);
        panelRoot.setBackgroundColor(palette.panelSurface);
        // Consume touches so taps on empty space never bleed through to keyboard keys underneath.
        panelRoot.setClickable(true);
        panelRoot.setFocusable(true);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);

        FrameLayout headerSlot = new FrameLayout(context);
        column.addView(headerSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 46)));

        PanelController controller = new PanelController(
                context, palette, settings, listener, headerSlot, activeSelectedIds);
        controller.renderHeader(selectedNotes);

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
            NotesScrollContainer scrollContainer = buildNotesScroll(
                    context, palette, settings, selectionOrderById, listener, controller);
            column.addView(scrollContainer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        panelRoot.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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

    private static final class CardBinding {
        final KeyboardNote note;
        final LinearLayout card;
        final FrameLayout trailingSlot;
        final TextView sequenceBadge;
        final ImageView pinGlyph;
        int renderedOrder;

        CardBinding(
                KeyboardNote note,
                LinearLayout card,
                FrameLayout trailingSlot,
                TextView sequenceBadge,
                ImageView pinGlyph,
                int renderedOrder) {
            this.note = note;
            this.card = card;
            this.trailingSlot = trailingSlot;
            this.sequenceBadge = sequenceBadge;
            this.pinGlyph = pinGlyph;
            this.renderedOrder = renderedOrder;
        }
    }

    private static final class PanelController {
        final Context context;
        final NotesPalette palette;
        final GboardKeyboardNotesSettings.Snapshot settings;
        final PanelListener listener;
        final FrameLayout headerSlot;
        final Map<String, CardBinding> cardBindings = new LinkedHashMap<String, CardBinding>();
        List<String> selectedIds;
        boolean confirmingDelete;

        PanelController(
                Context context,
                NotesPalette palette,
                GboardKeyboardNotesSettings.Snapshot settings,
                PanelListener listener,
                FrameLayout headerSlot,
                List<String> initialSelectedIds) {
            this.context = context;
            this.palette = palette;
            this.settings = settings;
            this.listener = listener;
            this.headerSlot = headerSlot;
            this.selectedIds = new ArrayList<String>(initialSelectedIds);
        }

        boolean hasSelection() {
            return !selectedIds.isEmpty();
        }

        void registerCard(CardBinding binding) {
            if (binding != null && binding.note != null) {
                cardBindings.put(binding.note.id, binding);
            }
        }

        void toggle(String noteId) {
            confirmingDelete = false;
            selectedIds = toggleSelection(selectedIds, noteId);
            syncSelectionInPlace();
        }

        void clearSelection() {
            confirmingDelete = false;
            if (selectedIds.isEmpty()) {
                return;
            }
            selectedIds = new ArrayList<String>();
            syncSelectionInPlace();
        }

        void renderHeader(List<KeyboardNote> selectedNotes) {
            headerSlot.removeAllViews();
            headerSlot.addView(
                    buildHeader(
                            context,
                            palette,
                            settings,
                            selectedNotes,
                            confirmingDelete,
                            listener,
                            this::clearSelection,
                            () -> {
                                confirmingDelete = true;
                                renderHeader(selectedNotes);
                            },
                            () -> {
                                confirmingDelete = false;
                                renderHeader(selectedNotes);
                            }),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        private void syncSelectionInPlace() {
            List<KeyboardNote> selectedNotes = new ArrayList<KeyboardNote>(selectedIds.size());
            Map<String, Integer> orderById = new LinkedHashMap<String, Integer>();
            for (String id : selectedIds) {
                if (id == null || orderById.containsKey(id)) {
                    continue;
                }
                KeyboardNote found = settings.findNote(id);
                if (found != null) {
                    selectedNotes.add(found);
                    orderById.put(found.id, selectedNotes.size());
                }
            }
            for (CardBinding binding : cardBindings.values()) {
                Integer orderObj = orderById.get(binding.note.id);
                int nextOrder = orderObj == null ? 0 : orderObj;
                if (nextOrder == binding.renderedOrder) {
                    continue;
                }
                boolean wasSelected = binding.renderedOrder > 0;
                boolean isSelected = nextOrder > 0;
                if (wasSelected != isSelected) {
                    binding.card.setBackground(isSelected
                            ? rippleRoundedStroke(palette.cardSurface, palette.accentTint,
                                    palette.ripple, dp(context, 14), dp(context, 2))
                            : rippleRounded(palette.cardSurface, palette.ripple, dp(context, 14)));
                }
                if (isSelected) {
                    binding.sequenceBadge.setText(String.valueOf(nextOrder));
                    binding.sequenceBadge.setVisibility(View.VISIBLE);
                    if (binding.pinGlyph != null) {
                        binding.pinGlyph.setVisibility(View.GONE);
                    }
                    binding.trailingSlot.setVisibility(View.VISIBLE);
                } else {
                    binding.sequenceBadge.setVisibility(View.GONE);
                    if (binding.pinGlyph != null) {
                        binding.pinGlyph.setVisibility(View.VISIBLE);
                        binding.trailingSlot.setVisibility(View.VISIBLE);
                    } else {
                        binding.trailingSlot.setVisibility(View.GONE);
                    }
                }
                binding.renderedOrder = nextOrder;
            }
            renderHeader(selectedNotes);
        }
    }

    static List<String> toggleSelection(List<String> currentIds, String noteId) {
        List<String> next = new ArrayList<String>();
        if (currentIds != null) {
            next.addAll(currentIds);
        }
        if (noteId == null || noteId.isEmpty()) {
            return next;
        }
        if (!next.remove(noteId)) {
            next.add(noteId);
        }
        return next;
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
            List<KeyboardNote> selectedNotes,
            boolean confirmingDelete,
            PanelListener listener,
            Runnable clearSelection,
            Runnable onRequestDeleteConfirm,
            Runnable onCancelDeleteConfirm) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 6), 0, dp(context, 10), 0);

        if (!selectedNotes.isEmpty()) {
            final List<KeyboardNote> orderedSelection = new ArrayList<KeyboardNote>(selectedNotes);
            if (confirmingDelete) {
                header.addView(buildIconButton(
                        context, palette, NotesIcons.CLOSE, palette.primaryText, 20,
                        "Cancel delete", onCancelDeleteConfirm));

                TextView confirmLabel = new TextView(context);
                int count = orderedSelection.size();
                confirmLabel.setText(count == 1
                        ? "Delete this note?"
                        : "Delete " + count + " notes?");
                confirmLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                confirmLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                confirmLabel.setTextColor(palette.primaryText);
                confirmLabel.setSingleLine(true);
                confirmLabel.setEllipsize(TextUtils.TruncateAt.END);
                confirmLabel.setPadding(dp(context, 4), 0, dp(context, 8), 0);
                header.addView(confirmLabel, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView cancelBtn = new TextView(context);
                cancelBtn.setText("Cancel");
                cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                cancelBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                cancelBtn.setTextColor(palette.secondaryText);
                cancelBtn.setGravity(Gravity.CENTER);
                cancelBtn.setPadding(dp(context, 12), 0, dp(context, 12), 0);
                cancelBtn.setBackground(rippleRounded(0x00000000, palette.ripple, dp(context, 15)));
                cancelBtn.setClickable(true);
                cancelBtn.setFocusable(true);
                cancelBtn.setOnClickListener(v -> onCancelDeleteConfirm.run());
                header.addView(cancelBtn, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 32)));

                TextView deleteBtn = new TextView(context);
                deleteBtn.setText("Delete");
                deleteBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                deleteBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                deleteBtn.setTextColor(palette.dangerText);
                deleteBtn.setGravity(Gravity.CENTER);
                deleteBtn.setPadding(dp(context, 14), 0, dp(context, 14), 0);
                deleteBtn.setBackground(rippleRounded(
                        NotesPalette.withAlpha(palette.dangerText, 0x22),
                        palette.ripple,
                        dp(context, 16)));
                deleteBtn.setClickable(true);
                deleteBtn.setFocusable(true);
                deleteBtn.setOnClickListener(v -> listener.onDeleteNotes(orderedSelection));
                LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 32));
                delLp.setMarginStart(dp(context, 4));
                header.addView(deleteBtn, delLp);
                return header;
            }
            boolean allPinned = true;
            for (KeyboardNote note : orderedSelection) {
                if (!note.pinned) {
                    allPinned = false;
                    break;
                }
            }
            final boolean targetPinnedState = !allPinned;

            header.addView(buildIconButton(
                    context, palette, NotesIcons.CLOSE, palette.primaryText, 20, "Clear selection",
                    clearSelection));

            TextView countLabel = new TextView(context);
            countLabel.setText(String.valueOf(orderedSelection.size()));
            countLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            countLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            countLabel.setTextColor(palette.primaryText);
            countLabel.setSingleLine(true);
            countLabel.setPadding(dp(context, 6), 0, dp(context, 8), 0);
            header.addView(countLabel, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView insertPill = buildTonalTextPill(context, palette, "Insert", () -> {
                clearSelection.run();
                listener.onInsertNotes(orderedSelection);
            });
            LinearLayout.LayoutParams insertLp =
                    (LinearLayout.LayoutParams) insertPill.getLayoutParams();
            insertLp.setMarginEnd(dp(context, 6));
            header.addView(insertPill, insertLp);

            header.addView(buildIconButton(
                    context, palette,
                    allPinned ? NotesIcons.PIN_FILLED : NotesIcons.PIN_OUTLINE,
                    allPinned ? palette.accentTint : palette.primaryText,
                    19,
                    allPinned ? "Unpin selected" : "Pin selected",
                    () -> listener.onSetPinnedNotes(orderedSelection, targetPinnedState)));
            header.addView(buildIconButton(
                    context, palette, NotesIcons.COPY, palette.primaryText, 19, "Copy selected",
                    () -> {
                        clearSelection.run();
                        listener.onCopyNotes(orderedSelection);
                    }));
            header.addView(buildIconButton(
                    context, palette, NotesIcons.DELETE, palette.dangerText, 19, "Delete selected",
                    onRequestDeleteConfirm));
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

    private static NotesScrollContainer buildNotesScroll(
            Context context,
            NotesPalette palette,
            GboardKeyboardNotesSettings.Snapshot settings,
            Map<String, Integer> selectionOrderById,
            PanelListener listener,
            PanelController controller) {
        final NotesScrollContainer container = new NotesScrollContainer(context, palette);

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 12), dp(context, 10), dp(context, 14), dp(context, 48));

        List<KeyboardNote> pinned = settings.pinnedNotes();
        List<KeyboardNote> others = settings.unpinnedNotes();
        boolean grid = settings.isGridLayout();

        if (!pinned.isEmpty()) {
            content.addView(buildSectionLabel(context, palette, "Pinned", false));
            appendNotesGroup(content, context, palette, pinned, grid, selectionOrderById,
                    listener, controller);
        }
        if (!others.isEmpty()) {
            if (!pinned.isEmpty()) {
                content.addView(buildSectionLabel(context, palette, "Others", true));
            }
            appendNotesGroup(content, context, palette, others, grid, selectionOrderById,
                    listener, controller);
        }

        container.setContentView(content);
        return container;
    }

    private static void appendNotesGroup(
            LinearLayout container,
            Context context,
            NotesPalette palette,
            List<KeyboardNote> notes,
            boolean grid,
            Map<String, Integer> selectionOrderById,
            PanelListener listener,
            PanelController controller) {
        int gap = dp(context, 8);
        if (!grid) {
            for (int index = 0; index < notes.size(); index++) {
                View card = buildNoteCard(
                        context, palette, notes.get(index), false, selectionOrderById,
                        listener, controller);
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
                    context, palette, notes.get(index), true, selectionOrderById,
                    listener, controller);
            row.addView(left, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            View spacer = new View(context);
            row.addView(spacer, new LinearLayout.LayoutParams(gap, 1));

            if (index + 1 < notes.size()) {
                View right = buildNoteCard(
                        context, palette, notes.get(index + 1), true, selectionOrderById,
                        listener, controller);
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
            Map<String, Integer> selectionOrderById,
            PanelListener listener,
            PanelController controller) {
        Integer sequenceNumber = selectionOrderById.get(note.id);
        int initialOrder = sequenceNumber == null ? 0 : sequenceNumber;
        boolean selected = initialOrder > 0;

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 13), dp(context, 10), dp(context, 12), dp(context, 10));
        card.setBackground(selected
                ? rippleRoundedStroke(palette.cardSurface, palette.accentTint,
                        palette.ripple, dp(context, 14), dp(context, 2))
                : rippleRounded(palette.cardSurface, palette.ripple, dp(context, 14)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            if (controller.hasSelection()) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                controller.toggle(note.id);
                return;
            }
            listener.onEdit(note);
        });
        card.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            controller.toggle(note.id);
            return true;
        });

        FrameLayout trailingSlot = new FrameLayout(context);
        LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slotLp.setMarginStart(dp(context, 8));
        trailingSlot.setLayoutParams(slotLp);

        TextView sequenceBadge = buildSequenceBadge(context, palette, initialOrder);
        sequenceBadge.setVisibility(selected ? View.VISIBLE : View.GONE);
        trailingSlot.addView(sequenceBadge, new FrameLayout.LayoutParams(
                dp(context, 20), dp(context, 20), Gravity.CENTER));

        ImageView pinGlyph = null;
        if (note.pinned) {
            pinGlyph = buildTinyPinGlyph(context, palette);
            pinGlyph.setVisibility(selected ? View.GONE : View.VISIBLE);
            trailingSlot.addView(pinGlyph, new FrameLayout.LayoutParams(
                    dp(context, 18), dp(context, 18), Gravity.CENTER));
        }
        trailingSlot.setVisibility((selected || note.pinned) ? View.VISIBLE : View.GONE);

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
            topRow.addView(trailingSlot);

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
                bodyView.setPadding(0, dp(context, 3), 0, 0);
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
            row.addView(bodyView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(trailingSlot);

            card.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        controller.registerCard(new CardBinding(
                note, card, trailingSlot, sequenceBadge, pinGlyph, initialOrder));
        return card;
    }

    private static TextView buildSequenceBadge(Context context, NotesPalette palette, int number) {
        TextView badge = new TextView(context);
        badge.setText(number > 0 ? String.valueOf(number) : "");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setTextColor(palette.accentText);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(palette.accentSurface);
        badge.setBackground(circle);
        return badge;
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
        return pin;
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

    private static TextView buildTonalTextPill(Context context, NotesPalette palette,
            String labelText, Runnable onClick) {
        TextView pill = new TextView(context);
        pill.setText(labelText);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setTextColor(palette.accentText);
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        pill.setBackground(rippleRounded(palette.accentSurface, palette.ripple, dp(context, 16)));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setOnClickListener(v -> onClick.run());
        pill.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 32)));
        return pill;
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

    private static KeyboardBounds existingBoundsOrResolve(FrameLayout host,
            FrameLayout existingPanel) {
        if (existingPanel != null
                && existingPanel.getLayoutParams() instanceof FrameLayout.LayoutParams lp
                && lp.height > 0) {
            int hostHeight = host.getHeight();
            if (hostHeight <= 0
                    || (lp.topMargin >= 0
                    && lp.topMargin + lp.height <= hostHeight + dp(host.getContext(), 4))) {
                return new KeyboardBounds(lp.topMargin, lp.height);
            }
        }
        return resolveKeyboardBounds(host);
    }

    private static KeyboardBounds resolveKeyboardBounds(FrameLayout host) {
        Context context = host.getContext();
        int[] hostLocation = new int[2];
        host.getLocationOnScreen(hostLocation);
        int hostHeight = host.getHeight();
        int hostBottom = hostLocation[1] + hostHeight;
        int keyboardTop = findKeyboardPanelTop(host, host, hostLocation[1], Integer.MAX_VALUE, 0);
        if (keyboardTop == Integer.MAX_VALUE) {
            int fallbackHeight = hostHeight > 0
                    ? Math.min(hostHeight, dp(context, FALLBACK_PANEL_HEIGHT_DP))
                    : dp(context, FALLBACK_PANEL_HEIGHT_DP);
            int safeTop = Math.max(0, hostHeight - fallbackHeight);
            return new KeyboardBounds(safeTop, fallbackHeight);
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
                || !current.isAttachedToWindow() || PANEL_TAG.equals(current.getTag())) {
            return bestScreenTop;
        }
        if (current != host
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
