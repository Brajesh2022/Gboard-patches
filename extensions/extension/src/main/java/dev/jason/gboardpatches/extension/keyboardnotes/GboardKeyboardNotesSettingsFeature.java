package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/** Native Material 3 settings screen for Keyboard Notes under Keyboard Tools. */
public final class GboardKeyboardNotesSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private final Context context;

    public GboardKeyboardNotesSettingsFeature(Context context) {
        this.context = context;
    }

    @Override
    public String getEntryTitle() {
        return text(R.string.gboard_keyboard_notes_title);
    }

    @Override
    public String getEntrySummary() {
        return text(R.string.gboard_keyboard_notes_summary);
    }

    @Override
    public boolean isAvailable(Context hostContext) {
        return GboardPatchesFeatureAvailability.hasFeature(
                hostContext,
                GboardPatchesFeatureAvailability.FEATURE_KEYBOARD_NOTES);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            return buildSettingsScreen(host);
        } catch (Throwable ignored) {
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(),
                    text(R.string.gboard_patches_header_badge),
                    getEntryTitle(),
                    "",
                    Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                            getEntryTitle(),
                            text(R.string.gboard_keyboard_notes_error),
                            GboardPatchesSettingsContract.StatusTone.WARNING)),
                    Collections.<GboardPatchesSettingsContract.Section>emptyList());
        }
    }

    private GboardPatchesSettingsContract.Screen buildSettingsScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context owner = host.getContext();
        GboardKeyboardNotesSettings.Snapshot snap = GboardKeyboardNotesSettings.snapshot(owner);
        boolean enabled = snap.enabled;

        List<GboardPatchesSettingsContract.Section> sections =
                new ArrayList<GboardPatchesSettingsContract.Section>();

        // 1. Master toggle
        List<GboardPatchesSettingsContract.Row> masterRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        masterRows.add(new GboardPatchesSettingsContract.ToggleRow(
                getEntryTitle(),
                text(R.string.gboard_keyboard_notes_master_summary),
                true,
                enabled,
                value -> GboardKeyboardNotesSettings.setEnabled(owner, value))
                .setRestartRequired(GboardKeyboardNotesSettings.KEY_ENABLED)
                .setMasterToggle(true));
        sections.add(new GboardPatchesSettingsContract.Section(null, masterRows));

        // 2. Panel behavior
        List<GboardPatchesSettingsContract.Row> panelRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        panelRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_keyboard_notes_layout_title),
                text(R.string.gboard_keyboard_notes_layout_summary),
                snap.isGridLayout()
                        ? text(R.string.gboard_keyboard_notes_layout_grid)
                        : text(R.string.gboard_keyboard_notes_layout_list),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_keyboard_notes_layout_title),
                        new String[]{
                                text(R.string.gboard_keyboard_notes_layout_list),
                                text(R.string.gboard_keyboard_notes_layout_grid)
                        },
                        new String[]{
                                GboardKeyboardNotesSettings.LAYOUT_LIST,
                                GboardKeyboardNotesSettings.LAYOUT_GRID
                        },
                        snap.layoutMode,
                        null,
                        null,
                        selected -> {
                            GboardKeyboardNotesSettings.setLayoutMode(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        panelRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_keyboard_notes_close_after_insert_title),
                text(R.string.gboard_keyboard_notes_close_after_insert_summary),
                enabled,
                snap.closeAfterInsert,
                value -> GboardKeyboardNotesSettings.setCloseAfterInsert(owner, value)));

        panelRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_keyboard_notes_capture_button_title),
                text(R.string.gboard_keyboard_notes_capture_button_summary),
                enabled,
                snap.showCaptureButton,
                value -> GboardKeyboardNotesSettings.setShowCaptureButton(owner, value)));

        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_keyboard_notes_section_panel), panelRows));

        // 3. Saved notes management
        List<GboardPatchesSettingsContract.Row> notesRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        notesRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_keyboard_notes_add_title),
                text(R.string.gboard_keyboard_notes_add_summary),
                enabled,
                () -> launchEditor(owner, null)));

        if (!snap.notes.isEmpty()) {
            final List<KeyboardNote> currentNotes = snap.notes;
            final String pinnedLabel = text(R.string.gboard_keyboard_notes_pinned_tag);
            notesRows.add(new GboardPatchesSettingsContract.CustomViewRow(featureHost ->
                    new NotesDraggableListView(
                            featureHost.getContext(),
                            currentNotes,
                            enabled,
                            pinnedLabel,
                            new NotesDraggableListView.Listener() {
                                @Override
                                public void onNoteClicked(KeyboardNote note) {
                                    launchEditor(owner, note.id);
                                }

                                @Override
                                public void onNotesReordered(List<KeyboardNote> reordered) {
                                    GboardKeyboardNotesSettings.reorderNotes(owner, reordered);
                                }
                            })));
        }

        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_keyboard_notes_section_notes), notesRows));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                text(R.string.gboard_patches_header_badge),
                getEntryTitle(),
                text(R.string.gboard_keyboard_notes_page_summary),
                Collections.<GboardPatchesSettingsContract.StatusBlock>emptyList(),
                sections);
    }

    private static void launchEditor(Context owner, String noteId) {
        if (owner == null) {
            return;
        }
        try {
            Intent intent = GboardNotesEditorActivity.createLaunchIntent(owner, noteId, false);
            owner.startActivity(intent);
        } catch (Throwable ignored) {
            // Fail closed if Activity launch is unavailable.
        }
    }

    private String text(int resId) {
        return GboardSettingsText.get(context, resId);
    }
}
