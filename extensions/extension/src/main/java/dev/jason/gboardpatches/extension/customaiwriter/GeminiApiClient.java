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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Lightweight zero-dependency Google Gemini v1beta REST client with structured outputs. */
public final class GeminiApiClient {
    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;

    public enum ErrorKind {
        NONE,
        MISSING_KEY,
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
        HttpResponse postJson(String url, String apiKey, String body,
                CancellationHandle cancellation) throws IOException;

        HttpResponse get(String url, String apiKey,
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

    public GenerationResult generate(
            String apiKey,
            String model,
            CustomAiPrompt prompt,
            String inputText,
            String thinkingMode,
            CancellationHandle cancellation) {
        long startNs = System.nanoTime();
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (trimmedKey.isEmpty()) {
            return GenerationResult.error(
                    ErrorKind.MISSING_KEY, "Add Gemini API key in Settings", 0L);
        }
        String safeModel = GboardCustomAiWriterSettings.normalizeModel(model);
        String text = inputText == null ? "" : inputText;
        if (text.trim().isEmpty()) {
            return GenerationResult.error(ErrorKind.API_ERROR, "No text to process", 0L);
        }
        if (cancellation != null && cancellation.isCancelled()) {
            return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", 0L);
        }

        boolean includeThinkingBudget = shouldDisableThinking(safeModel, thinkingMode);
        String endpoint = BASE_URL + "/models/" + safeModel + ":generateContent";
        try {
            String requestBody = buildGeneratePayload(prompt, text, includeThinkingBudget);
            HttpResponse response = transport.postJson(
                    endpoint, trimmedKey, requestBody, cancellation);

            // Some custom/older models reject thinkingConfig with HTTP 400; retry cleanly without it.
            if (response.statusCode == 400 && includeThinkingBudget
                    && response.body.toLowerCase(Locale.ROOT).contains("thinking")) {
                String fallbackBody = buildGeneratePayload(prompt, text, false);
                response = transport.postJson(endpoint, trimmedKey, fallbackBody, cancellation);
            }

            long latencyMs = elapsedMs(startNs);
            if (cancellation != null && cancellation.isCancelled()) {
                return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", latencyMs);
            }
            if (response.statusCode < 200 || response.statusCode >= 300) {
                return mapHttpError(response.statusCode, response.body, latencyMs);
            }
            return parseGenerateResponse(response.body, text, prompt, latencyMs);
        } catch (SocketTimeoutException timeout) {
            return GenerationResult.error(ErrorKind.TIMEOUT, "Request timed out", elapsedMs(startNs));
        } catch (UnknownHostException offline) {
            return GenerationResult.error(ErrorKind.OFFLINE, "No internet connection", elapsedMs(startNs));
        } catch (IOException io) {
            if (cancellation != null && cancellation.isCancelled()) {
                return GenerationResult.error(ErrorKind.CANCELLED, "Cancelled", elapsedMs(startNs));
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

    public ModelsResult fetchModels(String apiKey, CancellationHandle cancellation) {
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (trimmedKey.isEmpty()) {
            return new ModelsResult(false, Collections.<String>emptyList(),
                    ErrorKind.MISSING_KEY, "Add Gemini API key first");
        }
        try {
            HttpResponse response = transport.get(BASE_URL + "/models?pageSize=100",
                    trimmedKey, cancellation);
            if (response.statusCode < 200 || response.statusCode >= 300) {
                GenerationResult err = mapHttpError(response.statusCode, response.body, 0L);
                return new ModelsResult(false, Collections.<String>emptyList(),
                        err.errorKind, err.errorMessage);
            }
            List<String> models = parseModelList(response.body);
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

    public GenerationResult testConnection(String apiKey, String model) {
        CustomAiPrompt pingPrompt = new CustomAiPrompt(
                "ping",
                "Ping",
                "Reply with the exact word OK as a single suggestion.",
                CustomAiIconCatalog.ICON_CHECK,
                false,
                false,
                1);
        return generate(apiKey, model, pingPrompt, "Hello",
                GboardCustomAiWriterSettings.THINKING_OFF, null);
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

    private static String buildSystemPrompt(CustomAiPrompt prompt) {
        StringBuilder builder = new StringBuilder();
        builder.append(prompt.systemPrompt).append("\n\n");
        builder.append("Output rules:\n");
        builder.append("- Return strictly valid JSON matching the schema {changed, suggestions}.\n");
        builder.append("- Each item in suggestions must contain ONLY the ready-to-insert replacement text (no quotes, explanations, labels, or markdown fences).\n");
        builder.append("- Return at most ").append(prompt.maxSuggestions)
                .append(prompt.maxSuggestions == 1 ? " suggestion.\n" : " distinct suggestions.\n");
        if (prompt.hideIfUnchanged) {
            builder.append("- If the user's text already satisfies the instruction with no changes needed, set changed=false and suggestions=[].\n");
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
                        ErrorKind.API_ERROR, "No response from Gemini", latencyMs);
            }
            JSONObject firstCandidate = candidates.optJSONObject(0);
            if (firstCandidate == null) {
                return GenerationResult.error(
                        ErrorKind.API_ERROR, "No response from Gemini", latencyMs);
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
                        ErrorKind.API_ERROR, "Empty response from Gemini", latencyMs);
            }
            return parseStructuredOutput(rawText, originalText, prompt, latencyMs);
        } catch (JSONException malformed) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR, "Malformed response from Gemini", latencyMs);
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
        return combined.toString().trim();
    }

    private static GenerationResult parseStructuredOutput(
            String rawText,
            String originalText,
            CustomAiPrompt prompt,
            long latencyMs) {
        String cleaned = stripCodeFence(rawText);
        String normalizedOriginal = originalText == null ? "" : originalText.trim();
        try {
            JSONObject structured = new JSONObject(cleaned);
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
                if (!lower.startsWith("gemini-")) {
                    continue;
                }
                if (lower.contains("embedding") || lower.contains("tts")
                        || lower.contains("imagen") || lower.contains("veo")
                        || lower.contains("aqa")) {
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
                    ErrorKind.INVALID_KEY, "Invalid Gemini API key", latencyMs);
        }
        if (statusCode == 429) {
            return GenerationResult.error(
                    ErrorKind.RATE_LIMITED, "Rate limit reached", latencyMs);
        }
        if (statusCode == 404) {
            return GenerationResult.error(
                    ErrorKind.API_ERROR, "Model not found — check Settings", latencyMs);
        }
        if (!apiMessage.isEmpty() && apiMessage.length() <= 72) {
            return GenerationResult.error(ErrorKind.API_ERROR, apiMessage, latencyMs);
        }
        return GenerationResult.error(
                ErrorKind.API_ERROR, "Gemini error (" + statusCode + ")", latencyMs);
    }

    private static String extractApiErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) {
            return "";
        }
        try {
            JSONObject root = new JSONObject(body);
            JSONObject error = root.optJSONObject("error");
            return error == null ? "" : error.optString("message", "").trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private static final class UrlConnectionTransport implements Transport {
        @Override
        public HttpResponse postJson(String urlString, String apiKey, String body,
                CancellationHandle cancellation) throws IOException {
            HttpURLConnection connection = openConnection(urlString, "POST", apiKey);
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
        public HttpResponse get(String urlString, String apiKey,
                CancellationHandle cancellation) throws IOException {
            HttpURLConnection connection = openConnection(urlString, "GET", apiKey);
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
                String apiKey) throws IOException {
            HttpURLConnection connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("x-goog-api-key", apiKey);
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
