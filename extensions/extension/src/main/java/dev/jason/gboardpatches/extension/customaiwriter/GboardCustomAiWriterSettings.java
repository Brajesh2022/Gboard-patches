package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/** Settings and prompt catalog store for Custom AI Writing Tools. */
public final class GboardCustomAiWriterSettings {
    public static final String PREF_FILE = "gboard_patches_custom_ai_writer";
    /** Physically separated from PREF_FILE so Backup & Restore never exports API keys. */
    public static final String SECRETS_PREF_FILE = "gboard_patches_custom_ai_writer_secrets";

    public static final String KEY_ENABLED = "pref_custom_ai_writer_enabled";
    public static final String KEY_MODEL = "pref_custom_ai_writer_model";
    public static final String KEY_SHOW_COLLECTIVE_BUTTON =
            "pref_custom_ai_writer_show_collective_button";
    public static final String KEY_NO_CHANGE_FEEDBACK =
            "pref_custom_ai_writer_no_change_feedback";
    public static final String KEY_SHOW_UNDO_CHIP = "pref_custom_ai_writer_show_undo_chip";
    public static final String KEY_THINKING_MODE = "pref_custom_ai_writer_thinking_mode";
    public static final String KEY_PROMPTS_JSON = "pref_custom_ai_writer_prompts_json";
    public static final String KEY_API_KEY = "pref_custom_ai_writer_gemini_api_key";

