package dev.jason.gboardpatches.extension.customaiwriter;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** Immutable model for a single user-configurable AI writing tool prompt. */
public final class CustomAiPrompt {
    public static final int MIN_SUGGESTIONS = 1;
    public static final int MAX_SUGGESTIONS = 3;
    public static final int MAX_NAME_LENGTH = 32;
    public static final int MAX_PROMPT_LENGTH = 4000;

    public final String id;
    public final String name;
    public final String systemPrompt;
    public final String iconKey;
    public final boolean availableInToolbarMenu;
    public final boolean hideIfUnchanged;
    public final int maxSuggestions;

    public CustomAiPrompt(
            String id,
            String name,
            String systemPrompt,
            String iconKey,
            boolean availableInToolbarMenu,
            boolean hideIfUnchanged,
            int maxSuggestions) {
        this.id = sanitizeId(id, name);
        this.name = sanitizeName(name);
        this.systemPrompt = sanitizePrompt(systemPrompt);
        this.iconKey = CustomAiIconCatalog.normalizeKey(iconKey);
        this.availableInToolbarMenu = availableInToolbarMenu;
        this.hideIfUnchanged = hideIfUnchanged;
        this.maxSuggestions = clampSuggestions(maxSuggestions);
    }

    public String accessPointToken() {
        return "gboard_patches_ai_tool_" + id;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("id", id);
        object.put("name", name);
        object.put("systemPrompt", systemPrompt);
        object.put("iconKey", iconKey);
        object.put("availableInToolbarMenu", availableInToolbarMenu);
        object.put("hideIfUnchanged", hideIfUnchanged);
        object.put("maxSuggestions", maxSuggestions);
        return object;
    }

    public static CustomAiPrompt fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        String name = object.optString("name", "").trim();
        String prompt = object.optString("systemPrompt", "").trim();
        if (name.isEmpty() || prompt.isEmpty()) {
            return null;
        }
        String id = object.optString("id", "");
        String iconKey = object.optString("iconKey", CustomAiIconCatalog.ICON_SPARKLE);
        boolean toolbarMenu = object.optBoolean("availableInToolbarMenu", false);
        boolean hideIfUnchanged = object.optBoolean("hideIfUnchanged", false);
        int maxSuggestions = object.optInt("maxSuggestions", 1);
        return new CustomAiPrompt(
                id, name, prompt, iconKey, toolbarMenu, hideIfUnchanged, maxSuggestions);
    }

    public static String sanitizeId(String rawId, String fallbackName) {
        String candidate = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ROOT);
        String cleaned = cleanSlug(candidate);
        if (!cleaned.isEmpty()) {
            return cleaned;
        }
        String fromName = cleanSlug(
                fallbackName == null ? "" : fallbackName.trim().toLowerCase(Locale.ROOT));
        if (!fromName.isEmpty()) {
            return fromName;
        }
        return "tool_" + Long.toHexString(System.nanoTime());
    }

    private static String cleanSlug(String source) {
        StringBuilder builder = new StringBuilder();
        boolean previousUnderscore = false;
        for (int index = 0; index < source.length() && builder.length() < 36; index++) {
            char ch = source.charAt(index);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
                builder.append(ch);
                previousUnderscore = false;
            } else if (!previousUnderscore && builder.length() > 0) {
                builder.append('_');
                previousUnderscore = true;
            }
        }
        int length = builder.length();
        while (length > 0 && builder.charAt(length - 1) == '_') {
            length--;
        }
        return builder.substring(0, length);
    }

    private static String sanitizeName(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return "Untitled";
        }
        return trimmed.length() > MAX_NAME_LENGTH
                ? trimmed.substring(0, MAX_NAME_LENGTH) : trimmed;
    }

    private static String sanitizePrompt(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.length() > MAX_PROMPT_LENGTH
                ? trimmed.substring(0, MAX_PROMPT_LENGTH) : trimmed;
    }

    public static int clampSuggestions(int count) {
        if (count < MIN_SUGGESTIONS) {
            return MIN_SUGGESTIONS;
        }
        return Math.min(count, MAX_SUGGESTIONS);
    }
}
