package dev.jason.gboardpatches.extension.customaiwriter;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
    private static final String CUSTOM_MODEL_SENTINEL = "__custom_model__";
    private static final ExecutorService SETTINGS_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "gboard-custom-ai-settings");
                thread.setDaemon(true);
                return thread;
            });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private volatile String lastConnectionStatus = "";
    private volatile List<String> fetchedModels = Collections.emptyList();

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

        // 2. Gemini API section
        List<GboardPatchesSettingsContract.Row> apiRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        String maskedKey = GboardCustomAiWriterSettings.maskApiKey(snap.apiKey);
        apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_api_key_title),
                text(R.string.gboard_custom_ai_api_key_summary),
                maskedKey.isEmpty() ? text(R.string.gboard_custom_ai_not_set) : maskedKey,
                enabled,
                () -> openApiKeyDialog(host, owner, snap.apiKey)));

        apiRows.add(new GboardPatchesSettingsContract.SelectorRow(
                text(R.string.gboard_custom_ai_model_title),
                text(R.string.gboard_custom_ai_model_summary),
                snap.model,
                enabled,
                () -> openModelPicker(host, owner, snap.model)));

        apiRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_custom_ai_fetch_models_title),
                text(R.string.gboard_custom_ai_fetch_models_summary),
                enabled,
                () -> fetchModels(host, owner, snap.apiKey, snap.model)));

        String testSummary = lastConnectionStatus.isEmpty()
                ? text(R.string.gboard_custom_ai_test_summary)
                : lastConnectionStatus;
        apiRows.add(new GboardPatchesSettingsContract.CommandRow(
                text(R.string.gboard_custom_ai_test_title),
                testSummary,
                enabled,
                () -> testConnection(host, owner, snap.apiKey, snap.model)));
        sections.add(new GboardPatchesSettingsContract.Section(
                text(R.string.gboard_custom_ai_section_api), apiRows));

        // 3. Writing tools (prompts) section
        List<GboardPatchesSettingsContract.Row> promptRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        List<CustomAiPrompt> prompts = snap.prompts;
        for (int index = 0; index < prompts.size(); index++) {
            final int promptIndex = index;
            final CustomAiPrompt prompt = prompts.get(index);
            CustomAiIconCatalog.Entry iconEntry = CustomAiIconCatalog.resolve(prompt.iconKey);
            String summary = describePrompt(prompt);
            promptRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    prompt.name,
                    summary,
                    iconEntry.shortLabel,
                    enabled,
                    () -> openPromptEditor(host, owner, prompts, promptIndex)));
        }
        if (prompts.size() < GboardCustomAiWriterSettings.MAX_PROMPTS) {
            promptRows.add(new GboardPatchesSettingsContract.CommandRow(
                    text(R.string.gboard_custom_ai_add_tool_title),
                    text(R.string.gboard_custom_ai_add_tool_summary),
                    enabled,
                    () -> openPromptEditor(host, owner, prompts, -1)));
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
                text(R.string.gboard_custom_ai_section_tools), promptRows));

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

        String thinkingLabel = GboardCustomAiWriterSettings.THINKING_AUTO.equals(snap.thinkingMode)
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

    private void openApiKeyDialog(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, String currentKey) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.showApiKeyDialog(
                        activity,
                        currentKey,
                        value -> {
                            GboardCustomAiWriterSettings.setApiKey(owner, value);
                            lastConnectionStatus = "";
                            GboardPatchesSettingsContract.refresh(host);
                        },
                        onDismiss));
    }

    private void openModelPicker(GboardPatchesSettingsContract.FeatureHost host,
            Context owner, String currentModel) {
        Set<String> choices = new LinkedHashSet<String>();
        choices.addAll(GboardCustomAiWriterSettings.PRESET_MODELS);
        choices.addAll(fetchedModels);
        if (currentModel != null && !currentModel.isEmpty()) {
            choices.add(currentModel);
        }
        List<String> labelsList = new ArrayList<String>(choices);
        List<String> valuesList = new ArrayList<String>(choices);
        labelsList.add(text(R.string.gboard_custom_ai_model_custom));
        valuesList.add(CUSTOM_MODEL_SENTINEL);

        String[] labels = labelsList.toArray(new String[0]);
        String[] values = valuesList.toArray(new String[0]);

        GboardPatchesSettingsContract.showChoiceDialog(
                host,
                text(R.string.gboard_custom_ai_model_title),
                labels,
                values,
                currentModel,
                CUSTOM_MODEL_SENTINEL,
                () -> GboardPatchesSettingsContract.showTextInputDialog(
                        host,
                        text(R.string.gboard_custom_ai_model_custom),
                        GboardCustomAiWriterSettings.DEFAULT_MODEL,
                        currentModel,
                        entered -> {
                            if (entered != null && !entered.trim().isEmpty()) {
                                GboardCustomAiWriterSettings.setModel(owner, entered);
                                lastConnectionStatus = "";
                                GboardPatchesSettingsContract.refresh(host);
                            }
                        }),
                selected -> {
                    GboardCustomAiWriterSettings.setModel(owner, selected);
                    lastConnectionStatus = "";
                    GboardPatchesSettingsContract.refresh(host);
                });
    }

    private void fetchModels(GboardPatchesSettingsContract.FeatureHost host, Context owner,
            String apiKey, String currentModel) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_key));
            return;
        }
        GboardPatchesSettingsContract.showMessage(
                host, text(R.string.gboard_custom_ai_fetching_models));
        SETTINGS_EXECUTOR.execute(() -> {
            GeminiApiClient.ModelsResult result = new GeminiApiClient().fetchModels(apiKey, null);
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
                fetchedModels = result.models;
                openModelPicker(host, owner, currentModel);
            });
        });
    }

    private void testConnection(GboardPatchesSettingsContract.FeatureHost host, Context owner,
            String apiKey, String model) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            GboardPatchesSettingsContract.showMessage(
                    host, text(R.string.gboard_custom_ai_missing_key));
            return;
        }
        lastConnectionStatus = text(R.string.gboard_custom_ai_testing);
        GboardPatchesSettingsContract.refresh(host);
        SETTINGS_EXECUTOR.execute(() -> {
            GeminiApiClient.GenerationResult result =
                    new GeminiApiClient().testConnection(apiKey, model);
            MAIN.post(() -> {
                if (result.success) {
                    lastConnectionStatus = "Connected · " + result.latencyMs + " ms";
                } else {
                    lastConnectionStatus = result.errorMessage;
                }
                GboardPatchesSettingsContract.showMessage(host, lastConnectionStatus);
                GboardPatchesSettingsContract.refresh(host);
            });
        });
    }

    private void openPromptEditor(GboardPatchesSettingsContract.FeatureHost host, Context owner,
            List<CustomAiPrompt> currentPrompts, int promptIndex) {
        if (!(owner instanceof Activity activity)) {
            return;
        }
        final boolean isNew = promptIndex < 0 || promptIndex >= currentPrompts.size();
        final CustomAiPrompt existing = isNew ? null : currentPrompts.get(promptIndex);
        boolean canMoveUp = !isNew && promptIndex > 0;
        boolean canMoveDown = !isNew && promptIndex + 1 < currentPrompts.size();
        boolean canDelete = !isNew && currentPrompts.size() > 1;

        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss ->
                CustomAiPromptEditorDialog.show(
                        activity,
                        existing,
                        canMoveUp,
                        canMoveDown,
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

                            @Override
                            public void onMove(int delta) {
                                int target = promptIndex + delta;
                                if (isNew || target < 0 || target >= currentPrompts.size()) {
                                    return;
                                }
                                List<CustomAiPrompt> updated =
                                        new ArrayList<CustomAiPrompt>(currentPrompts);
                                Collections.swap(updated, promptIndex, target);
                                GboardCustomAiWriterSettings.savePrompts(owner, updated);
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

    private String describePrompt(CustomAiPrompt prompt) {
        StringBuilder sb = new StringBuilder();
        sb.append(prompt.availableInToolbarMenu
                ? text(R.string.gboard_custom_ai_tool_toolbar_menu)
                : text(R.string.gboard_custom_ai_tool_collective_only));
        if (prompt.hideIfUnchanged) {
            sb.append(" · ").append(text(R.string.gboard_custom_ai_tool_hide_unchanged));
        }
        return sb.toString();
    }

    private String text(int id) {
        return GboardSettingsText.get(context, id);
    }
}
