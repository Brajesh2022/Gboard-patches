package dev.jason.gboardpatches.extension.longpressemoji;

import android.app.AlertDialog;
import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/** Native Material 3 settings screen for Long-Press Emoji Keys under Keyboard Tools. */
public final class GboardLongPressEmojiSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private final Context context;

    public GboardLongPressEmojiSettingsFeature(Context context) {
        this.context = context;
    }

    @Override
    public String getEntryTitle() {
        return text(R.string.gboard_long_press_emoji_title);
    }

    @Override
    public String getEntrySummary() {
        return text(R.string.gboard_long_press_emoji_summary);
    }

    @Override
    public boolean isAvailable(Context hostContext) {
        return GboardPatchesFeatureAvailability.hasFeature(
                hostContext,
                GboardPatchesFeatureAvailability.FEATURE_LONG_PRESS_EMOJI_KEYS);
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
                            text(R.string.gboard_long_press_emoji_error),
                            GboardPatchesSettingsContract.StatusTone.WARNING)),
                    Collections.<GboardPatchesSettingsContract.Section>emptyList());
        }
    }

    private GboardPatchesSettingsContract.Screen buildSettingsScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context owner = host.getContext();
        GboardLongPressEmojiSettings.Snapshot snap = GboardLongPressEmojiSettings.snapshot(owner);
        boolean enabled = snap.enabled;

        List<GboardPatchesSettingsContract.Section> sections =
                new ArrayList<GboardPatchesSettingsContract.Section>();

        // 1. Master toggle
        List<GboardPatchesSettingsContract.Row> masterRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        masterRows.add(new GboardPatchesSettingsContract.ToggleRow(
                getEntryTitle(),
                text(R.string.gboard_long_press_emoji_master_summary),
                true,
                enabled,
                value -> {
                    GboardLongPressEmojiSettings.setEnabled(owner, value);
                    GboardPatchesSettingsContract.refresh(host);
                })
                .setMasterToggle(true));
        sections.add(new GboardPatchesSettingsContract.Section(null, masterRows));

        // 2. Appearance
        List<GboardPatchesSettingsContract.Row> appearanceRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_long_press_emoji_color_title),
                text(R.string.gboard_long_press_emoji_color_summary),
                colorModeLabel(snap.colorMode),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_long_press_emoji_color_title),
                        new String[]{
                                text(R.string.gboard_long_press_emoji_color_accent),
                                text(R.string.gboard_long_press_emoji_color_key),
                                text(R.string.gboard_long_press_emoji_color_original)
                        },
                        new String[]{
                                GboardLongPressEmojiSettings.COLOR_MATERIAL_ACCENT,
                                GboardLongPressEmojiSettings.COLOR_MATERIAL_KEY,
                                GboardLongPressEmojiSettings.COLOR_ORIGINAL
                        },
                        snap.colorMode,
                        null,
                        null,
                        selected -> {
                            GboardLongPressEmojiSettings.setColorMode(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_long_press_emoji_size_title),
                text(R.string.gboard_long_press_emoji_size_summary),
                sizeLabel(snap.hintSize),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_long_press_emoji_size_title),
                        new String[]{
                                text(R.string.gboard_long_press_emoji_size_small),
                                text(R.string.gboard_long_press_emoji_size_medium),
                                text(R.string.gboard_long_press_emoji_size_large)
                        },
                        new String[]{
                                GboardLongPressEmojiSettings.SIZE_SMALL,
                                GboardLongPressEmojiSettings.SIZE_MEDIUM,
                                GboardLongPressEmojiSettings.SIZE_LARGE
                        },
                        snap.hintSize,
                        null,
                        null,
                        selected -> {
                            GboardLongPressEmojiSettings.setHintSize(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_long_press_emoji_section_appearance), appearanceRows));

        // 3. Interactive visual QWERTY key mapper
        List<GboardPatchesSettingsContract.Row> mapperRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        mapperRows.add(new GboardPatchesSettingsContract.CustomViewRow(featureHost ->
                new GboardLongPressEmojiMapperView(featureHost.getContext(), featureHost, snap)));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_long_press_emoji_section_keys), mapperRows));

        // 4. Bulk actions
        List<GboardPatchesSettingsContract.Row> actionRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        actionRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_long_press_emoji_reset_title),
                text(R.string.gboard_long_press_emoji_reset_summary),
                enabled,
                () -> confirmAndRun(
                        owner,
                        text(R.string.gboard_long_press_emoji_reset_title),
                        text(R.string.gboard_long_press_emoji_reset_confirm),
                        () -> {
                            GboardLongPressEmojiSettings.resetDefaultMappings(owner);
                            GboardPatchesSettingsContract.refresh(host);
                        })));
        actionRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_long_press_emoji_clear_all_title),
                text(R.string.gboard_long_press_emoji_clear_all_summary),
                enabled,
                () -> confirmAndRun(
                        owner,
                        text(R.string.gboard_long_press_emoji_clear_all_title),
                        text(R.string.gboard_long_press_emoji_clear_all_confirm),
                        () -> {
                            GboardLongPressEmojiSettings.clearAllMappings(owner);
                            GboardPatchesSettingsContract.refresh(host);
                        })));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_long_press_emoji_section_actions), actionRows));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                text(R.string.gboard_patches_header_badge),
                getEntryTitle(),
                text(R.string.gboard_long_press_emoji_page_summary),
                Collections.<GboardPatchesSettingsContract.StatusBlock>emptyList(),
                sections);
    }

    private String colorModeLabel(String mode) {
        if (GboardLongPressEmojiSettings.COLOR_MATERIAL_KEY.equals(mode)) {
            return text(R.string.gboard_long_press_emoji_color_key);
        }
        if (GboardLongPressEmojiSettings.COLOR_ORIGINAL.equals(mode)) {
            return text(R.string.gboard_long_press_emoji_color_original);
        }
        return text(R.string.gboard_long_press_emoji_color_accent);
    }

    private String sizeLabel(String size) {
        if (GboardLongPressEmojiSettings.SIZE_SMALL.equals(size)) {
            return text(R.string.gboard_long_press_emoji_size_small);
        }
        if (GboardLongPressEmojiSettings.SIZE_LARGE.equals(size)) {
            return text(R.string.gboard_long_press_emoji_size_large);
        }
        return text(R.string.gboard_long_press_emoji_size_medium);
    }

    private static void confirmAndRun(Context owner, String title, String message, Runnable action) {
        if (owner == null) {
            return;
        }
        try {
            new AlertDialog.Builder(owner)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, (d, w) -> action.run())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } catch (Throwable ignored) {
            action.run();
        }
    }

    private String text(int resId) {
        return GboardSettingsText.get(context, resId);
    }
}
