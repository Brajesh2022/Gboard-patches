package dev.jason.gboardpatches.extension.customaiwriter;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardRestartPendingChanges;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/** Native Material 3 Expressive settings screen for Custom AI Writing Tools. */
public final class GboardCustomAiWriterSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final ExecutorService SETTINGS_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "gboard-custom-ai-settings");
                thread.setDaemon(true);
                return thread;
            });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private volatile String lastConnectionStatus = "";
    private final Map<String, List<String>> fetchedModelsByProvider =
            new ConcurrentHashMap<String, List<String>>();

    public GboardCustomAiWriterSettingsFeature(Context context) {
        this.context = context;
    }

    @Override
    public String getEntryTitle() {
        return text(R.string.gboard_custom_ai_title);
    }

    @Override
    public String getEntrySummary() {
        return text(R.string.gboard_custom_ai_summary);
    }

    @Override
    public boolean isAvailable(Context hostContext) {
        return GboardPatchesFeatureAvailability.hasFeature(
                hostContext,
                GboardPatchesFeatureAvailability.FEATURE_CUSTOM_AI_WRITER);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            return buildSettingsScreen(host);
        } catch (Throwable ignored) {
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(),
                    text(R.string.gboard_patches_header_badge),
                    getEntryTitle(),
                    "",
                    Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                            getEntryTitle(),
                            text(R.string.gboard_custom_ai_error),
                            GboardPatchesSettingsContract.StatusTone.WARNING)),
                    Collections.<GboardPatchesSettingsContract.Section>emptyList());
        }
    }

    private GboardPatchesSettingsContract.Screen buildSettingsScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context owner = host.getContext();
        GboardCustomAiWriterSettings.Snapshot snap = GboardCustomAiWriterSettings.snapshot(owner);
        observeToolbarSignature(snap);
        boolean enabled = snap.enabled;
        AiProviderCatalog.ProviderSpec provider = snap.providerSpec;

        List<GboardPatchesSettingsContract.Section> sections =
                new ArrayList<GboardPatchesSettingsContract.Section>();

        // 1. Master toggle
        List<GboardPatchesSettingsContract.Row> masterRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        masterRows.add(new GboardPatchesSettingsContract.ToggleRow(
                getEntryTitle(),
                text(R.string.gboard_custom_ai_master_summary),
                true,
                enabled,
                value -> GboardCustomAiWriterSettings.setEnabled(owner, value))
                .setRestartRequired(GboardCustomAiWriterSettings.KEY_ENABLED)
                .setMasterToggle(true));
        sections.add(new GboardPatchesSettingsContract.Section(null, masterRows));

        // 2. AI Provider & Connection section
        List<GboardPatchesSettingsContract.Row> apiRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();

        apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_provider_title),
                text(R.string.gboard_custom_ai_provider_summary),
                provider.displayName,
                enabled,
                () -> openProviderPicker(host, owner, provider.id)));

        if (provider.isCustom()) {
            apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                    text(R.string.gboard_custom_ai_base_url_title),
                    text(R.string.gboard_custom_ai_base_url_summary),
                    snap.customBaseUrl.isEmpty()
                            ? text(R.string.gboard_custom_ai_not_set) : snap.customBaseUrl,
                    enabled,
                    () -> GboardPatchesSettingsContract.showTextInputDialog(
                            host,
                            text(R.string.gboard_custom_ai_base_url_title),
                            "https://api.example.com/v1",
                            snap.customBaseUrl,
                            entered -> {
                                GboardCustomAiWriterSettings.setCustomBaseUrl(owner, entered);
                                lastConnectionStatus = "";
                                GboardPatchesSettingsContract.refresh(host);
                            })));
        }

        String maskedKey = GboardCustomAiWriterSettings.maskApiKey(snap.apiKey);
        String keyFallback = provider.requiresApiKey
                ? text(R.string.gboard_custom_ai_not_set)
                : text(R.string.gboard_custom_ai_optional);
        apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_api_key_title),
                text(R.string.gboard_custom_ai_api_key_summary),
                maskedKey.isEmpty() ? keyFallback : maskedKey,
                enabled,
                () -> openApiKeyDialog(host, owner, provider, snap.apiKey)));

        apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_model_title),
                text(R.string.gboard_custom_ai_model_summary),
                snap.model,
                enabled,
                () -> openModelPicker(host, owner, provider, snap.model)));

        if (provider.supportsModelFetch) {
            apiRows.add(new GboardPatchesSettingsContract.CommandRow(
                    text(R.string.gboard_custom_ai_fetch_models_title),
                    text(R.string.gboard_custom_ai_fetch_models_summary),
                    enabled,
                    () -> fetchModels(host, owner, snap)));
        }

        String testSummary = lastConnectionStatus.isEmpty()
                ? text(R.string.gboard_custom_ai_test_summary)
                : lastConnectionStatus;
        apiRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_custom_ai_test_title),
                testSummary,
                enabled,
                () -> testConnection(host, snap)));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_custom_ai_section_api), apiRows));

        // 3. Writing tools section (inline drag-and-drop list + add/reset)
        List<GboardPatchesSettingsContract.Row> promptRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        final List<CustomAiPrompt> prompts = snap.prompts;
        promptRows.add(new GboardPatchesSettingsContract.CustomViewRow(featureHost ->
                new CustomAiDraggableToolsView(
                        featureHost.getContext(),
                        prompts,
                        enabled,
                        text(R.string.gboard_custom_ai_tool_toolbar_menu),
                        text(R.string.gboard_custom_ai_tool_collective_only),
                        text(R.string.gboard_custom_ai_tool_hide_unchanged),
                        new CustomAiDraggableToolsView.Listener() {
                            @Override
                            public void onToolClicked(int index) {
                                List<CustomAiPrompt> latest =
                                        GboardCustomAiWriterSettings.snapshot(owner).prompts;
                                openPromptEditor(host, owner, latest, index);
                            }

                            @Override
                            public void onToolsReordered(List<CustomAiPrompt> reordered) {
                                GboardCustomAiWriterSettings.savePrompts(owner, reordered);
                                markToolbarRestartPending(owner);
                            }
                        })));
        if (prompts.size() < GboardCustomAiWriterSettings.MAX_PROMPTS) {
            promptRows.add(new GboardPatchesSettingsContract.CommandRow(
                    text(R.string.gboard_custom_ai_add_tool_title),
                    text(R.string.gboard_custom_ai_add_tool_summary),
                    enabled,
                    () -> {
                        List<CustomAiPrompt> latest =
                                GboardCustomAiWriterSettings.snapshot(owner).prompts;
                        openPromptEditor(host, owner, latest, -1);
                    }));
        }
        promptRows.add(new GboardPatchesSettingsContract.DangerRow(
                text(R.string.gboard_custom_ai_reset_tools_title),
                text(R.string.gboard_custom_ai_reset_tools_summary),
                enabled,
                () -> {
                    GboardCustomAiWriterSettings.resetPromptsToDefaults(owner);
                    markToolbarRestartPending(owner);
                    GboardPatchesSettingsContract.refresh(host);
                },
                text(R.string.gboard_custom_ai_reset_tools_title),
                text(R.string.gboard_custom_ai_reset_tools_confirm)));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_custom_ai_section_tools),
                text(R.string.gboard_custom_ai_tools_drag_hint),
                GboardPatchesSettingsContract.SectionStyle.DEFAULT,
                promptRows));

        // 4. Behavior section
        List<GboardPatchesSettingsContract.Row> behaviorRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        behaviorRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_custom_ai_collective_title),
                text(R.string.gboard_custom_ai_collective_summary),
                enabled,
                snap.showCollectiveButton,
                value -> GboardCustomAiWriterSettings.setShowCollectiveButton(owner, value))
                .setRestartRequired(GboardCustomAiWriterSettings.KEY_SHOW_COLLECTIVE_BUTTON));

        behaviorRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_custom_ai_vocabulary_button_title),
                text(R.string.gboard_custom_ai_vocabulary_button_summary),
                enabled,
                snap.showVocabularyButton,
                value -> GboardCustomAiWriterSettings.setShowVocabularyButton(owner, value))
                .setRestartRequired(GboardCustomAiWriterSettings.KEY_SHOW_VOCABULARY_BUTTON));

        boolean vocabCustomized = !GboardCustomAiWriterSettings.DEFAULT_VOCABULARY_PROMPT
                .equals(snap.vocabularyPrompt);
        behaviorRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_vocabulary_prompt_title),
                text(R.string.gboard_custom_ai_vocabulary_prompt_summary),
                vocabCustomized
                        ? text(R.string.gboard_custom_ai_vocabulary_prompt_customized)
                        : text(R.string.gboard_custom_ai_vocabulary_prompt_default),
                enabled,
                () -> openVocabularyPromptEditor(host, owner, snap.vocabularyPrompt)));

        String feedbackLabel = GboardCustomAiWriterSettings.FEEDBACK_SILENT.equals(
                snap.noChangeFeedbackMode)
                ? text(R.string.gboard_custom_ai_feedback_silent)
                : text(R.string.gboard_custom_ai_feedback_subtle);
        behaviorRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_feedback_title),
                text(R.string.gboard_custom_ai_feedback_summary),
                feedbackLabel,
                enabled,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host,
                        text(R.string.gboard_custom_ai_feedback_title),
                        new String[]{
                                text(R.string.gboard_custom_ai_feedback_subtle),
                                text(R.string.gboard_custom_ai_feedback_silent)
                        },
                        new String[]{
                                GboardCustomAiWriterSettings.FEEDBACK_SUBTLE_PILL,
                                GboardCustomAiWriterSettings.FEEDBACK_SILENT
                        },
                        snap.noChangeFeedbackMode,
                        null,
                        null,
                        selected -> {
                            GboardCustomAiWriterSettings.setNoChangeFeedbackMode(owner, selected);
                            GboardPatchesSettingsContract.refresh(host);
                        })));

        behaviorRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_custom_ai_undo_title),
                text(R.string.gboard_custom_ai_undo_summary),
                enabled,
                snap.showUndoChip,
                value -> GboardCustomAiWriterSettings.setShowUndoChip(owner, value)));

        behaviorRows.add(new GboardPatchesSettingsContract.SwitchRow(
                text(R.string.gboard_custom_ai_highlight_diffs_title),
                text(R.string.gboard_custom_ai_highlight_diffs_summary),
                enabled,
                snap.highlightDiffs,
                value -> GboardCustomAiWriterSettings.setHighlightDiffs(owner, value)));

        if (provider.isGemini()) {
            String thinkingLabel = GboardCustomAiWriterSettings.THINKING_AUTO.equals(
                    snap.thinkingMode)
                    ? text(R.string.gboard_custom_ai_thinking_auto)
                    : text(R.string.gboard_custom_ai_thinking_off);
            behaviorRows.add(new GboardPatchesSettingsContract.SelectorRow(
                    text(R.string.gboard_custom_ai_thinking_title),
                    text(R.string.gboard_custom_ai_thinking_summary),
                    thinkingLabel,
                    enabled,
                    () -> GboardPatchesSettingsContract.showChoiceDialog(
                            host,
                            text(R.string.gboard_custom_ai_thinking_title),
                            new String[]{
                                    text(R.string.gboard_custom_ai_thinking_off),
                                    text(R.string.gboard_custom_ai_thinking_auto)
                            },
                            new String[]{
                                    GboardCustomAiWriterSettings.THINKING_OFF,
                                    GboardCustomAiWriterSettings.THINKING_AUTO
                            },
                            snap.thinkingMode,
                            null,
                            null,
                            selected -> {
                                GboardCustomAiWriterSettings.setThinkingMode(owner, selected);
                                GboardPatchesSettingsContract.refresh(host);
                            })));
        }

        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_custom_ai_section_behavior), behaviorRows));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                text(R.string.gboard_patches_header_badge),
                getEntryTitle(),
                getEntrySummary(),
                Collections.<GboardPatchesSettingsContract.StatusBlock>emptyList(),
                sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    private void openProviderPicker(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, String currentProviderId) {
        List<AiProviderCatalog.ProviderSpec> providers = AiProviderCatalog.all();
        String[] labels = new String[providers.size()];
        String[] values = new String[providers.size()];
        for (int i = 0; i < providers.size(); i++) {
            labels[i] = providers.get(i).displayName;
            values[i] = providers.get(i).id;
        }
        GboardPatchesSettingsContract.showChoiceDialog(
                host,
                text(R.string.gboard_custom_ai_provider_title),
                labels,
                values,
                currentProviderId,
                null,
                null,
                selected -> {
                    GboardCustomAiWriterSettings.setProvider(owner, selected);
                    lastConnectionStatus = "";
                    GboardPatchesSettingsContract.refresh(host);
                });
    }

    private void openApiKeyDialog(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, AiProviderCatalog.ProviderSpec provider, String currentKey) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.showApiKeyDialog(
                        activity,
                        provider,
                        currentKey,
                        value -> {
                            GboardCustomAiWriterSettings.setApiKey(owner, provider.id, value);
                            lastConnectionStatus = "";
                            GboardPatchesSettingsContract.refresh(host);
                        },
                        onDismiss));
    }

    private void openModelPicker(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, AiProviderCatalog.ProviderSpec provider, String currentModel) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        Set<String> choices = new LinkedHashSet<String>();
        choices.addAll(provider.presetModels);
        List<String> fetched = fetchedModelsByProvider.get(provider.id);
        if (fetched != null) {
            choices.addAll(fetched);
        }
        if (currentModel != null && !currentModel.isEmpty()) {
            choices.add(currentModel);
        }
        List<String> orderedChoices = new ArrayList<String>(choices);

        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.showModelPickerDialog(
                        activity,
                        provider.displayName,
                        orderedChoices,
                        currentModel,
                        selected -> {
                            GboardCustomAiWriterSettings.setModel(owner, provider.id, selected);
                            lastConnectionStatus = "";
                            GboardPatchesSettingsContract.refresh(host);
                        },
                        () -> GboardPatchesSettingsContract.showTextInputDialog(
                                host,
                                text(R.string.gboard_custom_ai_model_custom),
                                provider.defaultModel,
                                currentModel,
                                entered -> {
                                    if (entered != null && !entered.trim().isEmpty()) {
                                        GboardCustomAiWriterSettings.setModel(
                                                owner, provider.id, entered);
                                        lastConnectionStatus = "";
                                        GboardPatchesSettingsContract.refresh(host);
                                    }
                                }),
                        onDismiss));
    }

    private void fetchModels(GboardPatchesSettingsContract.FeatureHost host, Context owner,
            GboardCustomAiWriterSettings.Snapshot snap) {
        if (snap.providerSpec.requiresApiKey && snap.apiKey.isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_key));
            return;
        }
        if (snap.effectiveBaseUrl.isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_url));
            return;
        }
        GboardPatchesSettingsContract.showMessage(
                host, text(R.string.gboard_custom_ai_fetching_models));
        SETTINGS_EXECUTOR.execute(() -> {
            GeminiApiClient.ModelsResult result = new GeminiApiClient().fetchModels(
                    snap.providerSpec, snap.effectiveBaseUrl, snap.apiKey, null);
            MAIN.post(() -> {
                if (!result.success) {
                    GboardPatchesSettingsContract.showMessage(host, result.errorMessage);
                    return;
                }
                if (result.models.isEmpty()) {
                    GboardPatchesSettingsContract.showMessage(
                            host, text(R.string.gboard_custom_ai_no_models));
                    return;
                }
                fetchedModelsByProvider.put(snap.providerId, result.models);
                openModelPicker(host, owner, snap.providerSpec, snap.model);
            });
        });
    }

    private void testConnection(GboardPatchesSettingsContract.FeatureHost host,
            GboardCustomAiWriterSettings.Snapshot snap) {
        if (snap.providerSpec.requiresApiKey && snap.apiKey.isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_key));
            return;
        }
        if (snap.effectiveBaseUrl.isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_url));
            return;
        }
        lastConnectionStatus = text(R.string.gboard_custom_ai_testing);
        GboardPatchesSettingsContract.refresh(host);
        SETTINGS_EXECUTOR.execute(() -> {
            GeminiApiClient.GenerationResult result = new GeminiApiClient().testConnection(
                    snap.providerSpec, snap.effectiveBaseUrl, snap.apiKey, snap.model);
            MAIN.post(() -> {
                if (result.success) {
                    lastConnectionStatus = "Connected (" + snap.providerSpec.displayName
                            + ") · " + result.latencyMs + " ms";
                } else {
                    lastConnectionStatus = result.errorMessage;
                }
                GboardPatchesSettingsContract.showMessage(host, lastConnectionStatus);
                GboardPatchesSettingsContract.refresh(host);
            });
        });
    }

    private void openVocabularyPromptEditor(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, String currentPrompt) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.showVocabularyPromptDialog(
                        activity,
                        currentPrompt,
                        edited -> {
                            GboardCustomAiWriterSettings.setVocabularyPrompt(owner, edited);
                            GboardPatchesSettingsContract.refresh(host);
                        },
                        () -> {
                            GboardCustomAiWriterSettings.resetVocabularyPromptToDefault(owner);
                            GboardPatchesSettingsContract.refresh(host);
                        },
                        onDismiss));
    }

    private void openPromptEditor(GboardPatchesSettingsContract.FeatureHost host, Context owner,
            List<CustomAiPrompt> currentPrompts, int promptIndex) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        final boolean isNew = promptIndex < 0 || promptIndex >= currentPrompts.size();
        final CustomAiPrompt existing = isNew ? null : currentPrompts.get(promptIndex);
        boolean canDelete = !isNew && currentPrompts.size() > 1;

        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.show(
                        activity,
                        existing,
                        canDelete,
                        new CustomAiPromptEditorDialog.Callbacks() {
                            @Override
                            public void onSave(CustomAiPrompt edited,
                                    boolean toolbarRegistrationChanged) {
                                List<CustomAiPrompt> updated =
                                        new ArrayList<CustomAiPrompt>(currentPrompts);
                                if (isNew) {
                                    updated.add(edited);
                                } else {
                                    updated.set(promptIndex, edited);
                                }
                                GboardCustomAiWriterSettings.savePrompts(owner, updated);
                                if (toolbarRegistrationChanged) {
                                    markToolbarRestartPending(owner);
                                }
                                GboardPatchesSettingsContract.refresh(host);
                            }

                            @Override
                            public void onDelete() {
                                if (isNew || currentPrompts.size() <= 1) {
                                    return;
                                }
                                boolean wasInToolbar = existing.availableInToolbarMenu;
                                List<CustomAiPrompt> updated =
                                        new ArrayList<CustomAiPrompt>(currentPrompts);
                                updated.remove(promptIndex);
                                GboardCustomAiWriterSettings.savePrompts(owner, updated);
                                if (wasInToolbar) {
                                    markToolbarRestartPending(owner);
                                }
                                GboardPatchesSettingsContract.refresh(host);
                            }
                        },
                        onDismiss));
    }

    private static void markToolbarRestartPending(Context context) {
        try {
            observeToolbarSignature(GboardCustomAiWriterSettings.snapshot(context));
        } catch (Throwable ignored) {
            // Best-effort restart hint.
        }
    }

    private static void observeToolbarSignature(GboardCustomAiWriterSettings.Snapshot snap) {
        StringBuilder signature = new StringBuilder();
        for (CustomAiPrompt prompt : snap.toolbarMenuPrompts()) {
            signature.append(prompt.id).append('|')
                    .append(prompt.name).append('|')
                    .append(prompt.iconKey).append(';');
        }
        GboardRestartPendingChanges.observe(
                GboardCustomAiWriterSettings.KEY_PROMPTS_JSON,
                signature.toString(),
                "");
    }

    private String text(int id) {
        return GboardSettingsText.get(context, id);
    }
}
