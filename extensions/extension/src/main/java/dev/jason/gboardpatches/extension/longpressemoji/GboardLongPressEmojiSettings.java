package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Direct-Boot-safe settings store for Long-Press Emoji Keys (QWERTY rows 2 & 3: A-L, Z-M).
 * Each key maps a primary (base) emoji displayed on the keycap & selected first on long press,
 * plus optional swipe variants displayed right after the base emoji in the long-press popup.
 */
public final class GboardLongPressEmojiSettings {
    public static final String PREF_FILE = "gboard_patches_long_press_emoji_keys";

    public static final String KEY_ENABLED = "pref_enabled";
    public static final String KEY_COLOR_MODE = "pref_color_mode";
    public static final String KEY_HINT_SIZE = "pref_hint_size";
    public static final String KEY_PREFIX = "pref_key_";
    public static final String VARIANTS_PREFIX = "pref_variants_";

    public static final String COLOR_MATERIAL_ACCENT = "material_accent";
    public static final String COLOR_MATERIAL_KEY = "material_key";
    public static final String COLOR_ORIGINAL = "original";

    public static final String SIZE_SMALL = "small";
    public static final String SIZE_MEDIUM = "medium";
    public static final String SIZE_LARGE = "large";

    public static final int MAX_VARIANTS_PER_KEY = 8;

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

    private static final Map<String, KeyMapping> DEFAULT_MAPPINGS = buildDefaultMappings();
    private static final AtomicInteger REVISION = new AtomicInteger(1);

    private GboardLongPressEmojiSettings() {
    }

    public static final class KeyMapping {
        public static final KeyMapping EMPTY = new KeyMapping("", Collections.emptyList());

        public final String base;
        public final List<String> variants;
        private final List<String> allEmojis;

        public KeyMapping(String base, List<String> variants) {
            String cleanBase = sanitizeEmoji(base);
            this.base = cleanBase;

            List<String> cleanVariants = new ArrayList<String>();
            if (!cleanBase.isEmpty() && variants != null) {
                Set<String> seen = new LinkedHashSet<String>();
                seen.add(cleanBase);
                for (String raw : variants) {
                    if (cleanVariants.size() >= MAX_VARIANTS_PER_KEY) {
                        break;
                    }
                    String item = sanitizeEmoji(raw);
                    if (!item.isEmpty() && seen.add(item)) {
                        cleanVariants.add(item);
                    }
                }
            }
            this.variants = Collections.unmodifiableList(cleanVariants);

            if (cleanBase.isEmpty()) {
                this.allEmojis = Collections.emptyList();
            } else {
                List<String> combined = new ArrayList<String>(1 + cleanVariants.size());
                combined.add(cleanBase);
                combined.addAll(cleanVariants);
                this.allEmojis = Collections.unmodifiableList(combined);
            }
        }

        public boolean isEmpty() {
            return base.isEmpty();
        }

        public List<String> allEmojis() {
            return allEmojis;
        }

