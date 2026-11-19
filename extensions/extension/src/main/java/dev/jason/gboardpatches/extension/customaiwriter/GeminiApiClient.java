package dev.jason.gboardpatches.extension.customaiwriter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unified zero-dependency REST client supporting Google Gemini v1beta (native) and all
 * OpenAI-compatible providers (NVIDIA NIM, Groq, OpenRouter, Cerebras, Mistral, SambaNova,
 * GitHub Models, OpenAI, and Custom endpoints).
 */
public final class GeminiApiClient {
    private static final String GEMINI_BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta";
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 25_000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    public enum ErrorKind {
        NONE,
        MISSING_KEY,
        MISSING_URL,
        INVALID_KEY,
        RATE_LIMITED,
        OFFLINE,
        TIMEOUT,
        SAFETY_BLOCKED,
        CANCELLED,
        API_ERROR
    }

    public static final class GenerationResult {
        public final boolean success;
        public final boolean changed;
        public final List<String> suggestions;
        public final ErrorKind errorKind;
        public final String errorMessage;
        public final long latencyMs;

        private GenerationResult(
                boolean success,
                boolean changed,
                List<String> suggestions,
                ErrorKind errorKind,
                String errorMessage,
                long latencyMs) {
            this.success = success;
            this.changed = changed;
            this.suggestions = suggestions == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(suggestions);
            this.errorKind = errorKind;
            this.errorMessage = errorMessage == null ? "" : errorMessage;
            this.latencyMs = latencyMs;
        }

        public static GenerationResult ok(boolean changed, List<String> suggestions,
                long latencyMs) {
            return new GenerationResult(true, changed, suggestions, ErrorKind.NONE, "", latencyMs);
        }

        public static GenerationResult error(ErrorKind kind, String message, long latencyMs) {
            return new GenerationResult(
                    false, false, Collections.<String>emptyList(), kind, message, latencyMs);
        }
    }

    public static final class VocabularyItem {
        public final String word;
        public final String description;

        public VocabularyItem(String word, String description) {
            this.word = word == null ? "" : word.trim();
            this.description = description == null ? "" : description.trim();
        }

        public boolean hasDescription() {
            return !description.isEmpty();
        }
    }

    public static final class VocabularyResult {
        public final boolean success;
        public final List<VocabularyItem> items;
        public final ErrorKind errorKind;
        public final String errorMessage;
        public final long latencyMs;

        private VocabularyResult(
                boolean success,
                List<VocabularyItem> items,
                ErrorKind errorKind,
                String errorMessage,
                long latencyMs) {
            this.success = success;
            this.items = items == null
                    ? Collections.<VocabularyItem>emptyList()
                    : Collections.unmodifiableList(items);
            this.errorKind = errorKind;
            this.errorMessage = errorMessage == null ? "" : errorMessage;
            this.latencyMs = latencyMs;
        }

        public static VocabularyResult ok(List<VocabularyItem> items, long latencyMs) {
            return new VocabularyResult(true, items, ErrorKind.NONE, "", latencyMs);
        }

        public static VocabularyResult error(ErrorKind kind, String message, long latencyMs) {
            return new VocabularyResult(
                    false, Collections.<VocabularyItem>emptyList(), kind, message, latencyMs);
        }
    }

    public static final class ModelsResult {
        public final boolean success;
        public final List<String> models;
        public final ErrorKind errorKind;
        public final String errorMessage;

        ModelsResult(boolean success, List<String> models, ErrorKind errorKind,
                String errorMessage) {
            this.success = success;
            this.models = models == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(models);
            this.errorKind = errorKind;
            this.errorMessage = errorMessage == null ? "" : errorMessage;
        }
    }

    public static final class CancellationHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<HttpURLConnection> activeConnection =
                new AtomicReference<HttpURLConnection>(null);

        void bind(HttpURLConnection connection) {
            activeConnection.set(connection);
            if (cancelled.get() && connection != null) {
                safeDisconnect(connection);
            }
        }

        void clear() {
            activeConnection.set(null);
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        public void cancel() {
            cancelled.set(true);
            HttpURLConnection connection = activeConnection.getAndSet(null);
            if (connection != null) {
                safeDisconnect(connection);
            }
        }

        private static void safeDisconnect(HttpURLConnection connection) {
            try {
                connection.disconnect();
            } catch (Throwable ignored) {
                // Best-effort abort.
            }
        }
    }

    public interface Transport {
        HttpResponse postJson(String url, Map<String, String> headers, String body,
                CancellationHandle cancellation) throws IOException;

        HttpResponse get(String url, Map<String, String> headers,
                CancellationHandle cancellation) throws IOException;
    }

    public static final class HttpResponse {
        public final int statusCode;
        public final String body;

        public HttpResponse(int statusCode, String body) {
            this.statusCode = statusCode;
            this.body = body == null ? "" : body;
        }
    }

    private final Transport transport;

    public GeminiApiClient() {
        this(new UrlConnectionTransport());
    }

    public GeminiApiClient(Transport transport) {
        this.transport = transport;
    }

    /** Convenience overload targeting native Google Gemini. */
    public GenerationResult generate(
            String apiKey,
            String model,
            CustomAiPrompt prompt,
            String inputText,
            String thinkingMode,
            CancellationHandle cancellation) {
        AiProviderCatalog.ProviderSpec gemini =
                AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
        return generate(gemini, gemini.defaultBaseUrl, apiKey, model, prompt, inputText,
                thinkingMode, cancellation);
    }

