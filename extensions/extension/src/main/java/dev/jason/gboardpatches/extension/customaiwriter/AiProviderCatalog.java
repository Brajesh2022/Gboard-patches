package dev.jason.gboardpatches.extension.customaiwriter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Curated catalog of built-in AI providers (free-tier-friendly + mainstream + custom OpenAI). */
public final class AiProviderCatalog {
    public static final String PROVIDER_GEMINI = "gemini";
    public static final String PROVIDER_NVIDIA = "nvidia";
    public static final String PROVIDER_GROQ = "groq";
    public static final String PROVIDER_OPENROUTER = "openrouter";
    public static final String PROVIDER_CEREBRAS = "cerebras";
    public static final String PROVIDER_MISTRAL = "mistral";
    public static final String PROVIDER_SAMBANOVA = "sambanova";
    public static final String PROVIDER_GITHUB = "github";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_CUSTOM = "custom";

    public enum Protocol {
        GEMINI_NATIVE,
        OPENAI_COMPAT
    }

    public static final class ProviderSpec {
        public final String id;
        public final String displayName;
        public final Protocol protocol;
        public final String defaultBaseUrl;
        public final String apiKeyHint;
        public final boolean requiresApiKey;
        public final boolean supportsModelFetch;
        public final String defaultModel;
        public final List<String> presetModels;

        ProviderSpec(
                String id,
                String displayName,
                Protocol protocol,
                String defaultBaseUrl,
                String apiKeyHint,
                boolean requiresApiKey,
                boolean supportsModelFetch,
                String defaultModel,
                List<String> presetModels) {
            this.id = id;
            this.displayName = displayName;
            this.protocol = protocol;
            this.defaultBaseUrl = defaultBaseUrl;
            this.apiKeyHint = apiKeyHint;
            this.requiresApiKey = requiresApiKey;
            this.supportsModelFetch = supportsModelFetch;
            this.defaultModel = defaultModel;
            this.presetModels = Collections.unmodifiableList(
                    new ArrayList<String>(presetModels));
        }

        public boolean isCustom() {
            return PROVIDER_CUSTOM.equals(id);
        }

        public boolean isGemini() {
            return protocol == Protocol.GEMINI_NATIVE;
        }
    }

    private static final List<ProviderSpec> ALL;
    private static final Map<String, ProviderSpec> BY_ID;

