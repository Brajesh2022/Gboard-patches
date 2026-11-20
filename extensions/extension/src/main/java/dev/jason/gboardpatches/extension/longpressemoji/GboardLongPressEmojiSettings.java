package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.BreakIterator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Direct-Boot-safe settings store for Long-Press Emoji Keys (QWERTY rows 2 & 3: A-L, Z-M).
 */
public final class GboardLongPressEmojiSettings {
    public static final String PREF_FILE = "gboard_patches_long_press_emoji_keys";

    public static final String KEY_ENABLED = "pref_enabled";
    public static final String KEY_COLOR_MODE = "pref_color_mode";
    public static final String KEY_HINT_SIZE = "pref_hint_size";
    public static final String KEY_PREFIX = "pref_key_";

    public static final String COLOR_MATERIAL_ACCENT = "material_accent";
    public static final String COLOR_MATERIAL_KEY = "material_key";
    public static final String COLOR_ORIGINAL = "original";

    public static final String SIZE_SMALL = "small";
    public static final String SIZE_MEDIUM = "medium";
    public static final String SIZE_LARGE = "large";

    public static final String[] ROW2_KEYS = {
            "a", "s", "d", "f", "g", "h", "j", "k", "l"
    };
    public static final String[] ROW3_KEYS = {
            "z", "x", "c", "v", "b", "n", "m"
    };
    public static final String[] ALL_KEYS = {
            "a", "s", "d", "f", "g", "h", "j", "k", "l",
            "z", "x", "c", "v", "b", "n", "m"
    };

    private static final Map<String, String> DEFAULT_MAPPINGS = buildDefaultMappings();
    private static final AtomicInteger REVISION = new AtomicInteger(1);

    private GboardLongPressEmojiSettings() {
    }

    public static final class Snapshot {
        public final int revision;
        public final boolean enabled;
        public final String colorMode;
        public final String hintSize;
        public final Map<String, String> mappings;

        Snapshot(int revision, boolean enabled, String colorMode, String hintSize,
                Map<String, String> mappings) {
            this.revision = revision;
            this.enabled = enabled;
            this.colorMode = colorMode;
            this.hintSize = hintSize;
            this.mappings = mappings;
        }

        public String emojiForLetter(String singleAsciiLetter) {
            if (!enabled) {
                return null;
            }
            String key = normalizeSupportedKey(singleAsciiLetter);
            if (key == null) {
                return null;
            }
            String emoji = mappings.get(key);
            return emoji == null || emoji.isEmpty() ? null : emoji;
        }

        public String rawEmojiForKey(String key) {
            String normalized = normalizeSupportedKey(key);
            if (normalized == null) {
                return "";
            }
            String emoji = mappings.get(normalized);
            return emoji == null ? "" : emoji;
        }

        public int mappedKeyCount() {
            int count = 0;
            for (String key : ALL_KEYS) {
                String value = mappings.get(key);
                if (value != null && !value.isEmpty()) {
                    count++;
                }
            }
            return count;
        }
    }