    public GenerationResult generate(
            AiProviderCatalog.ProviderSpec provider,
            String baseUrl,
            String apiKey,
            String model,
            CustomAiPrompt prompt,
            String inputText,
            String thinkingMode,
            CancellationHandle cancellation) {
        long startNs = System.nanoTime();
        AiProviderCatalog.ProviderSpec spec = provider != null
                ? provider : AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (spec.requiresApiKey && trimmedKey.isEmpty()) {
            return GenerationResult.error(
                    ErrorKind.MISSING_KEY,
                    "Add " + spec.displayName + " API key in Settings",
                    0L);
        }
        String effectiveBase = AiProviderCatalog.normalizeBaseUrl(
                baseUrl == null || baseUrl.trim().isEmpty() ? spec.defaultBaseUrl : baseUrl);
        if (effectiveBase.isEmpty()) {
            return GenerationResult.error(
                    ErrorKind.MISSING_URL,
                    "Set custom endpoint URL in Settings",
                    0L);
        }
        String safeModel = GboardCustomAiWriterSettings.normalizeModel(model, spec.defaultModel);
        String text = inputText == null ? "" : inputText;
        if (text.trim().isEmpty()) {
            return GenerationResult.error(ErrorKind.API_ERROR, "No text to process", 0L);
        }
        if (cancellation != null && cancellation.isCancelled()) {
            return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", 0L);
        }

        try {
            if (spec.isGemini()) {
                return generateGeminiNative(
                        effectiveBase, trimmedKey, safeModel, prompt, text, thinkingMode,
                        cancellation, startNs);
            }
            return generateOpenAiCompat(
                    spec, effectiveBase, trimmedKey, safeModel, prompt, text,
                    cancellation, startNs);
        } catch (SocketTimeoutException timeout) {
            return GenerationResult.error(
                    ErrorKind.TIMEOUT, "Request timed out", elapsedMs(startNs));
        } catch (UnknownHostException offline) {
            return GenerationResult.error(
                    ErrorKind.OFFLINE, "No internet connection", elapsedMs(startNs));
        } catch (IOException io) {
            if (cancellation != null && cancellation.isCancelled()) {
                return GenerationResult.error(
                        ErrorKind.CANCELLED, "Cancelled", elapsedMs(startNs));
            }
            String message = io.getMessage();
            return GenerationResult.error(
                    ErrorKind.OFFLINE,
                    message == null || message.trim().isEmpty() ? "Network error" : message,
                    elapsedMs(startNs));
        } catch (Throwable failure) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR,
                    "Unexpected response error",
                    elapsedMs(startNs));
        }
    }

    private GenerationResult generateGeminiNative(
            String baseUrl,
            String apiKey,
            String safeModel,
            CustomAiPrompt prompt,
            String text,
            String thinkingMode,
            CancellationHandle cancellation,
            long startNs) throws IOException, JSONException {
        boolean includeThinkingBudget = shouldDisableThinking(safeModel, thinkingMode);
        String endpoint = (baseUrl.isEmpty() ? GEMINI_BASE_URL : baseUrl)
                + "/models/" + safeModel + ":generateContent";
        Map<String, String> headers = geminiHeaders(apiKey);

        String requestBody = buildGeneratePayload(prompt, text, includeThinkingBudget);
        HttpResponse response = transport.postJson(endpoint, headers, requestBody, cancellation);

        if (response.statusCode == 400 && includeThinkingBudget
                && response.body.toLowerCase(Locale.ROOT).contains("thinking")) {
            String fallbackBody = buildGeneratePayload(prompt, text, false);
            response = transport.postJson(endpoint, headers, fallbackBody, cancellation);
        }

        long latencyMs = elapsedMs(startNs);
        if (cancellation != null && cancellation.isCancelled()) {
            return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", latencyMs);
        }
        if (response.statusCode < 200 || response.statusCode >= 300) {
            return mapHttpError(response.statusCode, response.body, latencyMs);
        }
        return parseGenerateResponse(response.body, text, prompt, latencyMs);
    }

    private GenerationResult generateOpenAiCompat(
            AiProviderCatalog.ProviderSpec spec,
            String baseUrl,
            String apiKey,
            String safeModel,
            CustomAiPrompt prompt,
            String text,
            CancellationHandle cancellation,
            long startNs) throws IOException, JSONException {
        String endpoint = baseUrl + "/chat/completions";
        Map<String, String> headers = openAiHeaders(spec, apiKey);

        String requestBody = buildOpenAiPayload(safeModel, prompt, text, true);
        HttpResponse response = transport.postJson(endpoint, headers, requestBody, cancellation);

        // Many NVIDIA NIM / OpenRouter / local endpoints reject response_format with 400/422.
        if ((response.statusCode == 400 || response.statusCode == 422)
                && isResponseFormatRejection(response.body)) {
            String fallbackBody = buildOpenAiPayload(safeModel, prompt, text, false);
            response = transport.postJson(endpoint, headers, fallbackBody, cancellation);
        }

        long latencyMs = elapsedMs(startNs);
        if (cancellation != null && cancellation.isCancelled()) {
            return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", latencyMs);
        }
        if (response.statusCode < 200 || response.statusCode >= 300) {
            return mapHttpError(response.statusCode, response.body, latencyMs);
        }
        return parseOpenAiResponse(response.body, text, prompt, latencyMs);
    }

    private static final int MAX_VOCABULARY_ITEMS = 8;

    public VocabularyResult searchVocabulary(
            AiProviderCatalog.ProviderSpec provider,
            String baseUrl,
            String apiKey,
            String model,
            String customSystemPrompt,
            String query,
            String thinkingMode,
            CancellationHandle cancellation) {
        long startNs = System.nanoTime();
        AiProviderCatalog.ProviderSpec spec = provider != null
                ? provider : AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (spec.requiresApiKey && trimmedKey.isEmpty()) {
            return VocabularyResult.error(
                    ErrorKind.MISSING_KEY,
                    "Add " + spec.displayName + " API key in Settings",
                    0L);
        }
        String effectiveBase = AiProviderCatalog.normalizeBaseUrl(
                baseUrl == null || baseUrl.trim().isEmpty() ? spec.defaultBaseUrl : baseUrl);
        if (effectiveBase.isEmpty()) {
            return VocabularyResult.error(
                    ErrorKind.MISSING_URL,
                    "Set custom endpoint URL in Settings",
                    0L);
        }
        String safeModel = GboardCustomAiWriterSettings.normalizeModel(model, spec.defaultModel);
        String trimmedQuery = query == null ? "" : query.trim();
        if (trimmedQuery.isEmpty()) {
            return VocabularyResult.error(ErrorKind.API_ERROR, "Enter a word or description", 0L);
        }
        if (cancellation != null && cancellation.isCancelled()) {
            return VocabularyResult.error(ErrorKind.CANCELLED, "Cancelled", 0L);
        }
        String effectivePrompt =
                GboardCustomAiWriterSettings.normalizeVocabularyPrompt(customSystemPrompt);

        try {
            if (spec.isGemini()) {
                return searchVocabularyGeminiNative(
                        effectiveBase, trimmedKey, safeModel, effectivePrompt, trimmedQuery,
                        thinkingMode, cancellation, startNs);
            }
            return searchVocabularyOpenAiCompat(
                    spec, effectiveBase, trimmedKey, safeModel, effectivePrompt, trimmedQuery,
                    cancellation, startNs);
        } catch (SocketTimeoutException timeout) {
            return VocabularyResult.error(
                    ErrorKind.TIMEOUT, "Request timed out", elapsedMs(startNs));
        } catch (UnknownHostException offline) {
            return VocabularyResult.error(
                    ErrorKind.OFFLINE, "No internet connection", elapsedMs(startNs));
        } catch (IOException io) {
            if (cancellation != null && cancellation.isCancelled()) {
                return VocabularyResult.error(
                        ErrorKind.CANCELLED, "Cancelled", elapsedMs(startNs));
            }
            String message = io.getMessage();
            return VocabularyResult.error(
                    ErrorKind.OFFLINE,
                    message == null || message.trim().isEmpty() ? "Network error" : message,
                    elapsedMs(startNs));
        } catch (Throwable failure) {
            return VocabularyResult.error(
                    ErrorKind.API_ERROR, "Unexpected response error", elapsedMs(startNs));
        }
    }

    private VocabularyResult searchVocabularyGeminiNative(
            String baseUrl,
            String apiKey,
            String safeModel,
            String systemPrompt,
            String query,
            String thinkingMode,
            CancellationHandle cancellation,
            long startNs) throws IOException, JSONException {
        boolean includeThinkingBudget = shouldDisableThinking(safeModel, thinkingMode);
        String endpoint = (baseUrl.isEmpty() ? GEMINI_BASE_URL : baseUrl)
                + "/models/" + safeModel + ":generateContent";
        Map<String, String> headers = geminiHeaders(apiKey);

        String requestBody = buildVocabularyGeminiPayload(
                systemPrompt, query, includeThinkingBudget);
        HttpResponse response = transport.postJson(endpoint, headers, requestBody, cancellation);

        if (response.statusCode == 400 && includeThinkingBudget
                && response.body.toLowerCase(Locale.ROOT).contains("thinking")) {
            String fallbackBody = buildVocabularyGeminiPayload(systemPrompt, query, false);
            response = transport.postJson(endpoint, headers, fallbackBody, cancellation);
        }

        long latencyMs = elapsedMs(startNs);
        if (cancellation != null && cancellation.isCancelled()) {
            return VocabularyResult.error(ErrorKind.CANCELLED, "Cancelled", latencyMs);
        }
        if (response.statusCode < 200 || response.statusCode >= 300) {
            GenerationResult err = mapHttpError(response.statusCode, response.body, latencyMs);
            return VocabularyResult.error(err.errorKind, err.errorMessage, latencyMs);
        }
        return parseVocabularyGeminiResponse(response.body, latencyMs);
    }

    private VocabularyResult searchVocabularyOpenAiCompat(
            AiProviderCatalog.ProviderSpec spec,
            String baseUrl,
            String apiKey,
            String safeModel,
            String systemPrompt,
            String query,
            CancellationHandle cancellation,
            long startNs) throws IOException, JSONException {
        String endpoint = baseUrl + "/chat/completions";
        Map<String, String> headers = openAiHeaders(spec, apiKey);

        String requestBody = buildVocabularyOpenAiPayload(safeModel, systemPrompt, query, true);
        HttpResponse response = transport.postJson(endpoint, headers, requestBody, cancellation);

        if ((response.statusCode == 400 || response.statusCode == 422)
                && isResponseFormatRejection(response.body)) {
            String fallbackBody = buildVocabularyOpenAiPayload(
                    safeModel, systemPrompt, query, false);
            response = transport.postJson(endpoint, headers, fallbackBody, cancellation);
        }

        long latencyMs = elapsedMs(startNs);
        if (cancellation != null && cancellation.isCancelled()) {
            return VocabularyResult.error(ErrorKind.CANCELLED, "Cancelled", latencyMs);
        }
        if (response.statusCode < 200 || response.statusCode >= 300) {
            GenerationResult err = mapHttpError(response.statusCode, response.body, latencyMs);
            return VocabularyResult.error(err.errorKind, err.errorMessage, latencyMs);
        }
        return parseVocabularyOpenAiResponse(response.body, latencyMs);
    }

    static String buildVocabularyGeminiPayload(
            String customSystemPrompt,
            String query,
            boolean disableThinking) throws JSONException {
        JSONObject root = new JSONObject();

        JSONObject systemInstruction = new JSONObject();
        JSONArray systemParts = new JSONArray();
        JSONObject systemText = new JSONObject();
        systemText.put("text", buildVocabularySystemPrompt(customSystemPrompt));
        systemParts.put(systemText);
        systemInstruction.put("parts", systemParts);
        root.put("system_instruction", systemInstruction);

        JSONArray contents = new JSONArray();
        JSONObject userContent = new JSONObject();
        userContent.put("role", "user");
        JSONArray userParts = new JSONArray();
        JSONObject userText = new JSONObject();
        userText.put("text", query);
        userParts.put(userText);
        userContent.put("parts", userParts);
        contents.put(userContent);
        root.put("contents", contents);

        JSONObject generationConfig = new JSONObject();
        generationConfig.put("temperature", 0.35);
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseSchema", buildVocabularyResponseSchema());
        if (disableThinking) {
            JSONObject thinkingConfig = new JSONObject();
            thinkingConfig.put("thinkingBudget", 0);
            generationConfig.put("thinkingConfig", thinkingConfig);
        }
        root.put("generationConfig", generationConfig);
        return root.toString();
    }

    static String buildVocabularyOpenAiPayload(
            String model,
            String customSystemPrompt,
            String query,
            boolean includeJsonFormat) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("model", model);
        root.put("stream", false);
        root.put("temperature", 0.35);

        JSONArray messages = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", buildVocabularySystemPrompt(customSystemPrompt));
        messages.put(sys);

        JSONObject usr = new JSONObject();
        usr.put("role", "user");
        usr.put("content", query);
        messages.put(usr);
        root.put("messages", messages);

        if (includeJsonFormat) {
            JSONObject format = new JSONObject();
            format.put("type", "json_object");
            root.put("response_format", format);
        }
        return root.toString();
    }

    private static String buildVocabularySystemPrompt(String customSystemPrompt) {
        StringBuilder builder = new StringBuilder();
        builder.append(GboardCustomAiWriterSettings.normalizeVocabularyPrompt(customSystemPrompt))
                .append("\n\n");
        builder.append("Output rules:\n");
        builder.append("- Respond ONLY with a valid JSON object matching: ")
                .append("{\"items\": [{\"word\": string, \"description\": string}]}.\n");
        builder.append("- \"word\" must contain ONLY the clean ready-to-insert word or short phrase ")
                .append("(no numbering, quotes, bullet symbols, or extra labels).\n");
        builder.append("- \"description\" is optional: provide a concise 1-line meaning or nuance ")
                .append("only if helpful, otherwise use an empty string \"\".\n");
        builder.append("- Return 1 to 6 distinct items ranked best-first.");
        return builder.toString();
    }

    private static JSONObject buildVocabularyResponseSchema() throws JSONException {
        JSONObject schema = new JSONObject();
        schema.put("type", "OBJECT");

        JSONObject wordProp = new JSONObject();
        wordProp.put("type", "STRING");
        JSONObject descProp = new JSONObject();
        descProp.put("type", "STRING");

        JSONObject itemProps = new JSONObject();
        itemProps.put("word", wordProp);
        itemProps.put("description", descProp);

        JSONObject itemSchema = new JSONObject();
        itemSchema.put("type", "OBJECT");
        itemSchema.put("properties", itemProps);
        JSONArray itemRequired = new JSONArray();
        itemRequired.put("word");
        itemSchema.put("required", itemRequired);

        JSONObject itemsArray = new JSONObject();
        itemsArray.put("type", "ARRAY");
        itemsArray.put("items", itemSchema);

        JSONObject rootProps = new JSONObject();
        rootProps.put("items", itemsArray);
        schema.put("properties", rootProps);
        JSONArray rootRequired = new JSONArray();
        rootRequired.put("items");
        schema.put("required", rootRequired);
        return schema;
    }

    static VocabularyResult parseVocabularyGeminiResponse(String responseBody, long latencyMs) {
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONObject promptFeedback = root.optJSONObject("promptFeedback");
            if (promptFeedback != null && !promptFeedback.optString("blockReason", "").isEmpty()) {
                return VocabularyResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            JSONArray candidates = root.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            JSONObject firstCandidate = candidates.optJSONObject(0);
            if (firstCandidate == null) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            String finishReason = firstCandidate.optString("finishReason", "");
            if ("SAFETY".equalsIgnoreCase(finishReason)
                    || "RECITATION".equalsIgnoreCase(finishReason)) {
                return VocabularyResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            String rawText = extractCandidateText(firstCandidate);
            if (rawText.isEmpty()) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "Empty response from model", latencyMs);
            }
            return parseVocabularyStructuredOutput(rawText, latencyMs);
        } catch (JSONException malformed) {
            return VocabularyResult.error(ErrorKind.API_ERROR, "Malformed response", latencyMs);
        }
    }

    static VocabularyResult parseVocabularyOpenAiResponse(String responseBody, long latencyMs) {
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            JSONObject first = choices.optJSONObject(0);
            if (first == null) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            String finishReason = first.optString("finish_reason", "");
            if ("content_filter".equalsIgnoreCase(finishReason)) {
                return VocabularyResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            JSONObject message = first.optJSONObject("message");
            String rawText = "";
            if (message != null) {
                Object contentObj = message.opt("content");
                if (contentObj instanceof String s) {
                    rawText = s;
                } else if (contentObj instanceof JSONArray parts) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.optJSONObject(i);
                        if (part != null && "text".equals(part.optString("type", "text"))) {
                            sb.append(part.optString("text", ""));
                        }
                    }
                    rawText = sb.toString();
                }
            } else {
                rawText = first.optString("text", "");
            }
            rawText = stripThinkBlocks(rawText).trim();
            if (rawText.isEmpty()) {
                return VocabularyResult.error(
                        ErrorKind.API_ERROR, "Empty response from model", latencyMs);
            }
            return parseVocabularyStructuredOutput(rawText, latencyMs);
        } catch (JSONException malformed) {
            return VocabularyResult.error(ErrorKind.API_ERROR, "Malformed response", latencyMs);
        }
    }

    static VocabularyResult parseVocabularyStructuredOutput(String rawText, long latencyMs) {
        String cleaned = stripCodeFence(stripThinkBlocks(rawText)).trim();
        if (cleaned.isEmpty()) {
            return VocabularyResult.ok(Collections.<VocabularyItem>emptyList(), latencyMs);
        }
        List<VocabularyItem> parsed = new ArrayList<VocabularyItem>();
        Set<String> seenLower = new LinkedHashSet<String>();
        try {
            JSONArray array = null;
            if (cleaned.startsWith("[")) {
                array = new JSONArray(cleaned);
            } else {
                String jsonCandidate = extractJsonObject(cleaned);
                JSONObject structured = new JSONObject(jsonCandidate);
                array = structured.optJSONArray("items");
                if (array == null) {
                    array = structured.optJSONArray("words");
                }
                if (array == null) {
                    array = structured.optJSONArray("suggestions");
                }
            }
            if (array != null) {
                for (int i = 0; i < array.length() && parsed.size() < MAX_VOCABULARY_ITEMS; i++) {
                    Object entry = array.opt(i);
                    String word = "";
                    String description = "";
                    if (entry instanceof JSONObject obj) {
                        word = firstNonEmpty(
                                obj.optString("word", ""),
                                obj.optString("term", ""),
                                obj.optString("text", ""),
                                obj.optString("suggestion", ""));
                        description = firstNonEmpty(
                                obj.optString("description", ""),
                                obj.optString("meaning", ""),
                                obj.optString("definition", ""),
                                obj.optString("note", ""));
                        if ("null".equalsIgnoreCase(description)) {
                            description = "";
                        }
                    } else if (entry instanceof String s) {
                        word = s.trim();
                    }
                    addUniqueVocabularyItem(parsed, seenLower, word, description);
                }
                return VocabularyResult.ok(parsed, latencyMs);
            }
        } catch (JSONException fallbackPlainLines) {
            // Fall back to line-based parsing for models that ignore JSON output format.
        }

        String[] lines = cleaned.split("\\r?\\n");
        for (String rawLine : lines) {
            if (parsed.size() >= MAX_VOCABULARY_ITEMS) {
                break;
            }
            String line = stripListPrefix(rawLine.trim());
            if (line.isEmpty()) {
                continue;
            }
            String word = line;
            String description = "";
            int sep = findPlainLineSeparator(line);
            if (sep > 0) {
                word = line.substring(0, sep).trim();
                description = line.substring(sep).replaceFirst("^[\\s:\\-–—]+", "").trim();
            }
            addUniqueVocabularyItem(parsed, seenLower, word, description);
        }
        return VocabularyResult.ok(parsed, latencyMs);
    }

    private static void addUniqueVocabularyItem(List<VocabularyItem> out, Set<String> seenLower,
            String rawWord, String rawDescription) {
        String word = rawWord == null ? "" : rawWord.trim();
        if (word.isEmpty() || "null".equalsIgnoreCase(word)) {
            return;
        }
        if ((word.startsWith("\"") && word.endsWith("\"") && word.length() > 2)
                || (word.startsWith("'") && word.endsWith("'") && word.length() > 2)) {
            word = word.substring(1, word.length() - 1).trim();
        }
        if (word.isEmpty()) {
            return;
        }
        String key = word.toLowerCase(Locale.ROOT);
        if (seenLower.add(key)) {
            String desc = rawDescription == null ? "" : rawDescription.trim();
            out.add(new VocabularyItem(word, desc));
        }
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty() && !"null".equalsIgnoreCase(trimmed)) {
                    return trimmed;
                }
            }
        }
        return "";
    }

    private static String stripListPrefix(String line) {
        return line.replaceFirst("^(?:\\d+[.)]|[-*•])\\s+", "").trim();
    }

    private static int findPlainLineSeparator(String line) {
        String[] markers = {" — ", " – ", " - ", ": "};
        for (String marker : markers) {
            int idx = line.indexOf(marker);
            if (idx > 0) {
                return idx;
            }
        }
        return -1;
    }

    public ModelsResult fetchModels(
            AiProviderCatalog.ProviderSpec provider,
            String baseUrl,
            String apiKey,
            CancellationHandle cancellation) {
        AiProviderCatalog.ProviderSpec spec = provider != null
                ? provider : AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (spec.requiresApiKey && trimmedKey.isEmpty()) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.MISSING_KEY, "Add " + spec.displayName + " API key first");
        }
        String effectiveBase = AiProviderCatalog.normalizeBaseUrl(
                baseUrl == null || baseUrl.trim().isEmpty() ? spec.defaultBaseUrl : baseUrl);
        if (effectiveBase.isEmpty()) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.MISSING_URL, "Set custom endpoint URL first");
        }
        try {
            if (spec.isGemini()) {
                HttpResponse response = transport.get(
                        effectiveBase + "/models?pageSize=100",
                        geminiHeaders(trimmedKey),
                        cancellation);
                if (response.statusCode < 200 || response.statusCode >= 300) {
                    GenerationResult err = mapHttpError(response.statusCode, response.body, 0L);
                    return new ModelsResult(false, Collections.<String>emptyList(),
                            err.errorKind, err.errorMessage);
                }
                return new ModelsResult(
                        true, parseModelList(response.body), ErrorKind.NONE, "");
            }

            HttpResponse response = transport.get(
                    effectiveBase + "/models",
                    openAiHeaders(spec, trimmedKey),
                    cancellation);
            if (response.statusCode < 200 || response.statusCode >= 300) {
                GenerationResult err = mapHttpError(response.statusCode, response.body, 0L);
                return new ModelsResult(false, Collections.<String>emptyList(),
                        err.errorKind, err.errorMessage);
            }
            List<String> models = parseOpenAiModelList(response.body, spec.id);
            return new ModelsResult(true, models, ErrorKind.NONE, "");
        } catch (UnknownHostException offline) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.OFFLINE, "No internet connection");
        } catch (SocketTimeoutException timeout) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.TIMEOUT, "Request timed out");
        } catch (Throwable failure) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.API_ERROR, "Unable to load models");
        }
    }

    public GenerationResult testConnection(
            AiProviderCatalog.ProviderSpec provider,
            String baseUrl,
            String apiKey,
            String model) {
        CustomAiPrompt pingPrompt = new CustomAiPrompt(
                "ping",
                "Ping",
                "Reply with the exact word OK as a single suggestion.",
                CustomAiIconCatalog.ICON_CHECK,
                false,
                false,
                1);
        return generate(provider, baseUrl, apiKey, model, pingPrompt, "Hello",
                GboardCustomAiWriterSettings.THINKING_OFF, null);
    }

    private static Map<String, String> geminiHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("x-goog-api-key", apiKey);
        return headers;
    }

    private static Map<String, String> openAiHeaders(
            AiProviderCatalog.ProviderSpec spec, String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (apiKey != null && !apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        if (AiProviderCatalog.PROVIDER_OPENROUTER.equals(spec.id)) {
            headers.put("X-Title", "Gboard Custom AI Writer");
        }
        return headers;
    }

    private static boolean isResponseFormatRejection(String body) {
        if (body == null || body.isEmpty()) {
            return true;
        }
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("response_format")
                || lower.contains("json_object")
                || lower.contains("unsupported")
                || lower.contains("not support");
    }

    static boolean shouldDisableThinking(String model, String thinkingMode) {
        if (!GboardCustomAiWriterSettings.THINKING_OFF.equals(thinkingMode)) {
            return false;
        }
        String lower = model == null ? "" : model.toLowerCase(Locale.ROOT);
        return lower.contains("gemini-2.5");
    }

    static String buildGeneratePayload(
            CustomAiPrompt prompt,
            String inputText,
            boolean disableThinking) throws JSONException {
        JSONObject root = new JSONObject();

        JSONObject systemInstruction = new JSONObject();
        JSONArray systemParts = new JSONArray();
        JSONObject systemText = new JSONObject();
        systemText.put("text", buildSystemPrompt(prompt));
        systemParts.put(systemText);
        systemInstruction.put("parts", systemParts);
        root.put("system_instruction", systemInstruction);

        JSONArray contents = new JSONArray();
        JSONObject userContent = new JSONObject();
        userContent.put("role", "user");
        JSONArray userParts = new JSONArray();
        JSONObject userText = new JSONObject();
        userText.put("text", inputText);
        userParts.put(userText);
        userContent.put("parts", userParts);
        contents.put(userContent);
        root.put("contents", contents);

        JSONObject generationConfig = new JSONObject();
        generationConfig.put("temperature", prompt.hideIfUnchanged ? 0.15 : 0.45);
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseSchema", buildResponseSchema());
        if (disableThinking) {
            JSONObject thinkingConfig = new JSONObject();
            thinkingConfig.put("thinkingBudget", 0);
            generationConfig.put("thinkingConfig", thinkingConfig);
        }
        root.put("generationConfig", generationConfig);
        return root.toString();
    }

    static String buildOpenAiPayload(
            String model,
            CustomAiPrompt prompt,
            String inputText,
            boolean includeJsonFormat) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("model", model);
        root.put("stream", false);
        root.put("temperature", prompt.hideIfUnchanged ? 0.15 : 0.45);

        JSONArray messages = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", buildSystemPrompt(prompt));
        messages.put(sys);

        JSONObject usr = new JSONObject();
        usr.put("role", "user");
        usr.put("content", inputText);
        messages.put(usr);
        root.put("messages", messages);

        if (includeJsonFormat) {
            JSONObject format = new JSONObject();
            format.put("type", "json_object");
            root.put("response_format", format);
        }
        return root.toString();
    }

    private static String buildSystemPrompt(CustomAiPrompt prompt) {
        StringBuilder builder = new StringBuilder();
        builder.append(prompt.systemPrompt).append("\n\n");
        builder.append("Output rules:\n");
        builder.append("- Respond ONLY with a valid JSON object matching: ")
                .append("{\"changed\": boolean, \"suggestions\": [string]}.\n");
        builder.append("- Each item in \"suggestions\" must contain ONLY the ready-to-insert replacement text (no quotes, explanations, labels, or markdown fences).\n");
        builder.append("- Return at most ").append(prompt.maxSuggestions)
                .append(prompt.maxSuggestions == 1 ? " suggestion.\n" : " distinct suggestions.\n");
        if (prompt.hideIfUnchanged) {
            builder.append("- If the user's text already satisfies the instruction with no changes needed, return {\"changed\": false, \"suggestions\": []}.\n");
        }
        return builder.toString();
    }

    private static JSONObject buildResponseSchema() throws JSONException {
        JSONObject schema = new JSONObject();
        schema.put("type", "OBJECT");
        JSONObject properties = new JSONObject();

        JSONObject changed = new JSONObject();
        changed.put("type", "BOOLEAN");
        properties.put("changed", changed);

        JSONObject suggestions = new JSONObject();
        suggestions.put("type", "ARRAY");
        JSONObject itemSchema = new JSONObject();
        itemSchema.put("type", "STRING");
        suggestions.put("items", itemSchema);
        properties.put("suggestions", suggestions);

        schema.put("properties", properties);
        JSONArray required = new JSONArray();
        required.put("changed");
        required.put("suggestions");
        schema.put("required", required);
        return schema;
    }

    static GenerationResult parseGenerateResponse(
            String responseBody,
            String originalText,
            CustomAiPrompt prompt,
            long latencyMs) {
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONObject promptFeedback = root.optJSONObject("promptFeedback");
            if (promptFeedback != null && !promptFeedback.optString("blockReason", "").isEmpty()) {
                return GenerationResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            JSONArray candidates = root.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            JSONObject firstCandidate = candidates.optJSONObject(0);
            if (firstCandidate == null) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            String finishReason = firstCandidate.optString("finishReason", "");
            if ("SAFETY".equalsIgnoreCase(finishReason)
                    || "RECITATION".equalsIgnoreCase(finishReason)) {
                return GenerationResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            String rawText = extractCandidateText(firstCandidate);
            if (rawText.isEmpty()) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "Empty response from model", latencyMs);
            }
            return parseStructuredOutput(rawText, originalText, prompt, latencyMs);
        } catch (JSONException malformed) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR, "Malformed response", latencyMs);
        }
    }

    static GenerationResult parseOpenAiResponse(
            String responseBody,
            String originalText,
            CustomAiPrompt prompt,
            long latencyMs) {
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            JSONObject first = choices.optJSONObject(0);
            if (first == null) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "No response from model", latencyMs);
            }
            String finishReason = first.optString("finish_reason", "");
            if ("content_filter".equalsIgnoreCase(finishReason)) {
                return GenerationResult.error(
                        ErrorKind.SAFETY_BLOCKED, "Blocked by safety filter", latencyMs);
            }
            JSONObject message = first.optJSONObject("message");
            String rawText = "";
            if (message != null) {
                Object contentObj = message.opt("content");
                if (contentObj instanceof String s) {
                    rawText = s;
                } else if (contentObj instanceof JSONArray parts) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.optJSONObject(i);
                        if (part != null && "text".equals(part.optString("type", "text"))) {
                            sb.append(part.optString("text", ""));
                        }
                    }
                    rawText = sb.toString();
                }
            } else {
                rawText = first.optString("text", "");
            }
            rawText = stripThinkBlocks(rawText).trim();
            if (rawText.isEmpty()) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "Empty response from model", latencyMs);
            }
            return parseStructuredOutput(rawText, originalText, prompt, latencyMs);
        } catch (JSONException malformed) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR, "Malformed response", latencyMs);
        }
    }

    private static String extractCandidateText(JSONObject candidate) {
        JSONObject content = candidate.optJSONObject("content");
        if (content == null) {
            return "";
        }
        JSONArray parts = content.optJSONArray("parts");
        if (parts == null) {
            return "";
        }
        StringBuilder combined = new StringBuilder();
        for (int index = 0; index < parts.length(); index++) {
            JSONObject part = parts.optJSONObject(index);
            if (part == null || part.optBoolean("thought", false)) {
                continue;
            }
            String text = part.optString("text", "");
            if (!text.isEmpty()) {
                combined.append(text);
            }
        }
        return stripThinkBlocks(combined.toString()).trim();
    }

    /** Removes {@code <think>...</think>} reasoning blocks emitted by DeepSeek/Qwen/Nemotron. */
    static String stripThinkBlocks(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String current = text;
        while (true) {
            String lower = current.toLowerCase(Locale.ROOT);
            int start = lower.indexOf("<think>");
            if (start < 0) {
                break;
            }
            int end = lower.indexOf("</think>", start + 7);
            if (end < 0) {
                current = current.substring(0, start);
                break;
            }
            current = current.substring(0, start) + current.substring(end + 8);
        }
        return current.trim();
    }

    private static GenerationResult parseStructuredOutput(
            String rawText,
            String originalText,
            CustomAiPrompt prompt,
            long latencyMs) {
        String cleaned = stripCodeFence(stripThinkBlocks(rawText));
        String jsonCandidate = extractJsonObject(cleaned);
        String normalizedOriginal = originalText == null ? "" : originalText.trim();
        try {
            JSONObject structured = new JSONObject(jsonCandidate);
            boolean modelChanged = structured.optBoolean("changed", true);
            JSONArray array = structured.optJSONArray("suggestions");
            Set<String> unique = new LinkedHashSet<String>();
            if (array != null) {
                for (int index = 0; index < array.length()
                        && unique.size() < prompt.maxSuggestions; index++) {
                    String item = array.optString(index, "").trim();
                    if (item.isEmpty()) {
                        continue;
                    }
                    if (prompt.hideIfUnchanged && item.equals(normalizedOriginal)) {
                        continue;
                    }
                    unique.add(item);
                }
            }
            if (prompt.hideIfUnchanged && (!modelChanged || unique.isEmpty())) {
                return GenerationResult.ok(false, Collections.<String>emptyList(), latencyMs);
            }
            List<String> suggestions = new ArrayList<String>(unique);
            return GenerationResult.ok(!suggestions.isEmpty(), suggestions, latencyMs);
        } catch (JSONException fallbackPlainText) {
            if (cleaned.isEmpty()) {
                return GenerationResult.ok(false, Collections.<String>emptyList(), latencyMs);
            }
            if (prompt.hideIfUnchanged && cleaned.equals(normalizedOriginal)) {
                return GenerationResult.ok(false, Collections.<String>emptyList(), latencyMs);
            }
            return GenerationResult.ok(true, Collections.singletonList(cleaned), latencyMs);
        }
    }

    private static String extractJsonObject(String text) {
        if (text == null) {
            return "";
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    static List<String> parseModelList(String responseBody) {
        List<String> result = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray models = root.optJSONArray("models");
            if (models == null) {
                return result;
            }
            for (int index = 0; index < models.length(); index++) {
                JSONObject item = models.optJSONObject(index);
                if (item == null) {
                    continue;
                }
                JSONArray methods = item.optJSONArray("supportedGenerationMethods");
                boolean supportsGenerate = false;
                if (methods != null) {
                    for (int m = 0; m < methods.length(); m++) {
                        if ("generateContent".equals(methods.optString(m, ""))) {
                            supportsGenerate = true;
                            break;
                        }
                    }
                }
                if (!supportsGenerate) {
                    continue;
                }
                String name = item.optString("name", "");
                if (name.startsWith("models/")) {
                    name = name.substring("models/".length());
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.startsWith("gemini-") || isNonChatModel(lower)) {
                    continue;
                }
                if (seen.add(name)) {
                    result.add(name);
                }
            }
        } catch (Throwable ignored) {
            return result;
        }
        return result;
    }

    static List<String> parseOpenAiModelList(String responseBody, String providerId) {
        List<String> result = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        try {
            JSONArray array = null;
            String trimmed = responseBody == null ? "" : responseBody.trim();
            if (trimmed.startsWith("[")) {
                array = new JSONArray(trimmed);
            } else if (!trimmed.isEmpty()) {
                JSONObject root = new JSONObject(trimmed);
                array = root.optJSONArray("data");
                if (array == null) {
                    array = root.optJSONArray("models");
                }
            }
            if (array == null) {
                return result;
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.optString("id", "").trim();
                if (id.isEmpty()) {
                    id = item.optString("name", "").trim();
                }
                if (id.isEmpty()) {
                    continue;
                }
                String lower = id.toLowerCase(Locale.ROOT);
                if (isNonChatModel(lower)) {
                    continue;
                }
                if (seen.add(id)) {
                    result.add(id);
                }
            }
            if (AiProviderCatalog.PROVIDER_OPENROUTER.equals(providerId)) {
                Collections.sort(result, new Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        boolean aFree = a.endsWith(":free");
                        boolean bFree = b.endsWith(":free");
                        if (aFree != bFree) {
                            return aFree ? -1 : 1;
                        }
                        return a.compareToIgnoreCase(b);
                    }
                });
            } else {
                Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
            }
        } catch (Throwable ignored) {
            return result;
        }
        return result;
    }

    private static boolean isNonChatModel(String lower) {
        return lower.contains("embed")
                || lower.contains("whisper")
                || lower.contains("tts")
                || lower.contains("imagen")
                || lower.contains("dall-e")
                || lower.contains("veo")
                || lower.contains("rerank")
                || lower.contains("moderation")
                || lower.contains("transcribe")
                || lower.contains("aqa")
                || lower.contains("stable-diffusion")
                || lower.contains("flux");
    }

    private static String stripCodeFence(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
            trimmed = trimmed.trim();
        }
        return trimmed;
    }

    private static GenerationResult mapHttpError(int statusCode, String body, long latencyMs) {
        String apiMessage = extractApiErrorMessage(body);
        String lower = apiMessage.toLowerCase(Locale.ROOT);
        if (statusCode == 401 || statusCode == 403
                || (statusCode == 400 && lower.contains("api key"))) {
            return GenerationResult.error(
                    ErrorKind.INVALID_KEY, "Invalid API key", latencyMs);
        }
        if (statusCode == 429) {
            return GenerationResult.error(
                    ErrorKind.RATE_LIMITED, "Rate limit reached", latencyMs);
        }
        if (statusCode == 404) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR, "Model or endpoint not found", latencyMs);
        }
        if (!apiMessage.isEmpty() && apiMessage.length() <= 72) {
            return GenerationResult.error(ErrorKind.API_ERROR, apiMessage, latencyMs);
        }
        return GenerationResult.error(
                ErrorKind.API_ERROR, "API error (" + statusCode + ")", latencyMs);
    }

    private static String extractApiErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) {
            return "";
        }
        try {
            JSONObject root = new JSONObject(body);
            Object err = root.opt("error");
            if (err instanceof JSONObject errObj) {
                return errObj.optString("message", "").trim();
            }
            if (err instanceof String s) {
                return s.trim();
            }
            return root.optString("detail", root.optString("message", "")).trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private static final class UrlConnectionTransport implements Transport {
        @Override
        public HttpResponse postJson(String urlString, Map<String, String> headers, String body,
                CancellationHandle cancellation) throws IOException {
            HttpURLConnection connection = openConnection(urlString, "POST", headers);
            if (cancellation != null) {
                cancellation.bind(connection);
            }
            try {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
                int code = connection.getResponseCode();
                String responseBody = readStream(code >= 200 && code < 400
                        ? connection.getInputStream() : connection.getErrorStream());
                return new HttpResponse(code, responseBody);
            } finally {
                if (cancellation != null) {
                    cancellation.clear();
                }
                connection.disconnect();
            }
        }

        @Override
        public HttpResponse get(String urlString, Map<String, String> headers,
                CancellationHandle cancellation) throws IOException {
            HttpURLConnection connection = openConnection(urlString, "GET", headers);
            if (cancellation != null) {
                cancellation.bind(connection);
            }
            try {
                int code = connection.getResponseCode();
                String responseBody = readStream(code >= 200 && code < 400
                        ? connection.getInputStream() : connection.getErrorStream());
                return new HttpResponse(code, responseBody);
            } finally {
                if (cancellation != null) {
                    cancellation.clear();
                }
                connection.disconnect();
            }
        }

        private static HttpURLConnection openConnection(String urlString, String method,
                Map<String, String> headers) throws IOException {
            HttpURLConnection connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        connection.setRequestProperty(entry.getKey(), entry.getValue());
                    }
                }
            }
            return connection;
        }

        private static String readStream(InputStream stream) throws IOException {
            if (stream == null) {
                return "";
            }
            try (InputStream input = stream;
                 ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                int read;
                int total = 0;
                while ((read = input.read(chunk)) != -1) {
                    int allowed = Math.min(read, MAX_RESPONSE_BYTES - total);
                    if (allowed > 0) {
                        buffer.write(chunk, 0, allowed);
                        total += allowed;
                    }
                    if (total >= MAX_RESPONSE_BYTES) {
                        break;
                    }
                }
                return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }
}
