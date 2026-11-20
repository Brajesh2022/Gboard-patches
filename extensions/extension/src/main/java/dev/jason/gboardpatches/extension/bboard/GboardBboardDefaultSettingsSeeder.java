package dev.jason.gboardpatches.extension.bboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import dev.jason.gboardpatches.extension.backuprestore.GboardPatchesBackupManager;
import dev.jason.gboardpatches.extension.clipboard.GboardClipboardSettings;
import dev.jason.gboardpatches.extension.customaiwriter.GboardCustomAiWriterSettings;
import dev.jason.gboardpatches.extension.longpressemoji.GboardLongPressEmojiSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.toprowswipe.GboardTopRowSwipeSettings;

/**
 * Seeds bundled Bboard default settings once on fresh install without overwriting upgrades.
 *
 * <p>All preference access flows through {@link GboardPatchesSettings#preferencesOrNull} so
 * Direct Boot storage guards are preserved without adding any manifest provider.
 */
public final class GboardBboardDefaultSettingsSeeder {
    public static final String DEFAULT_SETTINGS_ASSET_NAME = "bboard_default_settings.json";
    public static final String STATE_PREF_FILE = "bboard_defaults_state";
    public static final String PREF_KEY_DEFAULTS_SEEDED = "pref_bboard_defaults_seeded_v1";

    private static final String TAG = "GboardPatches";
    private static final Object SEED_LOCK = new Object();
    private static final ThreadLocal<Boolean> IN_SEED = new ThreadLocal<>();
    private static final String[] USER_CONFIG_PREF_FILES = {
            GboardClipboardSettings.PREF_FILE,
            GboardCustomAiWriterSettings.PREF_FILE,
            GboardLongPressEmojiSettings.PREF_FILE,
            GboardTopRowSwipeSettings.PREF_FILE,
    };

    private static volatile boolean sSeedCheckCompleted;

    private GboardBboardDefaultSettingsSeeder() {
    }

    /**
     * Checks once per unlocked process whether fresh-install Bboard defaults should be applied.
     */
    public static void ensureSeededIfNeeded(Context context) {
        if (sSeedCheckCompleted || Boolean.TRUE.equals(IN_SEED.get()) || context == null) {
            return;
        }
        if (!GboardPatchesSettings.isUserUnlocked(context)) {
            return;
        }
        synchronized (SEED_LOCK) {
            if (sSeedCheckCompleted || Boolean.TRUE.equals(IN_SEED.get())) {
                return;
            }
            IN_SEED.set(Boolean.TRUE);
            try {
                if (!GboardPatchesFeatureAvailability.hasFeature(
                        context, GboardPatchesFeatureAvailability.FEATURE_BBOARD_BRANDING)) {
                    return;
                }
                seedIfNeededLocked(context, null);
            } catch (Throwable failure) {
                try {
                    Log.w(TAG, "Bboard default settings check skipped", failure);
                } catch (Throwable ignored) {
                    // Fail closed when Android logging is unavailable in unit tests.
                }
            } finally {
                IN_SEED.remove();
            }
        }
    }

    /**
     * Package/test entry point that applies the given preset JSON once on fresh installs.
     *
     * @return {@code true} if defaults were newly applied, {@code false} if skipped or failed.
     */
    public static boolean seedIfNeeded(Context context, String bundledJson) {
        if (context == null || !GboardPatchesSettings.isUserUnlocked(context)) {
            return false;
        }
        synchronized (SEED_LOCK) {
            if (Boolean.TRUE.equals(IN_SEED.get())) {
                return false;
            }
            IN_SEED.set(Boolean.TRUE);
            try {
                return seedIfNeededLocked(context, bundledJson);
            } finally {
                IN_SEED.remove();
            }
        }
    }

    public static String readBundledDefaultsJson(Context context) {
        if (context == null) {
            return null;
        }
        Context applicationContext = context.getApplicationContext();
        Context assetContext = applicationContext != null ? applicationContext : context;
        try {
            AssetManager assets = assetContext.getAssets();
            if (assets == null) {
                return null;
            }
            try (InputStream input = assets.open(DEFAULT_SETTINGS_ASSET_NAME)) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
                return output.toString(StandardCharsets.UTF_8.name());
            }
        } catch (Throwable unavailable) {
            return null;
        }
    }

    public static void resetForTesting() {
        synchronized (SEED_LOCK) {
            sSeedCheckCompleted = false;
            IN_SEED.remove();
        }
    }

    private static boolean seedIfNeededLocked(Context context, String explicitJson) {
        SharedPreferences statePrefs = GboardPatchesSettings.preferencesOrNull(
                context, STATE_PREF_FILE);
        if (statePrefs == null) {
            return false;
        }
        if (statePrefs.getBoolean(PREF_KEY_DEFAULTS_SEEDED, false)) {
            sSeedCheckCompleted = true;
            return false;
        }

        if (hasExistingUserSettings(context)) {
            statePrefs.edit().putBoolean(PREF_KEY_DEFAULTS_SEEDED, true).commit();
            sSeedCheckCompleted = true;
            return false;
        }

        String json = explicitJson != null ? explicitJson : readBundledDefaultsJson(context);
        if (json == null || json.trim().isEmpty()) {
            sSeedCheckCompleted = true;
            return false;
        }

        GboardPatchesBackupManager.RestoreResult result =
                GboardPatchesBackupManager.restoreBackup(context, json);
        if (result.isSuccess() || result.getRestoredStoreCount() > 0) {
            statePrefs.edit().putBoolean(PREF_KEY_DEFAULTS_SEEDED, true).commit();
            sSeedCheckCompleted = true;
            return true;
        }
        return false;
    }

    private static boolean hasExistingUserSettings(Context context) {
        SharedPreferences corePrefs = GboardPatchesSettings.preferencesOrNull(
                context, GboardPatchesSettings.PREF_FILE);
        if (corePrefs != null) {
            Map<String, ?> entries = corePrefs.getAll();
            if (entries != null) {
                for (String key : entries.keySet()) {
                    if (!GboardPatchesSettings.PREF_KEY_SETTINGS_UI_LANGUAGE.equals(key)) {
                        return true;
                    }
                }
            }
        }
        for (String prefFile : USER_CONFIG_PREF_FILES) {
            SharedPreferences featurePrefs = GboardPatchesSettings.preferencesOrNull(
                    context, prefFile);
            if (featurePrefs != null && !featurePrefs.getAll().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