    public static Snapshot snapshot(Context context) {
        int currentRevision = REVISION.get();
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                PREF_FILE,
                preferences -> readSnapshot(preferences, currentRevision),
                defaultSnapshot(currentRevision));
    }

    public static Snapshot defaultSnapshot() {
        return defaultSnapshot(REVISION.get());
    }

    public static String defaultEmojiForKey(String key) {
        String normalized = normalizeSupportedKey(key);
        if (normalized == null) {
            return "";
        }
        String value = DEFAULT_MAPPINGS.get(normalized);
        return value == null ? "" : value;
    }

    public static int currentRevision() {
        return REVISION.get();
    }

    public static boolean isSupportedKey(String token) {
        return normalizeSupportedKey(token) != null;
    }

    public static String normalizeSupportedKey(String token) {
        if (token == null || token.length() != 1) {
            return null;
        }
        char c = token.charAt(0);
        if (c >= 'A' && c <= 'Z') {
            c = (char) (c - 'A' + 'a');
        }
        String lower = String.valueOf(c);
        return DEFAULT_MAPPINGS.containsKey(lower) ? lower : null;
    }

    /**
     * Normalizes user input to a single Unicode grapheme cluster (preserving multi-codepoint
     * emojis, variation selectors, skin tones, flags, and ZWJ sequences), or "" if blank.
     */
    public static String sanitizeEmoji(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(trimmed);
        int start = iterator.first();
        int end = iterator.next();
        if (start == BreakIterator.DONE || end == BreakIterator.DONE || end <= start) {
            return "";
        }
        String firstCluster = trimmed.substring(start, end).trim();
        return firstCluster.isEmpty() ? "" : firstCluster;
    }

    public static String normalizeColorMode(String value) {
        if (COLOR_MATERIAL_KEY.equals(value)) {
            return COLOR_MATERIAL_KEY;
        }
        if (COLOR_ORIGINAL.equals(value)) {
            return COLOR_ORIGINAL;
        }
        return COLOR_MATERIAL_ACCENT;
    }

    public static String normalizeHintSize(String value) {
        if (SIZE_SMALL.equals(value)) {
            return SIZE_SMALL;
        }
        if (SIZE_LARGE.equals(value)) {
            return SIZE_LARGE;
        }
        return SIZE_MEDIUM;
    }

    public static void setEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        notifyChanged(context);
    }

    public static void setColorMode(Context context, String colorMode) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        prefs.edit().putString(KEY_COLOR_MODE, normalizeColorMode(colorMode)).apply();
        notifyChanged(context);
    }

    public static void setHintSize(Context context, String hintSize) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        prefs.edit().putString(KEY_HINT_SIZE, normalizeHintSize(hintSize)).apply();
        notifyChanged(context);
    }

    public static void setKeyEmoji(Context context, String key, String rawEmoji) {
        String normalizedKey = normalizeSupportedKey(key);
        if (normalizedKey == null) {
            return;
        }
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        String sanitized = sanitizeEmoji(rawEmoji);
        prefs.edit().putString(KEY_PREFIX + normalizedKey, sanitized).apply();
        notifyChanged(context);
    }

    public static void resetDefaultMappings(Context context) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : ALL_KEYS) {
            editor.remove(KEY_PREFIX + key);
        }
        editor.apply();
        notifyChanged(context);
    }

    public static void clearAllMappings(Context context) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : ALL_KEYS) {
            editor.putString(KEY_PREFIX + key, "");
        }
        editor.apply();
        notifyChanged(context);
    }

    public static boolean refreshRuntime(Context context) {
        notifyChanged(context);
        return true;
    }

    private static void notifyChanged(Context context) {
        REVISION.incrementAndGet();
        GboardLongPressEmojiHintRenderer.clearCache();
        GboardLongPressEmojiRuntime.refreshBoundKeys(context);
    }

    private static Snapshot readSnapshot(SharedPreferences prefs, int revision) {
        boolean enabled = prefs.getBoolean(KEY_ENABLED, true);
        String colorMode = normalizeColorMode(prefs.getString(KEY_COLOR_MODE, COLOR_MATERIAL_ACCENT));
        String hintSize = normalizeHintSize(prefs.getString(KEY_HINT_SIZE, SIZE_MEDIUM));
        Map<String, String> mappings = new LinkedHashMap<String, String>(ALL_KEYS.length);
        for (String key : ALL_KEYS) {
            String prefKey = KEY_PREFIX + key;
            String value;
            if (prefs.contains(prefKey)) {
                value = sanitizeEmoji(prefs.getString(prefKey, ""));
            } else {
                value = DEFAULT_MAPPINGS.get(key);
            }
            mappings.put(key, value == null ? "" : value);
        }
        return new Snapshot(revision, enabled, colorMode, hintSize,
                Collections.unmodifiableMap(mappings));
    }

    private static Snapshot defaultSnapshot(int revision) {
        return new Snapshot(
                revision,
                true,
                COLOR_MATERIAL_ACCENT,
                SIZE_MEDIUM,
                DEFAULT_MAPPINGS);
    }

    private static Map<String, String> buildDefaultMappings() {
        Map<String, String> map = new LinkedHashMap<String, String>(16);
        map.put("a", "\uD83D\uDE02");       // 😂
        map.put("s", "\uD83D\uDE0A");       // 😊
        map.put("d", "\uD83D\uDE0D");       // 😍
        map.put("f", "\uD83D\uDD25");       // 🔥
        map.put("g", "\uD83D\uDC4D");       // 👍
        map.put("h", "\u2764\uFE0F");       // ❤️
        map.put("j", "\uD83C\uDF89");       // 🎉
        map.put("k", "\uD83D\uDC4C");       // 👌
        map.put("l", "\uD83D\uDE2D");       // 😭
        map.put("z", "\uD83D\uDE34");       // 😴
        map.put("x", "\u274C");             // ❌
        map.put("c", "\uD83D\uDC4F");       // 👏
        map.put("v", "\u270C\uFE0F");       // ✌️
        map.put("b", "\uD83D\uDE0E");       // 😎
        map.put("n", "\uD83D\uDE4F");       // 🙏
        map.put("m", "\u2728");             // ✨
        return Collections.unmodifiableMap(map);
    }
}
