package dev.jason.gboardpatches.extension.commactrl;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/** Native Material 3 settings screen for Comma Ctrl Key under Keyboard Tools. */
public final class GboardCommaCtrlSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TAG = "GboardPatches";

    private final Context context;

    public GboardCommaCtrlSettingsFeature(Context context) {
        this.context = context;
    }

    @Override
    public String getEntryTitle() {
        return text(R.string.gboard_comma_ctrl_title);
    }

    @Override
    public String getEntrySummary() {
        return text(R.string.gboard_comma_ctrl_summary);
    }

    @Override
    public boolean isAvailable(Context hostContext) {
        return GboardPatchesFeatureAvailability.hasFeature(
                hostContext, GboardPatchesFeatureAvailability.FEATURE_COMMA_CTRL_KEY);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            return buildSettingsScreen(host);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render comma ctrl settings", throwable);
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(),
                    text(R.string.gboard_patches_header_badge),
                    getEntryTitle(),
                    "",
                    Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                            text(R.string.gboard_comma_ctrl_error_title),
                            text(R.string.gboard_comma_ctrl_error_summary),
                            GboardPatchesSettingsContract.StatusTone.WARNING)),
                    Collections.emptyList());
        }
    }

    private GboardPatchesSettingsContract.Screen buildSettingsScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context owner = host == null ? null : host.getContext();
        if (owner == null) {
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(),
                    text(R.string.gboard_patches_header_badge),
                    getEntryTitle(),
                    "",
                    Collections.emptyList(),
                    Collections.emptyList());
        }

        GboardCommaCtrlSettings.Snapshot snap = GboardCommaCtrlSettings.snapshot(owner);
        boolean enabled = snap.enabled;

        List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();

        List<GboardPatchesSettingsContract.Row> masterRows = new ArrayList<>();
        masterRows.add(new GboardPatchesSettingsContract.ToggleRow(
                text(R.string.gboard_comma_ctrl_master_title),
                text(R.string.gboard_comma_ctrl_master_summary),
                true,
                enabled,
                value -> {
                    GboardCommaCtrlSettings.setEnabled(owner, value);
                    GboardPatchesSettingsContract.refresh(host);
                }).setMasterToggle(true));
        sections.add(new GboardPatchesSettingsContract.Section(null, masterRows));

        List<GboardPatchesSettingsContract.Row> behaviorRows = new ArrayList<>();
        behaviorRows.add(new GboardPatchesSettingsContract.ToggleRow(
                text(R.string.gboard_comma_ctrl_hint_title),
                text(R.string.gboard_comma_ctrl_hint_summary),
                enabled,
                snap.showHint,
                value -> {
                    GboardCommaCtrlSettings.setShowHint(owner, value);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        behaviorRows.add(new GboardPatchesSettingsContract.ToggleRow(
                text(R.string.gboard_comma_ctrl_haptic_title),
                text(R.string.gboard_comma_ctrl_haptic_summary),
                enabled,
                snap.hapticFeedback,
                value -> {
                    GboardCommaCtrlSettings.setHapticFeedback(owner, value);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        behaviorRows.add(new GboardPatchesSettingsContract.InfoRow(
                text(R.string.gboard_comma_ctrl_usage_title),
                text(R.string.gboard_comma_ctrl_usage_summary),
                true));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_comma_ctrl_section_behavior), behaviorRows));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                text(R.string.gboard_patches_header_badge),
                getEntryTitle(),
                text(R.string.gboard_comma_ctrl_page_summary),
                Collections.emptyList(),
                sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    private String text(int resId) {
        return GboardSettingsText.get(context, resId);
    }
}