    static {
        List<ProviderSpec> list = new ArrayList<ProviderSpec>();
        list.add(new ProviderSpec(
                PROVIDER_GEMINI,
                "Google Gemini",
                Protocol.GEMINI_NATIVE,
                "https://generativelanguage.googleapis.com/v1beta",
                "AIza…",
                true,
                true,
                "gemini-2.5-flash-lite",
                Arrays.asList(
                        "gemini-2.5-flash-lite",
                        "gemini-2.5-flash",
                        "gemini-2.5-pro")));
        list.add(new ProviderSpec(
                PROVIDER_NVIDIA,
                "NVIDIA NIM",
                Protocol.OPENAI_COMPAT,
                "https://integrate.api.nvidia.com/v1",
                "nvapi-…",
                true,
                true,
                "meta/llama-3.3-70b-instruct",
                Arrays.asList(
                        "meta/llama-3.3-70b-instruct",
                        "nvidia/llama-3.1-nemotron-70b-instruct",
                        "mistralai/mistral-small-3.1-24b-instruct-2503",
                        "google/gemma-3-27b-it")));
        list.add(new ProviderSpec(
                PROVIDER_GROQ,
                "Groq",
                Protocol.OPENAI_COMPAT,
                "https://api.groq.com/openai/v1",
                "gsk_…",
                true,
                true,
                "llama-3.3-70b-versatile",
                Arrays.asList(
                        "llama-3.3-70b-versatile",
                        "llama-3.1-8b-instant",
                        "openai/gpt-oss-120b")));
        list.add(new ProviderSpec(
                PROVIDER_OPENROUTER,
                "OpenRouter",
                Protocol.OPENAI_COMPAT,
                "https://openrouter.ai/api/v1",
                "sk-or-…",
                true,
                true,
                "meta-llama/llama-3.3-70b-instruct:free",
                Arrays.asList(
                        "meta-llama/llama-3.3-70b-instruct:free",
                        "google/gemma-3-27b-it:free",
                        "mistralai/mistral-small-3.1-24b-instruct:free")));
        list.add(new ProviderSpec(
                PROVIDER_CEREBRAS,
                "Cerebras",
                Protocol.OPENAI_COMPAT,
                "https://api.cerebras.ai/v1",
                "csk-…",
                true,
                true,
                "llama-3.3-70b",
                Arrays.asList(
                        "llama-3.3-70b",
                        "llama3.1-8b",
                        "gpt-oss-120b")));
        list.add(new ProviderSpec(
                PROVIDER_MISTRAL,
                "Mistral AI",
                Protocol.OPENAI_COMPAT,
                "https://api.mistral.ai/v1",
                "API key…",
                true,
                true,
                "mistral-small-latest",
                Arrays.asList(
                        "mistral-small-latest",
                        "open-mistral-nemo",
                        "mistral-medium-latest")));
        list.add(new ProviderSpec(
                PROVIDER_SAMBANOVA,
                "SambaNova",
                Protocol.OPENAI_COMPAT,
                "https://api.sambanova.ai/v1",
                "API key…",
                true,
                true,
                "Meta-Llama-3.3-70B-Instruct",
                Arrays.asList(
                        "Meta-Llama-3.3-70B-Instruct",
                        "Meta-Llama-3.1-8B-Instruct")));
        list.add(new ProviderSpec(
                PROVIDER_GITHUB,
                "GitHub Models",
                Protocol.OPENAI_COMPAT,
                "https://models.github.ai/inference",
                "github_pat_…",
                true,
                false,
                "openai/gpt-4o-mini",
                Arrays.asList(
                        "openai/gpt-4o-mini",
                        "openai/gpt-4o",
                        "meta/llama-3.3-70b-instruct")));
        list.add(new ProviderSpec(
                PROVIDER_OPENAI,
                "OpenAI",
                Protocol.OPENAI_COMPAT,
                "https://api.openai.com/v1",
                "sk-…",
                true,
                true,
                "gpt-4.1-nano",
                Arrays.asList(
                        "gpt-4.1-nano",
                        "gpt-4.1-mini",
                        "gpt-4o-mini")));
        list.add(new ProviderSpec(
                PROVIDER_CUSTOM,
                "Custom (OpenAI-compatible)",
                Protocol.OPENAI_COMPAT,
                "",
                "Optional API key…",
                false,
                true,
                "gpt-4o-mini",
                Collections.<String>emptyList()));

        ALL = Collections.unmodifiableList(list);
        Map<String, ProviderSpec> map = new LinkedHashMap<String, ProviderSpec>();
        for (ProviderSpec spec : list) {
            map.put(spec.id, spec);
        }
        BY_ID = Collections.unmodifiableMap(map);
    }

    private AiProviderCatalog() {
    }

    public static List<ProviderSpec> all() {
        return ALL;
    }

    public static String normalizeProviderId(String raw) {
        if (raw == null) {
            return PROVIDER_GEMINI;
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        return BY_ID.containsKey(key) ? key : PROVIDER_GEMINI;
    }

    public static ProviderSpec resolve(String providerId) {
        ProviderSpec spec = BY_ID.get(normalizeProviderId(providerId));
        return spec != null ? spec : BY_ID.get(PROVIDER_GEMINI);
    }

    /**
     * Normalizes an OpenAI-compatible base URL: strips trailing slashes and accidental
     * {@code /chat/completions} or {@code /models} suffixes so users can paste either form.
     */
    public static String normalizeBaseUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.endsWith("/chat/completions")) {
            trimmed = trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        } else if (lower.endsWith("/models")) {
            trimmed = trimmed.substring(0, trimmed.length() - "/models".length());
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        String check = trimmed.toLowerCase(Locale.ROOT);
        if (!check.startsWith("http://") && !check.startsWith("https://")) {
            trimmed = "https://" + trimmed;
        }
        return trimmed;
    }
}
