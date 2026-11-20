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
    public static final String KEY_PROVIDER = "pref_custom_ai_writer_provider";
    public static final String KEY_CUSTOM_BASE_URL = "pref_custom_ai_writer_custom_base_url";
    /** Legacy v1 Gemini model key kept for seamless backward-compatible reads. */
    public static final String KEY_MODEL = "pref_custom_ai_writer_model";
    public static final String KEY_MODEL_PREFIX = "pref_custom_ai_writer_model_";
    public static final String KEY_SHOW_COLLECTIVE_BUTTON =
            "pref_custom_ai_writer_show_collective_button";
    public static final String KEY_SHOW_VOCABULARY_BUTTON =
            "pref_custom_ai_writer_show_vocabulary_button";
    public static final String KEY_VOCABULARY_PROMPT =
            "pref_custom_ai_writer_vocabulary_prompt";
    public static final String KEY_NO_CHANGE_FEEDBACK =
            "pref_custom_ai_writer_no_change_feedback";
    public static final String KEY_SHOW_UNDO_CHIP = "pref_custom_ai_writer_show_undo_chip";
    public static final String KEY_HIGHLIGHT_DIFFS = "pref_custom_ai_writer_highlight_diffs";
    public static final String KEY_THINKING_MODE = "pref_custom_ai_writer_thinking_mode";
    public static final String KEY_PROMPTS_JSON = "pref_custom_ai_writer_prompts_json";
    /** Legacy v1 Gemini API key kept for seamless backward-compatible reads. */
    public static final String KEY_API_KEY = "pref_custom_ai_writer_gemini_api_key";
    public static final String KEY_API_KEY_PREFIX = "pref_custom_ai_writer_api_key_";

    public static final String DEFAULT_MODEL = "gemini-2.5-flash-lite";
    public static final List<String> PRESET_MODELS = AiProviderCatalog.resolve(
            AiProviderCatalog.PROVIDER_GEMINI).presetModels;

    public static final String FEEDBACK_SUBTLE_PILL = "subtle_pill";
    public static final String FEEDBACK_SILENT = "silent";

    public static final String THINKING_OFF = "off";
    public static final String THINKING_AUTO = "auto";

    public static final int MAX_PROMPTS = 24;

    public static final String DEFAULT_VOCABULARY_PROMPT =
            "You are an intelligent multilingual vocabulary assistant inside a mobile keyboard. "
            + "Understand the user's intent regardless of language (English, Hindi, Hinglish, "
            + "Chinese, or any mixed language):\n"
            + "- If the user enters a word or phrase in another language (such as Hindi, Hinglish, "
            + "or Chinese), suggest the best natural English words or short phrases matching that "
            + "exact meaning and nuance.\n"
            + "- If the user describes a concept, feeling, or situation in any language, suggest "
            + "the exact word(s) they are looking for.\n"
            + "- If the user enters an English word, suggest better, clearer, or more expressive "
            + "synonyms and nuanced alternatives (do not just repeat the exact input word).\n"
            + "- If the user explicitly asks for words in a specific target language, respond in "
            + "that language.\n"
            + "Suggest 1 to 6 applicable words ranked best-first (just 1 if only one exact word "
            + "fits). Include a concise 1-line description only when nuance helps distinguish the "
            + "word; otherwise leave description empty.";

    public static final class Snapshot {
        public final boolean enabled;
        public final String providerId;
        public final AiProviderCatalog.ProviderSpec providerSpec;
        public final String customBaseUrl;
        public final String effectiveBaseUrl;
        public final String apiKey;
        public final String model;
        public final boolean showCollectiveButton;
        public final boolean showVocabularyButton;
        public final String vocabularyPrompt;
        public final String noChangeFeedbackMode;
        public final boolean showUndoChip;
        public final boolean highlightDiffs;
        public final String thinkingMode;
        public final List<CustomAiPrompt> prompts;

        Snapshot(
                boolean enabled,
                String providerId,
                String customBaseUrl,
                String apiKey,
                String model,
                boolean showCollectiveButton,
                boolean showVocabularyButton,
                String vocabularyPrompt,
                String noChangeFeedbackMode,
                boolean showUndoChip,
                boolean highlightDiffs,
                String thinkingMode,
                List<CustomAiPrompt> prompts) {
            this.enabled = enabled;
            this.providerSpec = AiProviderCatalog.resolve(providerId);
            this.providerId = this.providerSpec.id;
            this.customBaseUrl = AiProviderCatalog.normalizeBaseUrl(customBaseUrl);
            this.effectiveBaseUrl = this.providerSpec.isCustom()
                    ? this.customBaseUrl
                    : this.providerSpec.defaultBaseUrl;
            this.apiKey = apiKey == null ? "" : apiKey.trim();
            this.model = normalizeModel(model, this.providerSpec.defaultModel);
            this.showCollectiveButton = showCollectiveButton;
            this.showVocabularyButton = showVocabularyButton;
            this.vocabularyPrompt = normalizeVocabularyPrompt(vocabularyPrompt);
            this.noChangeFeedbackMode = normalizeFeedbackMode(noChangeFeedbackMode);
            this.showUndoChip = showUndoChip;
            this.highlightDiffs = highlightDiffs;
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
        String rawProvider = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE,
                prefs -> prefs.getString(KEY_PROVIDER, AiProviderCatalog.PROVIDER_GEMINI),
                AiProviderCatalog.PROVIDER_GEMINI);
        AiProviderCatalog.ProviderSpec spec = AiProviderCatalog.resolve(rawProvider);
        String customBaseUrl = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_CUSTOM_BASE_URL, ""), "");
        String model = readModelForProvider(context, spec);
        String apiKey = readApiKeyForProvider(context, spec.id);
        boolean collective = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_SHOW_COLLECTIVE_BUTTON, true),
                true);
        boolean vocabulary = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_SHOW_VOCABULARY_BUTTON, true),
                true);
        String vocabularyPrompt = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE,
                prefs -> prefs.getString(KEY_VOCABULARY_PROMPT, DEFAULT_VOCABULARY_PROMPT),
                DEFAULT_VOCABULARY_PROMPT);
        String feedback = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE,
                prefs -> prefs.getString(KEY_NO_CHANGE_FEEDBACK, FEEDBACK_SUBTLE_PILL),
                FEEDBACK_SUBTLE_PILL);
        boolean undo = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_SHOW_UNDO_CHIP, true), true);
        boolean highlightDiffs = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getBoolean(KEY_HIGHLIGHT_DIFFS, true), true);
        String thinking = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_THINKING_MODE, THINKING_OFF),
                THINKING_OFF);
        String promptsJson = GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE, prefs -> prefs.getString(KEY_PROMPTS_JSON, null), null);
        List<CustomAiPrompt> prompts = parsePromptsOrDefault(promptsJson);
        return new Snapshot(
                enabled, spec.id, customBaseUrl, apiKey, model,
                collective, vocabulary, vocabularyPrompt, feedback, undo, highlightDiffs,
                thinking, prompts);
    }

    public static String apiKeyPrefKey(String providerId) {
        String normalized = AiProviderCatalog.normalizeProviderId(providerId);
        return AiProviderCatalog.PROVIDER_GEMINI.equals(normalized)
                ? KEY_API_KEY
                : KEY_API_KEY_PREFIX + normalized;
    }

    public static String modelPrefKey(String providerId) {
        String normalized = AiProviderCatalog.normalizeProviderId(providerId);
        return AiProviderCatalog.PROVIDER_GEMINI.equals(normalized)
                ? KEY_MODEL
                : KEY_MODEL_PREFIX + normalized;
    }

    private static String readApiKeyForProvider(Context context, String providerId) {
        final String keyName = apiKeyPrefKey(providerId);
        return GboardPatchesSettings.readRuntimeSetting(
                context, SECRETS_PREF_FILE, prefs -> prefs.getString(keyName, ""), "");
    }

    private static String readModelForProvider(Context context,
            AiProviderCatalog.ProviderSpec spec) {
        final String keyName = modelPrefKey(spec.id);
        return GboardPatchesSettings.readRuntimeSetting(
                context, PREF_FILE,
                prefs -> prefs.getString(keyName, spec.defaultModel),
                spec.defaultModel);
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
        return normalizeModel(raw, DEFAULT_MODEL);
    }

    public static String normalizeModel(String raw, String fallback) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("models/")) {
            trimmed = trimmed.substring("models/".length());
        }
        if (trimmed.isEmpty()) {
            return fallback == null || fallback.isEmpty() ? DEFAULT_MODEL : fallback;
        }
        // Keep safe model ID characters including provider slashes & :free tags (NVIDIA/OpenRouter).
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < trimmed.length() && safe.length() < 128; i++) {
            char ch = trimmed.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '_' || ch == '.' || ch == '/' || ch == ':') {
                safe.append(ch);
            }
        }
        if (safe.length() == 0) {
            return fallback == null || fallback.isEmpty() ? DEFAULT_MODEL : fallback;
        }
        return safe.toString();
    }

    public static String normalizeFeedbackMode(String mode) {
        return FEEDBACK_SILENT.equals(mode) ? FEEDBACK_SILENT : FEEDBACK_SUBTLE_PILL;
    }

    public static String normalizeThinkingMode(String mode) {
        return THINKING_AUTO.equals(mode) ? THINKING_AUTO : THINKING_OFF;
    }

    public static String normalizeVocabularyPrompt(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.isEmpty() ? DEFAULT_VOCABULARY_PROMPT : trimmed;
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
    public static boolean setProvider(Context context, String providerId) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit()
                .putString(KEY_PROVIDER, AiProviderCatalog.normalizeProviderId(providerId))
                .commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setCustomBaseUrl(Context context, String baseUrl) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit()
                .putString(KEY_CUSTOM_BASE_URL, AiProviderCatalog.normalizeBaseUrl(baseUrl))
                .commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setApiKey(Context context, String apiKey) {
        return setApiKey(context, AiProviderCatalog.PROVIDER_GEMINI, apiKey);
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setApiKey(Context context, String providerId, String apiKey) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(
                context, SECRETS_PREF_FILE);
        if (prefs == null) {
            return false;
        }
        String trimmed = apiKey == null ? "" : apiKey.trim();
        return prefs.edit().putString(apiKeyPrefKey(providerId), trimmed).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setModel(Context context, String model) {
        return setModel(context, AiProviderCatalog.PROVIDER_GEMINI, model);
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setModel(Context context, String providerId, String model) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        AiProviderCatalog.ProviderSpec spec = AiProviderCatalog.resolve(providerId);
        return prefs != null && prefs.edit()
                .putString(modelPrefKey(spec.id), normalizeModel(model, spec.defaultModel))
                .commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setShowCollectiveButton(Context context, boolean show) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putBoolean(KEY_SHOW_COLLECTIVE_BUTTON, show).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setShowVocabularyButton(Context context, boolean show) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putBoolean(KEY_SHOW_VOCABULARY_BUTTON, show).commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean setVocabularyPrompt(Context context, String prompt) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit()
                .putString(KEY_VOCABULARY_PROMPT, normalizeVocabularyPrompt(prompt))
                .commit();
    }

    @SuppressLint("ApplySharedPref")
    public static boolean resetVocabularyPromptToDefault(Context context) {
        return setVocabularyPrompt(context, DEFAULT_VOCABULARY_PROMPT);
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
    public static boolean setHighlightDiffs(Context context, boolean highlight) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit().putBoolean(KEY_HIGHLIGHT_DIFFS, highlight).commit();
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
