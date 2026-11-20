package dev.jason.gboardpatches.extension.customaiwriter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.text.InputType;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.inputmethod.EditorInfo;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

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
    public void providerCatalogIncludesNvidiaAndNormalizesCustomUrls() {
        assertEquals(10, AiProviderCatalog.all().size());
        AiProviderCatalog.ProviderSpec nvidia =
                AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_NVIDIA);
        assertEquals("NVIDIA NIM", nvidia.displayName);
        assertEquals("https://integrate.api.nvidia.com/v1", nvidia.defaultBaseUrl);
        assertEquals(AiProviderCatalog.Protocol.OPENAI_COMPAT, nvidia.protocol);
        assertTrue(nvidia.supportsModelFetch);

        assertEquals("https://integrate.api.nvidia.com/v1",
                AiProviderCatalog.normalizeBaseUrl(
                        "https://integrate.api.nvidia.com/v1/chat/completions/"));
        assertEquals("https://api.example.com/v1",
                AiProviderCatalog.normalizeBaseUrl("api.example.com/v1/models"));
        assertEquals("http://127.0.0.1:11434/v1",
                AiProviderCatalog.normalizeBaseUrl("http://127.0.0.1:11434/v1/"));
    }

    @Test
    public void secretsPrefFileAndPerProviderKeysAreIsolated() {
        assertNotEquals(
                GboardCustomAiWriterSettings.PREF_FILE,
                GboardCustomAiWriterSettings.SECRETS_PREF_FILE);
        assertEquals(GboardCustomAiWriterSettings.KEY_API_KEY,
                GboardCustomAiWriterSettings.apiKeyPrefKey(AiProviderCatalog.PROVIDER_GEMINI));
        assertNotEquals(
                GboardCustomAiWriterSettings.apiKeyPrefKey(AiProviderCatalog.PROVIDER_GEMINI),
                GboardCustomAiWriterSettings.apiKeyPrefKey(AiProviderCatalog.PROVIDER_NVIDIA));
        assertEquals("AIza••••9xQ2", GboardCustomAiWriterSettings.maskApiKey("AIzaSyABCDEF12349xQ2"));
        assertEquals("", GboardCustomAiWriterSettings.maskApiKey("   "));
        assertEquals("meta/llama-3.3-70b-instruct:free",
                GboardCustomAiWriterSettings.normalizeModel("meta/llama-3.3-70b-instruct:free"));
    }

    @Test
    public void geminiClientBuildsStructuredPayloadAndParsesNoChange() throws Exception {
        final List<String> capturedBodies = new ArrayList<String>();
        final List<Map<String, String>> capturedHeaders = new ArrayList<Map<String, String>>();
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, Map<String, String> headers,
                    String body, GeminiApiClient.CancellationHandle cancellation) {
                capturedHeaders.add(headers);
                capturedBodies.add(body);
                return new GeminiApiClient.HttpResponse(200,
                        "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                                + "\"{\\\"changed\\\":false,\\\"suggestions\\\":[]}\"}]}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, Map<String, String> headers,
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
        assertEquals("test-key-123", capturedHeaders.get(0).get("x-goog-api-key"));

        JSONObject sent = new JSONObject(capturedBodies.get(0));
        assertTrue(sent.has("system_instruction"));
        JSONObject genConfig = sent.getJSONObject("generationConfig");
        assertEquals("application/json", genConfig.getString("responseMimeType"));
        assertEquals(0, genConfig.getJSONObject("thinkingConfig").getInt("thinkingBudget"));
    }

    @Test
    public void openAiCompatClientHandlesNvidiaStripsThinkBlocksAndRetriesResponseFormat() {
        final int[] attempts = {0};
        final List<String> capturedUrls = new ArrayList<String>();
        final List<Map<String, String>> capturedHeaders = new ArrayList<Map<String, String>>();
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, Map<String, String> headers,
                    String body, GeminiApiClient.CancellationHandle cancellation)
                    throws IOException {
                attempts[0]++;
                capturedUrls.add(url);
                capturedHeaders.add(headers);
                if (attempts[0] == 1) {
                    return new GeminiApiClient.HttpResponse(400,
                            "{\"error\":{\"message\":\"response_format is unsupported\"}}");
                }
                return new GeminiApiClient.HttpResponse(200,
                        "{\"choices\":[{\"message\":{\"content\":"
                                + "\"<think>checking grammar carefully</think>"
                                + "{\\\"changed\\\":true,\\\"suggestions\\\":[\\\"He went to school yesterday.\\\"]}\"}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, Map<String, String> headers,
                    GeminiApiClient.CancellationHandle cancellation) {
                return new GeminiApiClient.HttpResponse(200, "{}");
            }
        });

        AiProviderCatalog.ProviderSpec nvidia =
                AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_NVIDIA);
        CustomAiPrompt grammar = GboardCustomAiWriterSettings.defaultPrompts().get(0);
        GeminiApiClient.GenerationResult result = client.generate(
                nvidia,
                nvidia.defaultBaseUrl,
                "nvapi-secret",
                "meta/llama-3.3-70b-instruct",
                grammar,
                "he go to school yesterday",
                GboardCustomAiWriterSettings.THINKING_OFF,
                null);

        assertEquals(2, attempts[0]);
        assertEquals("https://integrate.api.nvidia.com/v1/chat/completions", capturedUrls.get(0));
        assertEquals("Bearer nvapi-secret", capturedHeaders.get(0).get("Authorization"));
        assertTrue(result.success);
        assertTrue(result.changed);
        assertEquals(Collections.singletonList("He went to school yesterday."),
                result.suggestions);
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
    public void openAiModelsParserFiltersNonChatAndPrioritizesOpenRouterFree() {
        String payload = "{\"data\":["
                + "{\"id\":\"openai/gpt-4o\"},"
                + "{\"id\":\"text-embedding-3-small\"},"
                + "{\"id\":\"meta-llama/llama-3.3-70b-instruct:free\"},"
                + "{\"id\":\"whisper-large-v3\"},"
                + "{\"id\":\"google/gemma-3-27b-it:free\"}"
                + "]}";
        List<String> openRouterModels = GeminiApiClient.parseOpenAiModelList(
                payload, AiProviderCatalog.PROVIDER_OPENROUTER);
        assertEquals(Arrays.asList(
                "google/gemma-3-27b-it:free",
                "meta-llama/llama-3.3-70b-instruct:free",
                "openai/gpt-4o"), openRouterModels);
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

    @Test
    public void diffHighlighterHighlightsGrammarEditsAndOmitsReusedWords() {
        String original = "he go to school yesterday";
        String suggestion = "He went to school yesterday.";
        assertEquals(
                Arrays.asList("He went", "."),
                extractHighlightSlices(original, suggestion));
    }

    @Test
    public void diffHighlighterIgnoresRemovedWordsAndLeavesReusedWordsUnhighlighted() {
        String original = "I very much really like this app";
        String suggestion = "I really like this app";
        assertTrue(CustomAiDiffHighlighter.computeHighlights(original, suggestion).isEmpty());
    }

    @Test
    public void diffHighlighterSeparatesPunctuationFromUnchangedWordsAndRespectsBoundaries() {
        String original = "hello world how are you";
        String suggestion = "Hello, world! How are you?";
        assertEquals(
                Arrays.asList("Hello,", "!", "How", "?"),
                extractHighlightSlices(original, suggestion));
    }

    @Test
    public void diffHighlighterKeepsContractionsTogetherAndMergesInsertedPhrases() {
        assertEquals(
                Arrays.asList("I don't", "it's", "."),
                extractHighlightSlices(
                        "i dont think its working",
                        "I don't think it's working."));

        assertEquals(
                Collections.singletonList("apples, bananas, and"),
                extractHighlightSlices(
                        "I like fruit",
                        "I like apples, bananas, and fruit"));
    }

    @Test
    public void diffHighlighterDoesNotMergeAcrossNewlines() {
        assertEquals(
                Arrays.asList("Hi", "there"),
                extractHighlightSlices(
                        "keep hello\nworld keep",
                        "keep Hi\nthere keep"));
    }

    @Test
    public void diffHighlighterGroupsConsecutiveEditsWithContiguityTieBreaker() {
        // Tie-breaker attaches the repeated "to" to the unchanged suffix "go" so the entire
        // changed phrase stays grouped as one clean highlight instead of splitting around "to".
        assertEquals(
                Collections.singletonList("she wants to try"),
                extractHighlightSlices(
                        "he said to go",
                        "she wants to try to go"));

        // Reused comma sandwiched directly between two changed words is absorbed into one edit.
        assertEquals(
                Collections.singletonList("However, we left"),
                extractHighlightSlices(
                        "Actually, they stayed home",
                        "However, we left home"));
    }

    @Test
    public void diffHighlighterHandlesDevanagariCjkAndEmojis() {
        assertEquals(
                Collections.singletonList("हूँ।"),
                extractHighlightSlices(
                        "मैं स्कूल जाता हूं",
                        "मैं स्कूल जाता हूँ।"));

        assertEquals(
                Collections.singletonList("真的"),
                extractHighlightSlices(
                        "今天天氣很好",
                        "今天天氣真的很好"));

        assertEquals(
                Collections.singletonList("🙂"),
                extractHighlightSlices(
                        "hello world",
                        "hello world 🙂"));
    }

    @Test
    public void diffHighlighterSuppressesFullTranslationButKeepsShortWordFixes() {
        assertTrue(CustomAiDiffHighlighter.computeHighlights(
                "bhai kal sham ko milte hain",
                "Let's meet tomorrow evening, bro.").isEmpty());

        assertEquals(
                Collections.singletonList("hello"),
                extractHighlightSlices("helo", "hello"));
    }

    @Test
    public void diffHighlighterBuildsSpansAndFailsClosedOnHugeInputs() {
        Context context = RuntimeEnvironment.getApplication();
        CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(context);
        String original = "he go home";
        String suggestion = "He went home.";

        List<CustomAiDiffHighlighter.HighlightRange> ranges =
                CustomAiDiffHighlighter.computeHighlights(original, suggestion);
        CharSequence tinted = CustomAiDiffHighlighter.buildTintedText(
                suggestion, ranges, palette.diffHighlightText);
        assertTrue(tinted instanceof Spanned);
        ForegroundColorSpan[] fgSpans = ((Spanned) tinted).getSpans(
                0, tinted.length(), ForegroundColorSpan.class);
        assertEquals(2, fgSpans.length);

        CharSequence preview = CustomAiDiffHighlighter.buildInlinePreviewText(
                original, suggestion, palette);
        assertTrue(preview instanceof Spanned);
        BackgroundColorSpan[] bgSpans = ((Spanned) preview).getSpans(
                0, preview.length(), BackgroundColorSpan.class);
        assertEquals(2, bgSpans.length);

        // Large-input safety cap should fail closed without throwing.
        StringBuilder hugeOrig = new StringBuilder();
        StringBuilder hugeSugg = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            hugeOrig.append("orig").append(i).append(' ');
            hugeSugg.append("sugg").append(i).append(' ');
        }
        assertTrue(CustomAiDiffHighlighter.computeHighlights(
                hugeOrig.toString(), hugeSugg.toString()).isEmpty());
    }

    @Test
    public void highlightDiffsSettingDefaultsToTrueAndPersists() {
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(GboardCustomAiWriterSettings.snapshot(context).highlightDiffs);
        assertTrue(GboardCustomAiWriterSettings.setHighlightDiffs(context, false));
        assertFalse(GboardCustomAiWriterSettings.snapshot(context).highlightDiffs);
        assertTrue(GboardCustomAiWriterSettings.setHighlightDiffs(context, true));
        assertTrue(GboardCustomAiWriterSettings.snapshot(context).highlightDiffs);
    }

    @Test
    public void vocabularyGeminiClientParsesOptionalDescriptionsAndDeduplicates() throws Exception {
        final List<String> capturedBodies = new ArrayList<String>();
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, Map<String, String> headers,
                    String body, GeminiApiClient.CancellationHandle cancellation) {
                capturedBodies.add(body);
                return new GeminiApiClient.HttpResponse(200,
                        "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                                + "\"{\\\"items\\\":["
                                + "{\\\"word\\\":\\\"persuade\\\",\\\"description\\\":\\\"Convince someone with reasoning.\\\"},"
                                + "{\\\"word\\\":\\\"Persuade\\\",\\\"description\\\":\\\"Duplicate casing\\\"},"
                                + "{\\\"word\\\":\\\"coax\\\",\\\"description\\\":\\\"\\\"},"
                                + "{\\\"word\\\":\\\"convince\\\"}"
                                + "]}\"}]}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, Map<String, String> headers,
                    GeminiApiClient.CancellationHandle cancellation) {
                return new GeminiApiClient.HttpResponse(200, "{}");
            }
        });

        AiProviderCatalog.ProviderSpec gemini =
                AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
        GeminiApiClient.VocabularyResult result = client.searchVocabulary(
                gemini,
                gemini.defaultBaseUrl,
                "test-key",
                "gemini-2.5-flash-lite",
                GboardCustomAiWriterSettings.DEFAULT_VOCABULARY_PROMPT,
                "kisi ko manana",
                GboardCustomAiWriterSettings.THINKING_OFF,
                null);

        assertTrue(result.success);
        assertEquals(3, result.items.size());
        assertEquals("persuade", result.items.get(0).word);
        assertTrue(result.items.get(0).hasDescription());
        assertEquals("Convince someone with reasoning.", result.items.get(0).description);
        assertEquals("coax", result.items.get(1).word);
        assertFalse(result.items.get(1).hasDescription());
        assertEquals("convince", result.items.get(2).word);
        assertFalse(result.items.get(2).hasDescription());

        JSONObject sent = new JSONObject(capturedBodies.get(0));
        assertTrue(sent.has("system_instruction"));
        assertEquals("application/json",
                sent.getJSONObject("generationConfig").getString("responseMimeType"));
    }

    @Test
    public void vocabularyOpenAiClientStripsThinkRetriesAndHandlesPlainLines() {
        final int[] attempts = {0};
        GeminiApiClient client = new GeminiApiClient(new GeminiApiClient.Transport() {
            @Override
            public GeminiApiClient.HttpResponse postJson(String url, Map<String, String> headers,
                    String body, GeminiApiClient.CancellationHandle cancellation) {
                attempts[0]++;
                if (attempts[0] == 1) {
                    return new GeminiApiClient.HttpResponse(400,
                            "{\"error\":{\"message\":\"response_format unsupported\"}}");
                }
                return new GeminiApiClient.HttpResponse(200,
                        "{\"choices\":[{\"message\":{\"content\":"
                                + "\"<think>thinking about synonyms</think>"
                                + "1. resilient — recovers quickly from hardship\\n"
                                + "2. tenacious\"}}]}");
            }

            @Override
            public GeminiApiClient.HttpResponse get(String url, Map<String, String> headers,
                    GeminiApiClient.CancellationHandle cancellation) {
                return new GeminiApiClient.HttpResponse(200, "{}");
            }
        });

        AiProviderCatalog.ProviderSpec nvidia =
                AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_NVIDIA);
        GeminiApiClient.VocabularyResult result = client.searchVocabulary(
                nvidia,
                nvidia.defaultBaseUrl,
                "nvapi-key",
                "meta/llama-3.3-70b-instruct",
                "",
                "strong",
                GboardCustomAiWriterSettings.THINKING_OFF,
                null);

        assertEquals(2, attempts[0]);
        assertTrue(result.success);
        assertEquals(2, result.items.size());
        assertEquals("resilient", result.items.get(0).word);
        assertEquals("recovers quickly from hardship", result.items.get(0).description);
        assertEquals("tenacious", result.items.get(1).word);
        assertFalse(result.items.get(1).hasDescription());
    }

    @Test
    public void vocabularySettingsDefaultPersistAndReset() {
        Context context = RuntimeEnvironment.getApplication();
        GboardCustomAiWriterSettings.Snapshot initial =
                GboardCustomAiWriterSettings.snapshot(context);
        assertTrue(initial.showVocabularyButton);
        assertEquals(GboardCustomAiWriterSettings.DEFAULT_VOCABULARY_PROMPT,
                initial.vocabularyPrompt);

        assertTrue(GboardCustomAiWriterSettings.setShowVocabularyButton(context, false));
        assertTrue(GboardCustomAiWriterSettings.setVocabularyPrompt(
                context, "Suggest formal business English words only."));
        GboardCustomAiWriterSettings.Snapshot updated =
                GboardCustomAiWriterSettings.snapshot(context);
        assertFalse(updated.showVocabularyButton);
        assertEquals("Suggest formal business English words only.", updated.vocabularyPrompt);

        assertTrue(GboardCustomAiWriterSettings.setShowVocabularyButton(context, true));
        assertTrue(GboardCustomAiWriterSettings.resetVocabularyPromptToDefault(context));
        GboardCustomAiWriterSettings.Snapshot reset =
                GboardCustomAiWriterSettings.snapshot(context);
        assertTrue(reset.showVocabularyButton);
        assertEquals(GboardCustomAiWriterSettings.DEFAULT_VOCABULARY_PROMPT,
                reset.vocabularyPrompt);
    }

    @Test
    public void vocabularyCommitAndUndoSupportsReplaceAndInsert() {
        Context context = RuntimeEnvironment.getApplication();
        android.widget.EditText hostField = new android.widget.EditText(context);
        hostField.setText("I am happy today");
        hostField.setSelection(5, 10); // "happy" selected
        android.view.inputmethod.InputConnection ic =
                new android.view.inputmethod.BaseInputConnection(hostField, true) {
                    @Override
                    public android.text.Editable getEditable() {
                        return hostField.getText();
                    }
                };
        EditorInfo info = new EditorInfo();
        info.inputType = InputType.TYPE_CLASS_TEXT;

        // Capturing selection immediately collapses host selection (dismissing host ActionMode).
        CustomAiEditorBridge.VocabularySelectionCapture capture =
                CustomAiEditorBridge.captureAndClearSelection(ic, info);
        assertEquals("happy", capture.query);
        assertEquals(10, hostField.getSelectionStart());
        assertEquals(10, hostField.getSelectionEnd());
        assertTrue(ic.getSelectedText(0) == null);

        // Accepting suggestion still atomically replaces the originally selected word mid-sentence.
        CustomAiEditorBridge bridge = new CustomAiEditorBridge();
        CustomAiEditorBridge.UndoRecord replaceUndo =
                bridge.commitVocabularyWord(ic, capture, "ecstatic");
        assertEquals("I am ecstatic today", hostField.getText().toString());
        assertTrue(CustomAiEditorBridge.undoOnConnection(ic, replaceUndo));
        assertEquals("I am happy today", hostField.getText().toString());

        // Trailing space inside selection is preserved cleanly on replace.
        hostField.setText("I am happy today");
        hostField.setSelection(5, 11); // "happy " selected
        CustomAiEditorBridge.VocabularySelectionCapture spaceCapture =
                CustomAiEditorBridge.captureAndClearSelection(ic, info);
        assertEquals("happy", spaceCapture.query);
        assertEquals(" ", spaceCapture.trailingSpaces);
        bridge.commitVocabularyWord(ic, spaceCapture, "joyful");
        assertEquals("I am joyful today", hostField.getText().toString());

        // Insert without selection at end of text.
        hostField.setText("I feel ");
        hostField.setSelection(7);
        assertTrue(CustomAiEditorBridge.captureAndClearSelection(ic, info) == null);
        CustomAiEditorBridge.UndoRecord insertUndo =
                bridge.commitVocabularyWord(ic, null, "serene");
        assertEquals("I feel serene", hostField.getText().toString());
        assertTrue(CustomAiEditorBridge.undoOnConnection(ic, insertUndo));
        assertEquals("I feel ", hostField.getText().toString());
    }

    @Test
    public void vocabularyInsertsAndReplacesInsideActiveNotesFieldWithoutTouchingHost() {
        Context context = RuntimeEnvironment.getApplication();
        android.widget.EditText hostField = new android.widget.EditText(context);
        hostField.setText("Main chat message");
        hostField.setSelection(hostField.length());
        android.view.inputmethod.InputConnection hostIc =
                new android.view.inputmethod.BaseInputConnection(hostField, true) {
                    @Override
                    public android.text.Editable getEditable() {
                        return hostField.getText();
                    }
                };

        dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText notesField =
                new dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText(context, 0xFF4285F4);
        notesField.setText("My note is very ");
        notesField.setSelection(notesField.length());

        dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText vocabSearch =
                new dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText(context, 0xFF34A853);

        try {
            // 1. Notes is active and wraps hostIc.
            android.view.inputmethod.InputConnection routed =
                    dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                            .wrap(hostIc);
            dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                    .attachEditorField(notesField, null, null);

            // 2. Vocabulary snapshots Notes, attaches search bar, then restores Notes on accept.
            dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter.ActiveFieldState
                    savedNotes = dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                    .snapshotActiveField();
            assertTrue(savedNotes != null);
            dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                    .attachEditorField(vocabSearch, null, null);
            routed.commitText("good", 1);
            assertEquals("good", vocabSearch.getText().toString());
            assertEquals("My note is very ", notesField.getText().toString());
            assertEquals("Main chat message", hostField.getText().toString());

            assertTrue(dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                    .restoreActiveField(savedNotes, false));

            // 3. Committing a Vocabulary word inserts into Notes and leaves main host untouched.
            CustomAiEditorBridge bridge = new CustomAiEditorBridge();
            CustomAiEditorBridge.UndoRecord insertUndo =
                    bridge.commitVocabularyWord(savedNotes.inputConnection, null, "splendid");
            assertTrue(insertUndo != null);
            assertEquals("My note is very splendid", notesField.getText().toString());
            assertEquals("Main chat message", hostField.getText().toString());

            // 4. Selecting a word inside Notes before opening Vocabulary replaces it inside Notes.
            notesField.setSelection(16, 24); // "splendid"
            CustomAiEditorBridge.VocabularySelectionCapture notesSelection =
                    CustomAiEditorBridge.captureAndClearSelection(
                            savedNotes.inputConnection, savedNotes.editorInfo, false);
            assertTrue(notesSelection != null);
            assertEquals("splendid", notesSelection.query);
            CustomAiEditorBridge.UndoRecord replaceUndo = bridge.commitVocabularyWord(
                    savedNotes.inputConnection, notesSelection, "remarkable");
            assertTrue(replaceUndo != null);
            assertEquals("My note is very remarkable", notesField.getText().toString());
            assertEquals("Main chat message", hostField.getText().toString());
            assertTrue(CustomAiEditorBridge.undoOnConnection(routed, replaceUndo));
            assertEquals("My note is very splendid", notesField.getText().toString());
        } finally {
            dev.jason.gboardpatches.extension.keyboardnotes.NotesInputConnectionRouter
                    .clearEditorField();
        }
    }

    @Test
    public void inImeEditTextDetectsOverhangingSelectionHandlesBelowSingleLineBounds() {
        org.robolectric.android.controller.ActivityController<android.app.Activity> activity =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText field =
                new dev.jason.gboardpatches.extension.keyboardnotes.InImeEditText(
                        activity.get(), 0xFF34A853);
        field.setSingleLine(true);
        field.setPadding(4, 6, 4, 6);
        field.setText("eloquent synonym search");
        activity.get().setContentView(field,
                new android.view.ViewGroup.LayoutParams(400, 36));
        activity.visible();
        field.setActiveField(true);
        field.setSelection(0, 8); // "eloquent"

        android.graphics.RectF bounds = new android.graphics.RectF();
        assertTrue(field.computeSelectionBoundsInView(bounds));
        // Overhanging teardrop bulb directly below the text line (even past field height=36) must hit.
        assertTrue(field.isPointOnSelectionHandle(bounds.right + 4f, bounds.bottom + 10f));
        assertFalse(field.isPointOnSelectionHandle(390f, 180f));
    }

    private static List<String> extractHighlightSlices(String original, String suggestion) {
        List<CustomAiDiffHighlighter.HighlightRange> ranges =
                CustomAiDiffHighlighter.computeHighlights(original, suggestion);
        List<String> slices = new ArrayList<String>(ranges.size());
        for (CustomAiDiffHighlighter.HighlightRange range : ranges) {
            slices.add(suggestion.substring(range.start, range.end));
        }
        return slices;
    }
}
