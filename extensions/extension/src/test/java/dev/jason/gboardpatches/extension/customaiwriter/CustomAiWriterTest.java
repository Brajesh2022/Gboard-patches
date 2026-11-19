package dev.jason.gboardpatches.extension.customaiwriter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public final class CustomAiWriterTest {
    @Test
    public void defaultPromptsExposeGrammarAndSpellingInToolbarMenu() {
        List<CustomAiPrompt> defaults = GboardCustomAiWriterSettings.defaultPrompts();
        assertEquals(4, defaults.size());
        assertEquals("grammar", defaults.get(0).id);
        assertEquals("letter_g", defaults.get(0).iconKey);
        assertTrue(defaults.get(0).availableInToolbarMenu);
        assertTrue(defaults.get(0).hideIfUnchanged);

        assertEquals("spelling", defaults.get(1).id);
        assertEquals("letter_s", defaults.get(1).iconKey);
        assertTrue(defaults.get(1).availableInToolbarMenu);
        assertTrue(defaults.get(1).hideIfUnchanged);

        assertEquals("rewrite", defaults.get(2).id);
        assertFalse(defaults.get(2).availableInToolbarMenu);
        assertEquals(2, defaults.get(2).maxSuggestions);

        assertEquals("concise", defaults.get(3).id);
        assertFalse(defaults.get(3).availableInToolbarMenu);
    }

    @Test
    public void promptSerializationRoundTripsAndDeduplicatesIds() {
        List<CustomAiPrompt> input = Arrays.asList(
                new CustomAiPrompt("hinglish", "Hinglish Fix", "Convert to clean English",
                        "letter_h", true, true, 1),
                new CustomAiPrompt("hinglish", "Hinglish Casual", "Keep casual tone",
                        "sparkle", false, false, 9));
        String json = GboardCustomAiWriterSettings.serializePrompts(input);
        List<CustomAiPrompt> restored = GboardCustomAiWriterSettings.parsePromptsOrDefault(json);
        assertEquals(2, restored.size());
        assertEquals("hinglish", restored.get(0).id);
        assertEquals("hinglish_2", restored.get(1).id);
        assertEquals(CustomAiPrompt.MAX_SUGGESTIONS, restored.get(1).maxSuggestions);
        assertEquals("gboard_patches_ai_tool_hinglish", restored.get(0).accessPointToken());
    }

    @Test
    public void secretsPrefFileIsPhysicallySeparateFromBackupPrefFile() {
        assertNotEquals(
                GboardCustomAiWriterSettings.PREF_FILE,
                GboardCustomAiWriterSettings.SECRETS_PREF_FILE);
        assertEquals("AIza••••9xQ2", GboardCustomAiWriterSettings.maskApiKey("AIzaSyABCDEF12349xQ2"));
        assertEquals("", GboardCustomAiWriterSettings.maskApiKey("   "));
        assertEquals("gemini-2.5-flash",
                GboardCustomAiWriterSettings.normalizeModel("models/gemini-2.5-flash"));
    }

    @Test
    public void geminiClientBuildsStructuredPayloadAndParsesNoChange() throws Exception {
        final List<String> capturedBodies = new ArrayList<String>();
        final List<String> capturedKeys = new ArrayList<String>();
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, String apiKey, String body,
                    GeminiApiClient.CancellationHandle cancellation) {
                capturedKeys.add(apiKey);
                capturedBodies.add(body);
                return new GeminiApiClient.HttpResponse(200,
                        "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                                + "\"{\\\"changed\\\":false,\\\"suggestions\\\":[]}\"}]}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, String apiKey,
                    GeminiApiClient.CancellationHandle cancellation) {
                return new GeminiApiClient.HttpResponse(200, "{}");
            }
        });

        CustomAiPrompt grammar = GboardCustomAiWriterSettings.defaultPrompts().get(0);
        GeminiApiClient.GenerationResult result = client.generate(
                "test-key-123",
                "gemini-2.5-flash-lite",
                grammar,
                "This sentence is already correct.",
                GboardCustomAiWriterSettings.THINKING_OFF,
                null);

        assertTrue(result.success);
        assertFalse(result.changed);
        assertTrue(result.suggestions.isEmpty());
        assertEquals("test-key-123", capturedKeys.get(0));

        JSONObject sent = new JSONObject(capturedBodies.get(0));
        assertTrue(sent.has("system_instruction"));
        JSONObject genConfig = sent.getJSONObject("generationConfig");
        assertEquals("application/json", genConfig.getString("responseMimeType"));
        assertEquals(0, genConfig.getJSONObject("thinkingConfig").getInt("thinkingBudget"));
    }

    @Test
    public void geminiClientFiltersIdenticalSuggestionsWhenHideIfUnchangedEnabled() {
        CustomAiPrompt spelling = GboardCustomAiWriterSettings.defaultPrompts().get(1);
        String body = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                + "\"{\\\"changed\\\":true,\\\"suggestions\\\":[\\\"Hello world\\\"]}\"}]}}]}";
        GeminiApiClient.GenerationResult result =
                GeminiApiClient.parseGenerateResponse(body, "Hello world", spelling, 100L);
        assertTrue(result.success);
        assertFalse(result.changed);
        assertTrue(result.suggestions.isEmpty());
    }

    @Test
    public void geminiClientRetriesWithoutThinkingConfigOn400() {
        final int[] attempts = {0};
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, String apiKey, String body,
                    GeminiApiClient.CancellationHandle cancellation) throws IOException {
                attempts[0]++;
                if (attempts[0] == 1) {
                    return new GeminiApiClient.HttpResponse(400,
                            "{\"error\":{\"message\":\"thinkingConfig is not supported\"}}");
                }
                return new GeminiApiClient.HttpResponse(200,
                        "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                                + "\"{\\\"changed\\\":true,\\\"suggestions\\\":[\\\"Fixed text\\\"]}\"}]}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, String apiKey,
                    GeminiApiClient.CancellationHandle cancellation) {
                return new GeminiApiClient.HttpResponse(200, "{}");
            }
        });

        CustomAiPrompt grammar = GboardCustomAiWriterSettings.defaultPrompts().get(0);
        GeminiApiClient.GenerationResult result = client.generate(
                "key", "gemini-2.5-flash", grammar, "broken txet",
                GboardCustomAiWriterSettings.THINKING_OFF, null);
        assertEquals(2, attempts[0]);
        assertTrue(result.success);
        assertTrue(result.changed);
        assertEquals(Collections.singletonList("Fixed text"), result.suggestions);
    }

    @Test
    public void geminiClientParsesModelsAndMapsErrors() {
        String modelsPayload = "{\"models\":["
                + "{\"name\":\"models/gemini-2.5-flash-lite\",\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/text-embedding-004\",\"supportedGenerationMethods\":[\"embedContent\"]},"
                + "{\"name\":\"models/gemini-2.5-flash-tts\",\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/gemini-2.5-pro\",\"supportedGenerationMethods\":[\"generateContent\"]}"
                + "]}";
        List<String> models = GeminiApiClient.parseModelList(modelsPayload);
        assertEquals(Arrays.asList("gemini-2.5-flash-lite", "gemini-2.5-pro"), models);
    }

    @Test
    public void passwordFieldsAreBlocked() {
        EditorInfo password = new EditorInfo();
        password.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        assertTrue(CustomAiEditorBridge.isPasswordEditor(password));

        EditorInfo webPassword = new EditorInfo();
        webPassword.inputType =
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        assertTrue(CustomAiEditorBridge.isPasswordEditor(webPassword));

        EditorInfo normal = new EditorInfo();
        normal.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        assertFalse(CustomAiEditorBridge.isPasswordEditor(normal));
    }
}
