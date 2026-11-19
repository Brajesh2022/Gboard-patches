package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Curated native monochrome vector icons bundled by GboardCustomAiWriterResourcePatch. */
public final class CustomAiIconCatalog {
    public static final String ICON_SPARKLE = "sparkle";
    public static final String ICON_SPELLCHECK = "spellcheck";
    public static final String ICON_GRAMMAR = "grammar";
    public static final String ICON_REWRITE = "rewrite";
    public static final String ICON_CONCISE = "concise";
    public static final String ICON_FORMAL = "formal";
    public static final String ICON_TRANSLATE = "translate";
    public static final String ICON_TONE = "tone";
    public static final String ICON_BOLT = "bolt";
    public static final String ICON_CHECK = "check";
    public static final String ICON_VOCABULARY = "vocabulary";

    public static final class Entry {
        public final String key;
        public final String drawableName;
        public final String shortLabel;
        public final String displayName;
        public final boolean letter;

        Entry(String key, String drawableName, String shortLabel,
                String displayName, boolean letter) {
            this.key = key;
            this.drawableName = drawableName;
            this.shortLabel = shortLabel;
            this.displayName = displayName;
            this.letter = letter;
        }
    }

    private static final List<Entry> ALL_ENTRIES;
    private static final Map<String, Entry> BY_KEY;

    static {
        List<Entry> entries = new ArrayList<Entry>();
        entries.add(new Entry(ICON_SPARKLE, "ic_gboard_ai_sparkle", "✦", "Sparkle", false));
        entries.add(new Entry(ICON_SPELLCHECK, "ic_gboard_ai_spellcheck", "ABC", "Spellcheck", false));
        entries.add(new Entry(ICON_GRAMMAR, "ic_gboard_ai_grammar", "≡", "Lines", false));
        entries.add(new Entry(ICON_REWRITE, "ic_gboard_ai_rewrite", "✎", "Edit", false));
        entries.add(new Entry(ICON_CONCISE, "ic_gboard_ai_concise", "＝", "Short", false));
        entries.add(new Entry(ICON_FORMAL, "ic_gboard_ai_formal", "F·", "Formal", false));
        entries.add(new Entry(ICON_TRANSLATE, "ic_gboard_ai_translate", "文", "Translate", false));
        entries.add(new Entry(ICON_TONE, "ic_gboard_ai_tone", "≡", "Tone", false));
        entries.add(new Entry(ICON_BOLT, "ic_gboard_ai_bolt", "⚡", "Quick", false));
        entries.add(new Entry(ICON_CHECK, "ic_gboard_ai_check", "✓", "Check", false));
        entries.add(new Entry(ICON_VOCABULARY, "ic_gboard_ai_vocabulary", "Aa", "Vocabulary", false));
        for (char c = 'a'; c <= 'z'; c++) {
            String upper = String.valueOf(Character.toUpperCase(c));
            String key = "letter_" + c;
            entries.add(new Entry(key, "ic_gboard_ai_letter_" + c, upper, upper, true));
        }
        ALL_ENTRIES = Collections.unmodifiableList(entries);
        Map<String, Entry> map = new LinkedHashMap<String, Entry>();
        for (Entry entry : entries) {
            map.put(entry.key, entry);
        }
        BY_KEY = Collections.unmodifiableMap(map);
    }

    private CustomAiIconCatalog() {
    }

    public static List<Entry> all() {
        return ALL_ENTRIES;
    }

    public static String normalizeKey(String key) {
        if (key == null) {
            return ICON_SPARKLE;
        }
        String trimmed = key.trim().toLowerCase(Locale.ROOT);
        if (BY_KEY.containsKey(trimmed)) {
            return trimmed;
        }
        if (trimmed.length() == 1 && trimmed.charAt(0) >= 'a' && trimmed.charAt(0) <= 'z') {
            return "letter_" + trimmed;
        }
        return ICON_SPARKLE;
    }

    public static Entry resolve(String key) {
        Entry entry = BY_KEY.get(normalizeKey(key));
        return entry != null ? entry : BY_KEY.get(ICON_SPARKLE);
    }

    public static String letterKey(char letter) {
        char lower = Character.toLowerCase(letter);
        if (lower >= 'a' && lower <= 'z') {
            return "letter_" + lower;
        }
        return ICON_SPARKLE;
    }

    @SuppressLint("DiscouragedApi")
    public static int resolveDrawableId(Context context, String iconKey) {
        if (context == null) {
            return 0;
        }
        try {
            Resources resources = context.getResources();
            String packageName = context.getPackageName();
            Entry entry = resolve(iconKey);
            int id = resources.getIdentifier(entry.drawableName, "drawable", packageName);
            if (id != 0 && "drawable".equals(resources.getResourceTypeName(id))) {
                return id;
            }
            if (!ICON_SPARKLE.equals(entry.key)) {
                int fallback = resources.getIdentifier(
                        resolve(ICON_SPARKLE).drawableName, "drawable", packageName);
                if (fallback != 0 && "drawable".equals(resources.getResourceTypeName(fallback))) {
                    return fallback;
                }
            }
        } catch (Throwable ignored) {
            return 0;
        }
        return 0;
    }
}