    public static final String DEFAULT_MODEL = "gemini-2.5-flash-lite";
    public static final List<String> PRESET_MODELS = Collections.unmodifiableList(Arrays.asList(
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.5-pro"));

    public static final String FEEDBACK_SUBTLE_PILL = "subtle_pill";
    public static final String FEEDBACK_SILENT = "silent";

    public static final String THINKING_OFF = "off";
    public static final String THINKING_AUTO = "auto";

    public static final int MAX_PROMPTS = 24;

    public static final class Snapshot {
        public final boolean enabled;
        public final String apiKey;
        public final String model;
        public final boolean showCollectiveButton;
        public final String noChangeFeedbackMode;
        public final boolean showUndoChip;
        public final String thinkingMode;
        public final List<CustomAiPrompt> prompts;

        Snapshot(
                boolean enabled,
                String apiKey,
                String model,
                boolean showCollectiveButton,
                String noChangeFeedbackMode,
                boolean showUndoChip,
                String thinkingMode,
                List<CustomAiPrompt> prompts) {
            this.enabled = enabled;
            this.apiKey = apiKey == null ? "" : apiKey.trim();
            this.model = normalizeModel(model);
            this.showCollectiveButton = showCollectiveButton;
            this.noChangeFeedbackMode = normalizeFeedbackMode(noChangeFeedbackMode);
            this.showUndoChip = showUndoChip;
            this.thinkingMode = normalizeThinkingMode(thinkingMode);
            this.prompts = Collections.unmodifiableList(new ArrayList<CustomAiPrompt>(prompts));
        }

        public CustomAiPrompt findPrompt(String id) {
            if (id == null || id.isEmpty()) {
                return null;
            }
            for (CustomAiPrompt prompt : prompts) {
                if (id.equals(prompt.id)) {
                    return prompt;
                }
            }
            return null;
        }

        public List<CustomAiPrompt> toolbarMenuPrompts() {
            List<CustomAiPrompt> result = new ArrayList<CustomAiPrompt>();
            for (CustomAiPrompt prompt : prompts) {
                if (prompt.availableInToolbarMenu) {
                    result.add(prompt);
                }
            }
            return result;
        }
    }

    private GboardCustomAiWriterSettings() {
    }

    public static List<CustomAiPrompt> defaultPrompts() {
        return Collections.unmodifiableList(Arrays.asList(
                new CustomAiPrompt(
                        "grammar",
                        "Grammar",
                        "Fix grammar, punctuation, and sentence clarity while keeping the exact meaning, natural tone, and original language. Do not rewrite phrasing that is already grammatically sound.",
                        CustomAiIconCatalog.letterKey('g'),
                        true,
                        true,
                        1),
                new CustomAiPrompt(
                        "spelling",
                        "Spelling",
                        "Fix spelling and typing mistakes only. Keep the exact wording, punctuation, style, and language unchanged. If there are no spelling errors, return changed=false.",
                        CustomAiIconCatalog.letterKey('s'),
                        true,
                        true,
                        1),
                new CustomAiPrompt(
                        "rewrite",
                        "Rewrite",
                        "Rewrite the text so it reads smoothly, naturally, and clearly while preserving the original meaning and language. Offer distinct helpful options.",
                        CustomAiIconCatalog.letterKey('r'),
                        false,
                        false,
                        2),
                new CustomAiPrompt(
                        "concise",
                        "Concise",
                        "Make the text shorter, clearer, and more direct without losing key information or changing the language.",
                        CustomAiIconCatalog.letterKey('c'),
                        false,
                        false,
                        1)));
    }

    public static Snapshot snapshot(Context context) {
        boolean enabled = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_ENABLED, true), true);
        String model = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_MODEL, DEFAULT_MODEL),
                DEFAULT_MODEL);
        boolean collective = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_SHOW_COLLECTIVE_BUTTON, true),
                true);
        String feedback = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE,
                prefs -> prefs.getString(KEY_NO_CHANGE_FEEDBACK, FEEDBACK_SUBTLE_PILL),
                FEEDBACK_SUBTLE_PILL);
        boolean undo = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_SHOW_UNDO_CHIP, true), true);
        String thinking = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_THINKING_MODE, THINKING_OFF),
                THINKING_OFF);
        String promptsJson = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_PROMPTS_JSON, null), null);
        String apiKey = GboardPatchesSettings.readRuntimeSetting(
                context, SECRETS_PREF_FILE, prefs -> prefs.getString(KEY_API_KEY, ""), "");
        List<CustomAiPrompt> prompts = parsePromptsOrDefault(promptsJson);
        return new Snapshot(enabled, apiKey, model, collective, feedback, undo, thinking, prompts);
    }

    public static boolean isEnabled(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_ENABLED, true), false);
    }

    public static List<CustomAiPrompt> parsePromptsOrDefault(String json) {
        if (json == null || json.trim().isEmpty()) {
            return defaultPrompts();
        }
        try {
            JSONArray array = new JSONArray(json);
            List<CustomAiPrompt> parsed = new ArrayList<CustomAiPrompt>();
            Set<String> seenIds = new LinkedHashSet<String>();
            for (int index = 0; index < array.length() && parsed.size() < MAX_PROMPTS; index++) {
                JSONObject item = array.optJSONObject(index);
                CustomAiPrompt prompt = CustomAiPrompt.fromJson(item);
                if (prompt == null) {
                    continue;
                }
                String uniqueId = ensureUniqueId(prompt.id, seenIds);
                seenIds.add(uniqueId);
                if (!uniqueId.equals(prompt.id)) {
                    prompt = new CustomAiPrompt(
                            uniqueId, prompt.name, prompt.systemPrompt, prompt.iconKey,
                            prompt.availableInToolbarMenu, prompt.hideIfUnchanged,
                            prompt.maxSuggestions);
                }
                parsed.add(prompt);
            }
            return parsed.isEmpty() ? defaultPrompts() : Collections.unmodifiableList(parsed);
        } catch (Throwable ignored) {
            return defaultPrompts();
        }
    }

    public static String serializePrompts(List<CustomAiPrompt> prompts) {
        JSONArray array = new JSONArray();
        if (prompts != null) {
            Set<String> seenIds = new LinkedHashSet<String>();
            for (CustomAiPrompt prompt : prompts) {
                if (prompt == null || array.length() >= MAX_PROMPTS) {
                    continue;
                }
                String uniqueId = ensureUniqueId(prompt.id, seenIds);
                seenIds.add(uniqueId);
                CustomAiPrompt normalized = uniqueId.equals(prompt.id)
                        ? prompt
                        : new CustomAiPrompt(
                                uniqueId, prompt.name, prompt.systemPrompt, prompt.iconKey,
                                prompt.availableInToolbarMenu, prompt.hideIfUnchanged,
                                prompt.maxSuggestions);
                try {
                    array.put(normalized.toJson());
                } catch (Throwable ignored) {
                    // Skip malformed item cleanly.
                }
            }
        }
        return array.toString();
    }

    public static String maskApiKey(String apiKey) {
        String trimmed = apiKey == null ? "" : apiKey.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.length() <= 8) {
            return "••••" + trimmed.substring(Math.max(0, trimmed.length() - 2));
        }
        return trimmed.substring(0, 4) + "••••" + trimmed.substring(trimmed.length() - 4);
    }

    public static String normalizeModel(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("models/")) {
            trimmed = trimmed.substring("models/".length());
        }
        if (trimmed.isEmpty()) {
            return DEFAULT_MODEL;
        }
        // Keep only safe URL path segment characters for model IDs.
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < trimmed.length() && safe.length() < 96; i++) {
            char ch = trimmed.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.') {
                safe.append(ch);
            }
        }
        return safe.length() == 0 ? DEFAULT_MODEL : safe.toString();
    }

    public static String normalizeFeedbackMode(String mode) {
        return FEEDBACK_SILENT.equals(mode) ? FEEDBACK_SILENT : FEEDBACK_SUBTLE_PILL;
    }

    public static String normalizeThinkingMode(String mode) {
        return THINKING_AUTO.equals(mode) ? THINKING_AUTO : THINKING_OFF;
    }

    private static String ensureUniqueId(String baseId, Set<String> seen) {
        if (!seen.contains(baseId)) {
            return baseId;
        }
        int suffix = 2;
        while (seen.contains(baseId + "_" + suffix)) {
            suffix++;
        }
        return baseId + "_" + suffix;
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit().putBoolean(KEY_ENABLED, enabled).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setApiKey(Context context, String apiKey) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(
                context, SECRETS_PREF_FILE);
        if (prefs == null) {
            return false;
        }
        String trimmed = apiKey == null ? "" : apiKey.trim();
        return prefs.edit().putString(KEY_API_KEY, trimmed).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setModel(Context context, String model) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit().putString(KEY_MODEL, normalizeModel(model)).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setShowCollectiveButton(Context context, boolean show) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putBoolean(KEY_SHOW_COLLECTIVE_BUTTON, show).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setNoChangeFeedbackMode(Context context, String mode) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit()
                .putString(KEY_NO_CHANGE_FEEDBACK, normalizeFeedbackMode(mode)).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setShowUndoChip(Context context, boolean show) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit().putBoolean(KEY_SHOW_UNDO_CHIP, show).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setThinkingMode(Context context, String mode) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putString(KEY_THINKING_MODE, normalizeThinkingMode(mode)).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean savePrompts(Context context, List<CustomAiPrompt> prompts) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putString(KEY_PROMPTS_JSON, serializePrompts(prompts)).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean resetPromptsToDefaults(Context context) {
        return savePrompts(context, defaultPrompts());
    }
}