        public String formattedVariants() {
            if (variants.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < variants.size(); i++) {
                if (i > 0) {
                    sb.append(' ');
                }
                sb.append(variants.get(i));
            }
            return sb.toString();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof KeyMapping that)) return false;
            return base.equals(that.base) && variants.equals(that.variants);
        }

        @Override
        public int hashCode() {
            return 31 * base.hashCode() + variants.hashCode();
        }
    }

    public static final class Snapshot {
        public final int revision;
        public final boolean enabled;
        public final String colorMode;
        public final String hintSize;
        public final Map<String, KeyMapping> keyMappings;
        public final Map<String, String> mappings;

        Snapshot(int revision, boolean enabled, String colorMode, String hintSize,
                Map<String, KeyMapping> keyMappings) {
            this.revision = revision;
            this.enabled = enabled;
            this.colorMode = colorMode;
            this.hintSize = hintSize;
            this.keyMappings = keyMappings;
            Map<String, String> baseOnly = new LinkedHashMap<String, String>(keyMappings.size());
            for (Map.Entry<String, KeyMapping> entry : keyMappings.entrySet()) {
                baseOnly.put(entry.getKey(), entry.getValue().base);
            }
            this.mappings = Collections.unmodifiableMap(baseOnly);
        }

        public KeyMapping mappingForLetter(String singleAsciiLetter) {
            if (!enabled) {
                return null;
            }
            String key = normalizeSupportedKey(singleAsciiLetter);
            if (key == null) {
                return null;
            }
            KeyMapping mapping = keyMappings.get(key);
            return mapping == null || mapping.isEmpty() ? null : mapping;
        }

        public String emojiForLetter(String singleAsciiLetter) {
            KeyMapping mapping = mappingForLetter(singleAsciiLetter);
            return mapping == null ? null : mapping.base;
        }

        public List<String> emojisForLetter(String singleAsciiLetter) {
            KeyMapping mapping = mappingForLetter(singleAsciiLetter);
            return mapping == null ? Collections.emptyList() : mapping.allEmojis();
        }

        public KeyMapping rawMappingForKey(String key) {
            String normalized = normalizeSupportedKey(key);
            if (normalized == null) {
                return KeyMapping.EMPTY;
            }
            KeyMapping mapping = keyMappings.get(normalized);
            return mapping == null ? KeyMapping.EMPTY : mapping;
        }

        public String rawEmojiForKey(String key) {
            return rawMappingForKey(key).base;
        }

        public int mappedKeyCount() {
            int count = 0;
            for (String key : ALL_KEYS) {
                KeyMapping value = keyMappings.get(key);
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

    public static KeyMapping defaultMappingForKey(String key) {
        String normalized = normalizeSupportedKey(key);
        if (normalized == null) {
            return KeyMapping.EMPTY;
        }
        KeyMapping value = DEFAULT_MAPPINGS.get(normalized);
        return value == null ? KeyMapping.EMPTY : value;
    }

    public static String defaultEmojiForKey(String key) {
        return defaultMappingForKey(key).base;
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
     * Normalizes user input to a single Unicode emoji/grapheme cluster (preserving ZWJ sequences
     * like 🙂‍↕️/😮‍💨/😶‍🌫️/🙅‍♂️, variation selectors, skin tones, and flags), or "" if blank.
     */
    public static String sanitizeEmoji(String raw) {
        List<String> clusters = parseEmojiList(raw);
        return clusters.isEmpty() ? "" : clusters.get(0);
    }

    /**
     * Parses a user-entered string of emojis (either space/comma-separated or adjacent like
     * "🤪🥺😢") into individual emoji clusters while keeping ZWJ sequences, variation selectors
     * (U+FE0F), keycap marks (U+20E3), and skin-tone modifiers intact across all Android/ICU versions.
     */
    public static List<String> parseEmojiList(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return Collections.emptyList();
        }

        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(trimmed);
        List<String> rawClusters = new ArrayList<String>();
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            rawClusters.add(trimmed.substring(start, end));
        }

        // Stitch ZWJ/VS16/skin-tone/keycap sequences that older ICU versions may split.
        List<String> stitched = new ArrayList<String>();
        for (String cluster : rawClusters) {
            if (isSeparatorCluster(cluster)) {
                stitched.add(""); // explicit separator boundary
                continue;
            }
            if (!stitched.isEmpty()) {
                String prev = stitched.get(stitched.size() - 1);
                if (!prev.isEmpty() && shouldJoinClusters(prev, cluster)) {
                    stitched.set(stitched.size() - 1, prev + cluster);
                    continue;
                }
            }
            stitched.add(cluster);
        }

        List<String> result = new ArrayList<String>();
        for (String item : stitched) {
            String clean = item.trim();
            if (!clean.isEmpty()) {
                result.add(clean);
            }
        }
        return result;
    }

    private static boolean isSeparatorCluster(String cluster) {
        if (cluster == null || cluster.isEmpty()) {
            return true;
        }
        for (int i = 0; i < cluster.length(); i++) {
            char c = cluster.charAt(i);
            if (!Character.isWhitespace(c) && c != ',' && c != ';' && c != '\u3001') {
                return false;
            }
        }
        return true;
    }

    private static boolean shouldJoinClusters(String prev, String next) {
        if (prev.endsWith("\u200D")) {
            return true;
        }
        if (next.startsWith("\u200D")) {
            return true;
        }
        int firstCp = next.codePointAt(0);
        if (firstCp == 0xFE0F || firstCp == 0xFE0E || firstCp == 0x20E3) {
            return true;
        }
        // Fitzpatrick skin-tone modifiers U+1F3FB..U+1F3FF
        if (firstCp >= 0x1F3FB && firstCp <= 0x1F3FF) {
            return true;
        }
        // Tag characters for subdivision flags U+E0020..U+E007F
        return firstCp >= 0xE0020 && firstCp <= 0xE007F;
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
        Snapshot current = snapshot(context);
        List<String> existingVariants = current.rawMappingForKey(key).variants;
        setKeyMapping(context, key, rawEmoji,
                rawEmoji == null || rawEmoji.trim().isEmpty()
                        ? Collections.emptyList()
                        : existingVariants);
    }

    public static void setKeyMapping(Context context, String key, String rawBase,
            String rawVariantsText) {
        setKeyMapping(context, key, rawBase, parseEmojiList(rawVariantsText));
    }

    public static void setKeyMapping(Context context, String key, String rawBase,
            List<String> rawVariants) {
        String normalizedKey = normalizeSupportedKey(key);
        if (normalizedKey == null) {
            return;
        }
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return;
        }
        KeyMapping mapping = new KeyMapping(rawBase, rawVariants);
        prefs.edit()
                .putString(KEY_PREFIX + normalizedKey, mapping.base)
                .putString(VARIANTS_PREFIX + normalizedKey, mapping.formattedVariants())
                .apply();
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
            editor.remove(VARIANTS_PREFIX + key);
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
            editor.putString(VARIANTS_PREFIX + key, "");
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
        Map<String, KeyMapping> mappings = new LinkedHashMap<String, KeyMapping>(ALL_KEYS.length);
        for (String key : ALL_KEYS) {
            KeyMapping def = DEFAULT_MAPPINGS.get(key);
            String basePrefKey = KEY_PREFIX + key;
            String variantsPrefKey = VARIANTS_PREFIX + key;
            String base = prefs.contains(basePrefKey)
                    ? prefs.getString(basePrefKey, "")
                    : (def != null ? def.base : "");
            List<String> variants;
            if (prefs.contains(variantsPrefKey)) {
                variants = parseEmojiList(prefs.getString(variantsPrefKey, ""));
            } else if (prefs.contains(basePrefKey) && (base == null || base.trim().isEmpty())) {
                variants = Collections.emptyList();
            } else {
                variants = def != null ? def.variants : Collections.emptyList();
            }
            mappings.put(key, new KeyMapping(base, variants));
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

    private static KeyMapping mapping(String base, String... variants) {
        return new KeyMapping(base, Arrays.asList(variants));
    }

    private static Map<String, KeyMapping> buildDefaultMappings() {
        Map<String, KeyMapping> map = new LinkedHashMap<String, KeyMapping>(16);
        // Row 2: A S D F G H J K L
        map.put("a", mapping("\uD83D\uDE2D", "\uD83E\uDD2A", "\uD83E\uDD7A", "\uD83D\uDE22"));
        map.put("s", mapping("\uD83E\uDEE1", "\uD83D\uDE0E", "\u270C\uFE0F", "\uD83E\uDD13"));
        map.put("d", mapping("\uD83D\uDE02", "\uD83E\uDD23", "\uD83D\uDE06", "\uD83D\uDE05"));
        map.put("f", mapping("\uD83D\uDD25", "\uD83D\uDC4F", "\uD83D\uDE4C", "\uD83D\uDE40"));
        map.put("g", mapping("\uD83E\uDD40", "\uD83D\uDC94", "\uD83D\uDE14", "\uD83E\uDD27"));
        map.put("h", mapping("\u2764\uFE0F", "\uD83D\uDC9A", "\uD83D\uDC9B", "\uD83D\uDC95", "\uD83D\uDC97"));
        map.put("j", mapping("\uD83D\uDE0D", "\uD83D\uDE0A", "\uD83E\uDD70", "\uD83D\uDC4C"));
        map.put("k", mapping("\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDE42\u200D\u2195\uFE0F", "\uD83D\uDD95"));
        map.put("l", mapping("\uD83D\uDC40", "\uD83E\uDD28", "\uD83E\uDD14", "\uD83D\uDE33"));
        // Row 3: Z X C V B N M
        map.put("z", mapping("\uD83E\uDD71", "\uD83D\uDE34", "\uD83D\uDE2E\u200D\uD83D\uDCA8"));
        map.put("x", mapping("\uD83D\uDC8B", "\uD83E\uDEE6", "\uD83D\uDE18"));
        map.put("c", mapping("\uD83D\uDE0C", "\uD83D\uDE42\u200D\u2195\uFE0F", "\uD83D\uDE42\u200D\u2194\uFE0F", "\uD83E\uDD17"));
        map.put("v", mapping("\uD83D\uDE43", "\uD83E\uDEE0", "\uD83D\uDE0F", "\uD83E\uDD2B"));
        map.put("b", mapping("\uD83E\uDEE3", "\uD83D\uDE48", "\uD83E\uDD2D", "\uD83D\uDE36\u200D\uD83C\uDF2B\uFE0F"));
        map.put("n", mapping("\uD83D\uDE4F", "\uD83D\uDE45\u200D\u2642\uFE0F"));
        map.put("m", mapping("\uD83D\uDE44", "\uD83D\uDE12", "\uD83D\uDE11", "\uD83D\uDE24"));
        return Collections.unmodifiableMap(map);
    }
}
