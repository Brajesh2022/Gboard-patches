package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Direct-Boot-safe settings store for the Keyboard Watermark overlay.
 *
 * <p>Disabled by default ({@link #DEFAULT_ENABLED} is {@code false}); users explicitly enable
 * and tune opacity, scale, position, rotation, tint, coverage area, and custom image from
 * Settings → Keyboard Layout → Keyboard Watermark.
 */
public final class GboardKeyboardWatermarkSettings {
    public static final String PREF_FILE = "gboard_patches_keyboard_watermark";

    public static final String KEY_ENABLED = "pref_enabled";
    public static final String KEY_IMAGE_SOURCE = "pref_image_source";
    public static final String KEY_CUSTOM_IMAGE = "pref_custom_image";
    public static final String KEY_OPACITY_PERCENT = "pref_opacity_percent";
    public static final String KEY_SCALE_PERCENT = "pref_scale_percent";
    public static final String KEY_OFFSET_X_PERCENT = "pref_offset_x_percent";
    public static final String KEY_OFFSET_Y_PERCENT = "pref_offset_y_percent";
    public static final String KEY_ROTATION_DEGREES = "pref_rotation_degrees";
    public static final String KEY_TINT_MODE = "pref_tint_mode";
    public static final String KEY_CUSTOM_TINT_HEX = "pref_custom_tint_hex";
    public static final String KEY_BLEND_MODE = "pref_blend_mode";
    public static final String KEY_COVERAGE_AREA = "pref_coverage_area";

    public static final String SOURCE_SPIDEY = "spidey";
    public static final String SOURCE_CUSTOM = "custom";

    public static final String TINT_AUTO = "auto";
    public static final String TINT_MATERIAL_ACCENT = "material_accent";
    public static final String TINT_ORIGINAL = "original";
    public static final String TINT_SPIDER_RED = "spider_red";
    public static final String TINT_WHITE = "white";
    public static final String TINT_BLACK = "black";
    public static final String TINT_CUSTOM = "custom";

    public static final String BLEND_NORMAL = "normal";
    public static final String BLEND_SCREEN = "screen";
    public static final String BLEND_OVERLAY = "overlay";
    public static final String BLEND_SOFT_LIGHT = "soft_light";
    public static final String BLEND_MULTIPLY = "multiply";
    public static final String BLEND_PLUS = "plus";

    public static final String COVERAGE_KEYS_ONLY = "keys_only";
    public static final String COVERAGE_FULL_KEYBOARD = "full_keyboard";

    public static final boolean DEFAULT_ENABLED = false;
    public static final String DEFAULT_IMAGE_SOURCE = SOURCE_SPIDEY;
    public static final int DEFAULT_OPACITY_PERCENT = 18;
    public static final int MIN_OPACITY_PERCENT = 5;
    public static final int MAX_OPACITY_PERCENT = 100;

    public static final int DEFAULT_SCALE_PERCENT = 92;
    public static final int MIN_SCALE_PERCENT = 20;
    public static final int MAX_SCALE_PERCENT = 180;

    public static final int DEFAULT_OFFSET_X_PERCENT = 0;
    public static final int DEFAULT_OFFSET_Y_PERCENT = 0;
    public static final int MIN_OFFSET_PERCENT = -50;
    public static final int MAX_OFFSET_PERCENT = 50;

    public static final int DEFAULT_ROTATION_DEGREES = 0;
    public static final int MIN_ROTATION_DEGREES = -180;
    public static final int MAX_ROTATION_DEGREES = 180;

    public static final String DEFAULT_TINT_MODE = TINT_AUTO;
    public static final String DEFAULT_CUSTOM_TINT_HEX = "#FFFFFF";
    public static final String DEFAULT_BLEND_MODE = BLEND_NORMAL;
    public static final String DEFAULT_COVERAGE_AREA = COVERAGE_KEYS_ONLY;

    public static final int SPIDER_RED_COLOR = 0xFFE53935;
    public static final int AUTO_DARK_SURFACE_COLOR = 0xFFFFFFFF;
    public static final int AUTO_LIGHT_SURFACE_COLOR = 0xFF1F1F1F;

    /** Maximum Base64 string length accepted for an imported custom watermark (~512 KB binary). */
    public static final int MAX_CUSTOM_IMAGE_BASE64_LENGTH = 700_000;

    private static final AtomicInteger REVISION = new AtomicInteger(1);

    private GboardKeyboardWatermarkSettings() {
    }

    public static final class Snapshot {
        public final int revision;
        public final boolean enabled;
        public final String imageSource;
        public final String customImageBase64;
        public final int opacityPercent;
        public final int scalePercent;
        public final int offsetXPercent;
        public final int offsetYPercent;
        public final int rotationDegrees;
        public final String tintMode;
        public final String customTintHex;
        public final String blendMode;
        public final String coverageArea;

        public Snapshot(
                int revision,
                boolean enabled,
                String imageSource,
                String customImageBase64,
                int opacityPercent,
                int scalePercent,
                int offsetXPercent,
                int offsetYPercent,
                int rotationDegrees,
                String tintMode,
                String customTintHex,
                String blendMode,
                String coverageArea) {
            this.revision = revision;
            this.enabled = enabled;
            this.imageSource = normalizeImageSource(imageSource);
            this.customImageBase64 = boundCustomImage(customImageBase64);
            this.opacityPercent = clampOpacity(opacityPercent);
            this.scalePercent = clampScale(scalePercent);
            this.offsetXPercent = clampOffset(offsetXPercent);
            this.offsetYPercent = clampOffset(offsetYPercent);
            this.rotationDegrees = clampRotation(rotationDegrees);
            this.tintMode = normalizeTintMode(tintMode);
            this.customTintHex = normalizeHexColor(customTintHex);
            this.blendMode = normalizeBlendMode(blendMode);
            this.coverageArea = normalizeCoverageArea(coverageArea);
        }

        public boolean hasCustomImage() {
            return !customImageBase64.isEmpty();
        }

        public boolean usesCustomImage() {
            return SOURCE_CUSTOM.equals(imageSource) && hasCustomImage();
        }

        public Snapshot withAdjustments(
                int opacityPercent,
                int scalePercent,
                int offsetXPercent,
                int offsetYPercent,
                int rotationDegrees) {
            return new Snapshot(
                    revision,
                    enabled,
                    imageSource,
                    customImageBase64,
                    opacityPercent,
                    scalePercent,
                    offsetXPercent,
                    offsetYPercent,
                    rotationDegrees,
                    tintMode,
                    customTintHex,
                    blendMode,
                    coverageArea);
        }
    }

    public static Snapshot defaultSnapshot() {
        return new Snapshot(
                REVISION.get(),
                DEFAULT_ENABLED,
                DEFAULT_IMAGE_SOURCE,
                "",
                DEFAULT_OPACITY_PERCENT,
                DEFAULT_SCALE_PERCENT,
                DEFAULT_OFFSET_X_PERCENT,
                DEFAULT_OFFSET_Y_PERCENT,
                DEFAULT_ROTATION_DEGREES,
                DEFAULT_TINT_MODE,
                DEFAULT_CUSTOM_TINT_HEX,
                DEFAULT_BLEND_MODE,
                DEFAULT_COVERAGE_AREA);
    }

    public static int currentRevision() {
        return REVISION.get();
    }

    public static void refreshRuntime() {
        REVISION.incrementAndGet();
        GboardKeyboardWatermarkImages.clearCustomCache();
        GboardKeyboardWatermarkRuntime.notifySettingsChanged();
    }

    public static boolean refreshRuntime(Context ignoredContext) {
        refreshRuntime();
        return true;
    }

    public static Snapshot snapshot(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                PREF_FILE,
                GboardKeyboardWatermarkSettings::readSnapshot,
                defaultSnapshot());
    }

    public static Snapshot readSnapshot(SharedPreferences preferences) {
        if (preferences == null) {
            return defaultSnapshot();
        }
        return new Snapshot(
                REVISION.get(),
                preferences.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
                preferences.getString(KEY_IMAGE_SOURCE, DEFAULT_IMAGE_SOURCE),
                preferences.getString(KEY_CUSTOM_IMAGE, ""),
                preferences.getInt(KEY_OPACITY_PERCENT, DEFAULT_OPACITY_PERCENT),
                preferences.getInt(KEY_SCALE_PERCENT, DEFAULT_SCALE_PERCENT),
                preferences.getInt(KEY_OFFSET_X_PERCENT, DEFAULT_OFFSET_X_PERCENT),
                preferences.getInt(KEY_OFFSET_Y_PERCENT, DEFAULT_OFFSET_Y_PERCENT),
                preferences.getInt(KEY_ROTATION_DEGREES, DEFAULT_ROTATION_DEGREES),
                preferences.getString(KEY_TINT_MODE, DEFAULT_TINT_MODE),
                preferences.getString(KEY_CUSTOM_TINT_HEX, DEFAULT_CUSTOM_TINT_HEX),
                preferences.getString(KEY_BLEND_MODE, DEFAULT_BLEND_MODE),
                preferences.getString(KEY_COVERAGE_AREA, DEFAULT_COVERAGE_AREA));
    }

    public static boolean setEnabled(Context context, boolean enabled) {
        return write(context, editor -> editor.putBoolean(KEY_ENABLED, enabled));
    }

    public static boolean setImageSource(Context context, String source) {
        return write(context, editor -> editor.putString(KEY_IMAGE_SOURCE, normalizeImageSource(source)));
    }

    public static boolean setCustomImage(Context context, String base64) {
        String bounded = boundCustomImage(base64);
        if (bounded.isEmpty()) {
            return false;
        }
        return write(context, editor -> {
            editor.putString(KEY_CUSTOM_IMAGE, bounded);
            editor.putString(KEY_IMAGE_SOURCE, SOURCE_CUSTOM);
        });
    }

    public static boolean removeCustomImage(Context context) {
        return write(context, editor -> {
            editor.remove(KEY_CUSTOM_IMAGE);
            editor.putString(KEY_IMAGE_SOURCE, SOURCE_SPIDEY);
        });
    }

    public static boolean setOpacityPercent(Context context, int percent) {
        return write(context, editor -> editor.putInt(KEY_OPACITY_PERCENT, clampOpacity(percent)));
    }

    public static boolean setScalePercent(Context context, int percent) {
        return write(context, editor -> editor.putInt(KEY_SCALE_PERCENT, clampScale(percent)));
    }

    public static boolean setOffsetXPercent(Context context, int percent) {
        return write(context, editor -> editor.putInt(KEY_OFFSET_X_PERCENT, clampOffset(percent)));
    }

    public static boolean setOffsetYPercent(Context context, int percent) {
        return write(context, editor -> editor.putInt(KEY_OFFSET_Y_PERCENT, clampOffset(percent)));
    }

    public static boolean setRotationDegrees(Context context, int degrees) {
        return write(context, editor -> editor.putInt(KEY_ROTATION_DEGREES, clampRotation(degrees)));
    }

    public static boolean setTintMode(Context context, String mode) {
        return write(context, editor -> editor.putString(KEY_TINT_MODE, normalizeTintMode(mode)));
    }

    public static boolean setCustomTintHex(Context context, String hex) {
        String normalized = normalizeHexColor(hex);
        return write(context, editor -> {
            editor.putString(KEY_CUSTOM_TINT_HEX, normalized);
            editor.putString(KEY_TINT_MODE, TINT_CUSTOM);
        });
    }

    public static boolean setBlendMode(Context context, String blendMode) {
        return write(context, editor -> editor.putString(KEY_BLEND_MODE, normalizeBlendMode(blendMode)));
    }

    public static boolean setCoverageArea(Context context, String area) {
        return write(context, editor -> editor.putString(KEY_COVERAGE_AREA, normalizeCoverageArea(area)));
    }

    public static boolean resetAppearanceDefaults(Context context) {
        return write(context, editor -> {
            editor.putInt(KEY_OPACITY_PERCENT, DEFAULT_OPACITY_PERCENT);
            editor.putInt(KEY_SCALE_PERCENT, DEFAULT_SCALE_PERCENT);
            editor.putInt(KEY_OFFSET_X_PERCENT, DEFAULT_OFFSET_X_PERCENT);
            editor.putInt(KEY_OFFSET_Y_PERCENT, DEFAULT_OFFSET_Y_PERCENT);
            editor.putInt(KEY_ROTATION_DEGREES, DEFAULT_ROTATION_DEGREES);
            editor.putString(KEY_TINT_MODE, DEFAULT_TINT_MODE);
            editor.putString(KEY_CUSTOM_TINT_HEX, DEFAULT_CUSTOM_TINT_HEX);
            editor.putString(KEY_BLEND_MODE, DEFAULT_BLEND_MODE);
            editor.putString(KEY_COVERAGE_AREA, DEFAULT_COVERAGE_AREA);
        });
    }

    public static int clampOpacity(int value) {
        return Math.max(MIN_OPACITY_PERCENT, Math.min(MAX_OPACITY_PERCENT, value));
    }

    public static int clampScale(int value) {
        return Math.max(MIN_SCALE_PERCENT, Math.min(MAX_SCALE_PERCENT, value));
    }

    public static int clampOffset(int value) {
        return Math.max(MIN_OFFSET_PERCENT, Math.min(MAX_OFFSET_PERCENT, value));
    }

    public static int clampRotation(int value) {
        return Math.max(MIN_ROTATION_DEGREES, Math.min(MAX_ROTATION_DEGREES, value));
    }

    public static String normalizeImageSource(String raw) {
        if (SOURCE_CUSTOM.equals(raw)) {
            return SOURCE_CUSTOM;
        }
        return SOURCE_SPIDEY;
    }

    public static String normalizeTintMode(String raw) {
        if (raw == null) {
            return DEFAULT_TINT_MODE;
        }
        switch (raw) {
            case TINT_AUTO:
            case TINT_MATERIAL_ACCENT:
            case TINT_ORIGINAL:
            case TINT_SPIDER_RED:
            case TINT_WHITE:
            case TINT_BLACK:
            case TINT_CUSTOM:
                return raw;
            default:
                return DEFAULT_TINT_MODE;
        }
    }

    public static String normalizeBlendMode(String raw) {
        if (raw == null) {
            return DEFAULT_BLEND_MODE;
        }
        switch (raw) {
            case BLEND_NORMAL:
            case BLEND_SCREEN:
            case BLEND_OVERLAY:
            case BLEND_SOFT_LIGHT:
            case BLEND_MULTIPLY:
            case BLEND_PLUS:
                return raw;
            default:
                return DEFAULT_BLEND_MODE;
        }
    }

    public static String normalizeCoverageArea(String raw) {
        if (COVERAGE_FULL_KEYBOARD.equals(raw)) {
            return COVERAGE_FULL_KEYBOARD;
        }
        return COVERAGE_KEYS_ONLY;
    }

    public static String normalizeHexColor(String raw) {
        if (raw == null) {
            return DEFAULT_CUSTOM_TINT_HEX;
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        if (!trimmed.startsWith("#")) {
            trimmed = "#" + trimmed;
        }
        if (trimmed.length() == 9) {
            // Strip alpha prefix if user typed #AARRGGBB; opacity is controlled by the fade slider.
            trimmed = "#" + trimmed.substring(3);
        }
        if (trimmed.length() != 7) {
            return DEFAULT_CUSTOM_TINT_HEX;
        }
        try {
            Color.parseColor(trimmed);
            return trimmed;
        } catch (IllegalArgumentException ignored) {
            return DEFAULT_CUSTOM_TINT_HEX;
        }
    }

    public static int parseHexColor(String hex, int fallback) {
        try {
            return Color.parseColor(normalizeHexColor(hex));
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static String boundCustomImage(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_CUSTOM_IMAGE_BASE64_LENGTH) {
            return "";
        }
        return raw;
    }

    private interface EditorMutation {
        void apply(SharedPreferences.Editor editor);
    }

    private static boolean write(Context context, EditorMutation mutation) {
        SharedPreferences preferences = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (preferences == null) {
            return false;
        }
        SharedPreferences.Editor editor = preferences.edit();
        mutation.apply(editor);
        boolean ok = editor.commit();
        if (ok) {
            refreshRuntime();
        }
        return ok;
    }
}
