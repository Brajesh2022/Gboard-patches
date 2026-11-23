package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/** Native Material 3 settings screen for Keyboard Watermark under Keyboard Layout. */
public final class GboardKeyboardWatermarkSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TAG = "GboardPatches";

    private final Context context;

    public GboardKeyboardWatermarkSettingsFeature(Context context) {
        this.context = context;
    }

    @Override
    public String getEntryTitle() {
        return text(R.string.gboard_watermark_title);
    }

    @Override
    public String getEntrySummary() {
        return text(R.string.gboard_watermark_summary);
    }

    @Override
    public boolean isAvailable(Context hostContext) {
        return GboardPatchesFeatureAvailability.hasFeature(
                hostContext, GboardPatchesFeatureAvailability.FEATURE_KEYBOARD_WATERMARK);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            return buildSettingsScreen(host);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render keyboard watermark settings", throwable);
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(),
                    text(R.string.gboard_patches_header_badge),
                    getEntryTitle(),
                    "",
                    Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                            text(R.string.gboard_watermark_error_title),
                            text(R.string.gboard_watermark_error_summary),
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

        GboardKeyboardWatermarkSettings.Snapshot snap =
                GboardKeyboardWatermarkSettings.snapshot(owner);
        boolean enabled = snap.enabled;
        boolean hasCustomImage = snap.hasCustomImage();

        List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();

        // 1. Master toggle (disabled by default)
        List<GboardPatchesSettingsContract.Row> masterRows = new ArrayList<>();
        masterRows.add(new GboardPatchesSettingsContract.ToggleRow(
                text(R.string.gboard_watermark_master_title),
                text(R.string.gboard_watermark_master_summary),
                true,
                enabled,
                value -> {
                    GboardKeyboardWatermarkSettings.setEnabled(owner, value);
                    GboardPatchesSettingsContract.refresh(host);
                }).setMasterToggle(true));
        sections.add(new GboardPatchesSettingsContract.Section(null, masterRows));

        // 2. Live interactive preview + fade/size/position/rotation sliders
        List<GboardPatchesSettingsContract.Row> previewRows = new ArrayList<>();
        previewRows.add(new GboardPatchesSettingsContract.CustomViewRow(featureHost ->
                new GboardKeyboardWatermarkPreviewView(featureHost.getContext(), snap)));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_watermark_section_preview), previewRows));

        // 3. Watermark image & appearance
        List<GboardPatchesSettingsContract.Row> appearanceRows = new ArrayList<>();
        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_watermark_source_title),
                text(R.string.gboard_watermark_source_summary),
                imageSourceLabel(snap),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_watermark_source_title),
                        new String[] {
                                text(R.string.gboard_watermark_source_spidey),
                                text(R.string.gboard_watermark_source_custom)
                        },
                        new String[] {
                                GboardKeyboardWatermarkSettings.SOURCE_SPIDEY,
                                GboardKeyboardWatermarkSettings.SOURCE_CUSTOM
                        },
                        snap.imageSource,
                        null,
                        null,
                        selected -> {
                            if (GboardKeyboardWatermarkSettings.SOURCE_CUSTOM.equals(selected)
                                    && !hasCustomImage) {
                                importCustomImage(host, owner);
                            } else {
                                GboardKeyboardWatermarkSettings.setImageSource(owner, selected);
                                GboardPatchesSettingsContract.refresh(host);
                            }
                        })));

        appearanceRows.add(new GboardPatchesSettingsContract.ActionRow(
                text(hasCustomImage
                        ? R.string.gboard_watermark_import_replace_title
                        : R.string.gboard_watermark_import_title),
                text(R.string.gboard_watermark_import_summary),
                enabled,
                () -> importCustomImage(host, owner)));

        if (hasCustomImage) {
            appearanceRows.add(new GboardPatchesSettingsContract.ActionRow(
                    text(R.string.gboard_watermark_remove_custom_title),
                    text(R.string.gboard_watermark_remove_custom_summary),
                    enabled,
                    () -> {
                        GboardKeyboardWatermarkSettings.removeCustomImage(owner);
                        GboardPatchesSettingsContract.refresh(host);
                    }));
        }

        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_watermark_tint_title),
                text(R.string.gboard_watermark_tint_summary),
                tintModeLabel(snap),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_watermark_tint_title),
                        new String[] {
                                text(R.string.gboard_watermark_tint_auto),
                                text(R.string.gboard_watermark_tint_material_accent),
                                text(R.string.gboard_watermark_tint_original),
                                text(R.string.gboard_watermark_tint_spider_red),
                                text(R.string.gboard_watermark_tint_white),
                                text(R.string.gboard_watermark_tint_black),
                                text(R.string.gboard_watermark_tint_custom)
                        },
                        new String[] {
                                GboardKeyboardWatermarkSettings.TINT_AUTO,
                                GboardKeyboardWatermarkSettings.TINT_MATERIAL_ACCENT,
                                GboardKeyboardWatermarkSettings.TINT_ORIGINAL,
                                GboardKeyboardWatermarkSettings.TINT_SPIDER_RED,
                                GboardKeyboardWatermarkSettings.TINT_WHITE,
                                GboardKeyboardWatermarkSettings.TINT_BLACK,
                                GboardKeyboardWatermarkSettings.TINT_CUSTOM
                        },
                        snap.tintMode,
                        GboardKeyboardWatermarkSettings.TINT_CUSTOM,
                        () -> showCustomColorDialog(host, owner, snap.customTintHex),
                        selected -> {
                            GboardKeyboardWatermarkSettings.setTintMode(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_watermark_blend_title),
                text(R.string.gboard_watermark_blend_summary),
                blendModeLabel(snap.blendMode),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_watermark_blend_title),
                        new String[] {
                                text(R.string.gboard_watermark_blend_normal),
                                text(R.string.gboard_watermark_blend_screen),
                                text(R.string.gboard_watermark_blend_overlay),
                                text(R.string.gboard_watermark_blend_soft_light),
                                text(R.string.gboard_watermark_blend_multiply),
                                text(R.string.gboard_watermark_blend_plus)
                        },
                        new String[] {
                                GboardKeyboardWatermarkSettings.BLEND_NORMAL,
                                GboardKeyboardWatermarkSettings.BLEND_SCREEN,
                                GboardKeyboardWatermarkSettings.BLEND_OVERLAY,
                                GboardKeyboardWatermarkSettings.BLEND_SOFT_LIGHT,
                                GboardKeyboardWatermarkSettings.BLEND_MULTIPLY,
                                GboardKeyboardWatermarkSettings.BLEND_PLUS
                        },
                        snap.blendMode,
                        null,
                        null,
                        selected -> {
                            GboardKeyboardWatermarkSettings.setBlendMode(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_watermark_coverage_title),
                text(R.string.gboard_watermark_coverage_summary),
                coverageLabel(snap.coverageArea),
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_watermark_coverage_title),
                        new String[] {
                                text(R.string.gboard_watermark_coverage_keys_only),
                                text(R.string.gboard_watermark_coverage_full_keyboard)
                        },
                        new String[] {
                                GboardKeyboardWatermarkSettings.COVERAGE_KEYS_ONLY,
                                GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD
                        },
                        snap.coverageArea,
                        null,
                        null,
                        selected -> {
                            GboardKeyboardWatermarkSettings.setCoverageArea(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_watermark_section_appearance), appearanceRows));

        // 4. Actions
        List<GboardPatchesSettingsContract.Row> actionRows = new ArrayList<>();
        actionRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_watermark_reset_title),
                text(R.string.gboard_watermark_reset_summary),
                enabled,
                () -> confirmAndRun(
                        owner,
                        text(R.string.gboard_watermark_reset_title),
                        text(R.string.gboard_watermark_reset_confirm),
                        () -> {
                            GboardKeyboardWatermarkSettings.resetAppearanceDefaults(owner);
                            GboardPatchesSettingsContract.refresh(host);
                        })));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_watermark_section_actions), actionRows));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                text(R.string.gboard_patches_header_badge),
                getEntryTitle(),
                text(R.string.gboard_watermark_page_summary),
                Collections.emptyList(),
                sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    private void importCustomImage(
            GboardPatchesSettingsContract.FeatureHost host, Context owner) {
        GboardPatchesSettingsContract.openBinaryDocument(
                host,
                new String[] {"image/png", "image/webp", "image/jpeg"},
                GboardKeyboardWatermarkImages.MAX_IMPORT_BYTES,
                document -> {
                    try {
                        String encoded = GboardKeyboardWatermarkImages.importImage(
                                document.getData());
                        if (!GboardKeyboardWatermarkSettings.setCustomImage(owner, encoded)) {
                            throw new java.io.IOException("Could not persist watermark image");
                        }
                        GboardPatchesSettingsContract.showMessage(
                                host, text(R.string.gboard_watermark_import_success));
                        GboardPatchesSettingsContract.refresh(host);
                    } catch (Throwable failure) {
                        Log.w(TAG, "Failed to import keyboard watermark image", failure);
                        GboardPatchesSettingsContract.showMessage(
                                host, text(R.string.gboard_watermark_import_failed));
                    }
                });
    }

    private void showCustomColorDialog(
            GboardPatchesSettingsContract.FeatureHost host,
            Context owner,
            String currentHex) {
        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss -> {
            int pad = Math.round(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 20, owner.getResources().getDisplayMetrics()));
            int swatchSize = Math.round(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 36, owner.getResources().getDisplayMetrics()));

            LinearLayout container = new LinearLayout(owner);
            container.setOrientation(LinearLayout.HORIZONTAL);
            container.setGravity(Gravity.CENTER_VERTICAL);
            container.setPadding(pad, pad / 2, pad, pad / 2);

            View swatch = new View(owner);
            GradientDrawable swatchBg = new GradientDrawable();
            swatchBg.setShape(GradientDrawable.OVAL);
            swatchBg.setColor(GboardKeyboardWatermarkSettings.parseHexColor(
                    currentHex, Color.WHITE));
            swatchBg.setStroke(2, 0x44888888);
            swatch.setBackground(swatchBg);
            LinearLayout.LayoutParams swatchParams =
                    new LinearLayout.LayoutParams(swatchSize, swatchSize);
            swatchParams.rightMargin = pad / 2;
            container.addView(swatch, swatchParams);

            EditText input = new EditText(owner);
            input.setSingleLine(true);
            input.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            input.setHint("#RRGGBB");
            input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(9)});
            input.setText(GboardKeyboardWatermarkSettings.normalizeHexColor(currentHex));
            input.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String candidate = s == null ? "" : s.toString().trim();
                    try {
                        if (!candidate.startsWith("#")) {
                            candidate = "#" + candidate;
                        }
                        if (candidate.length() == 7 || candidate.length() == 9) {
                            swatchBg.setColor(Color.parseColor(candidate));
                        }
                    } catch (IllegalArgumentException ignored) {
                        // Wait for complete valid hex.
                    }
                }
            });
            container.addView(input, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            AlertDialog dialog = new AlertDialog.Builder(owner)
                    .setTitle(text(R.string.gboard_watermark_tint_custom_dialog_title))
                    .setView(container)
                    .setPositiveButton(android.R.string.ok, (d, which) -> {
                        String raw = input.getText() == null ? "" : input.getText().toString();
                        String trimmed = raw.trim();
                        if (!trimmed.startsWith("#")) {
                            trimmed = "#" + trimmed;
                        }
                        try {
                            Color.parseColor(trimmed);
                            GboardKeyboardWatermarkSettings.setCustomTintHex(owner, trimmed);
                            GboardPatchesSettingsContract.refresh(host);
                        } catch (IllegalArgumentException invalid) {
                            GboardPatchesSettingsContract.showMessage(
                                    host, text(R.string.gboard_watermark_tint_custom_invalid));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            dialog.setOnDismissListener(d -> {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            });
            dialog.show();
            return true;
        });
    }

    private String imageSourceLabel(GboardKeyboardWatermarkSettings.Snapshot snap) {
        if (snap.usesCustomImage()) {
            return text(R.string.gboard_watermark_source_custom);
        }
        return text(R.string.gboard_watermark_source_spidey);
    }

    private String tintModeLabel(GboardKeyboardWatermarkSettings.Snapshot snap) {
        switch (snap.tintMode) {
            case GboardKeyboardWatermarkSettings.TINT_MATERIAL_ACCENT:
                return text(R.string.gboard_watermark_tint_material_accent);
            case GboardKeyboardWatermarkSettings.TINT_ORIGINAL:
                return text(R.string.gboard_watermark_tint_original);
            case GboardKeyboardWatermarkSettings.TINT_SPIDER_RED:
                return text(R.string.gboard_watermark_tint_spider_red);
            case GboardKeyboardWatermarkSettings.TINT_WHITE:
                return text(R.string.gboard_watermark_tint_white);
            case GboardKeyboardWatermarkSettings.TINT_BLACK:
                return text(R.string.gboard_watermark_tint_black);
            case GboardKeyboardWatermarkSettings.TINT_CUSTOM:
                return snap.customTintHex;
            case GboardKeyboardWatermarkSettings.TINT_AUTO:
            default:
                return text(R.string.gboard_watermark_tint_auto);
        }
    }

    private String blendModeLabel(String mode) {
        switch (GboardKeyboardWatermarkSettings.normalizeBlendMode(mode)) {
            case GboardKeyboardWatermarkSettings.BLEND_SCREEN:
                return text(R.string.gboard_watermark_blend_screen);
            case GboardKeyboardWatermarkSettings.BLEND_OVERLAY:
                return text(R.string.gboard_watermark_blend_overlay);
            case GboardKeyboardWatermarkSettings.BLEND_SOFT_LIGHT:
                return text(R.string.gboard_watermark_blend_soft_light);
            case GboardKeyboardWatermarkSettings.BLEND_MULTIPLY:
                return text(R.string.gboard_watermark_blend_multiply);
            case GboardKeyboardWatermarkSettings.BLEND_PLUS:
                return text(R.string.gboard_watermark_blend_plus);
            case GboardKeyboardWatermarkSettings.BLEND_NORMAL:
            default:
                return text(R.string.gboard_watermark_blend_normal);
        }
    }

    private String coverageLabel(String area) {
        if (GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD.equals(area)) {
            return text(R.string.gboard_watermark_coverage_full_keyboard);
        }
        return text(R.string.gboard_watermark_coverage_keys_only);
    }

    private static void confirmAndRun(
            Context owner, String title, String message, Runnable action) {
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
