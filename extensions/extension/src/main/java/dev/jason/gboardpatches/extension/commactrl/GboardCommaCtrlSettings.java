package dev.jason.gboardpatches.extension.commactrl;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Direct-Boot-safe settings store for Comma Ctrl Key.
 *
 * <p>Replaces the comma key's stock long-press options (emoji/settings/one-handed) with a single
 * one-shot {@code CTRL} modifier toggle.
 */
public final class GboardCommaCtrlSettings {
    public static final String PREF_FILE = "gboard_patches_comma_ctrl_key";

    public static final String KEY_ENABLED = "pref_enabled";
    public static final String KEY_SHOW_HINT = "pref_show_hint";
    public static final String KEY_HAPTIC_FEEDBACK = "pref_haptic_feedback";

    public static final boolean DEFAULT_ENABLED = true;
    public static final boolean DEFAULT_SHOW_HINT = true;
    public static final boolean DEFAULT_HAPTIC_FEEDBACK = true;

    private static final AtomicInteger REVISION = new AtomicInteger(1);

    private GboardCommaCtrlSettings() {
    }

    public static final class Snapshot {
        public final int revision;
        public final boolean enabled;
        public final boolean showHint;
        public final boolean hapticFeedback;

        public Snapshot(int revision, boolean enabled, boolean showHint, boolean hapticFeedback) {
            this.revision = revision;
            this.enabled = enabled;
            this.showHint = showHint;
            this.hapticFeedback = hapticFeedback;
        }
    }

    public static Snapshot defaultSnapshot() {
        return new Snapshot(
                REVISION.get(),
                DEFAULT_ENABLED,
                DEFAULT_SHOW_HINT,
                DEFAULT_HAPTIC_FEEDBACK);
    }

    public static int currentRevision() {
        return REVISION.get();
    }

    public static void refreshRuntime() {
        REVISION.incrementAndGet();
        GboardCommaCtrlRuntime.onSettingsChanged();
    }

    public static boolean refreshRuntime(Context ignoredContext) {
        refreshRuntime();
        return true;
    }

    public static Snapshot snapshot(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                PREF_FILE,
                GboardCommaCtrlSettings::readSnapshot,
                defaultSnapshot());
    }

    public static Snapshot readSnapshot(SharedPreferences preferences) {
        if (preferences == null) {
            return defaultSnapshot();
        }
        return new Snapshot(
                REVISION.get(),
                preferences.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
                preferences.getBoolean(KEY_SHOW_HINT, DEFAULT_SHOW_HINT),
                preferences.getBoolean(KEY_HAPTIC_FEEDBACK, DEFAULT_HAPTIC_FEEDBACK));
    }

    public static boolean setEnabled(Context context, boolean enabled) {
        return write(context, editor -> editor.putBoolean(KEY_ENABLED, enabled));
    }

    public static boolean setShowHint(Context context, boolean showHint) {
        return write(context, editor -> editor.putBoolean(KEY_SHOW_HINT, showHint));
    }

    public static boolean setHapticFeedback(Context context, boolean hapticFeedback) {
        return write(context, editor -> editor.putBoolean(KEY_HAPTIC_FEEDBACK, hapticFeedback));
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
