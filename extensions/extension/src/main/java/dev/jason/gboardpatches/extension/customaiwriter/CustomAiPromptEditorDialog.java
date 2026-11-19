package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Android dialogs for editing prompts, picking/searching models, and setting API keys. */
final class CustomAiPromptEditorDialog {
    interface Callbacks {
        void onSave(CustomAiPrompt edited, boolean toolbarRegistrationChanged);

        void onDelete();
    }

    interface StringCallback {
        void accept(String value);
    }

    private static final ExecutorService TEST_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "gboard-custom-ai-test");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CustomAiPromptEditorDialog() {
    }

    @SuppressLint("SetTextI18n")
    static boolean show(
            Activity activity,
            CustomAiPrompt existing,
            boolean canDelete,
            Callbacks callbacks,
            Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            final boolean isNew = existing == null;
            final CustomAiPrompt seed = isNew
                    ? new CustomAiPrompt(
                            "",
                            "",
                            "",
                            CustomAiIconCatalog.ICON_SPARKLE,
                            false,
                            false,
                            1)
                    : existing;

            CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(activity);
            ScrollView scrollView = new ScrollView(activity);
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(activity, 22), dp(activity, 10),
                    dp(activity, 22), dp(activity, 18));

            // Name
            container.addView(sectionLabel(activity, palette, "Tool name"));
            EditText nameInput = new EditText(activity);
            nameInput.setHint("e.g. Grammar, Spelling, Hinglish to English");
            nameInput.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            nameInput.setSingleLine(true);
            nameInput.setText(seed.name.equals("Untitled") && isNew ? "" : seed.name);
            container.addView(nameInput);

            // System prompt
            container.addView(sectionLabel(activity, palette, "System prompt"));
            EditText promptInput = new EditText(activity);
            promptInput.setHint("Describe exactly how AI should process the text…");
            promptInput.setInputType(
                    InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            promptInput.setMinLines(4);
            promptInput.setMaxLines(8);
            promptInput.setGravity(Gravity.TOP | Gravity.START);
            promptInput.setText(seed.systemPrompt);
            container.addView(promptInput);

            // Icon selector
            container.addView(sectionLabel(activity, palette, "Toolbar icon"));
            final String[] selectedIcon = new String[]{seed.iconKey};
            container.addView(buildIconPicker(activity, palette, selectedIcon));

            // Toggles
            CheckBox toolbarMenuBox = new CheckBox(activity);
            toolbarMenuBox.setText("Show as draggable button in toolbar menu");
            toolbarMenuBox.setChecked(seed.availableInToolbarMenu);
            toolbarMenuBox.setPadding(0, dp(activity, 8), 0, dp(activity, 4));
            container.addView(toolbarMenuBox);

            CheckBox hideUnchangedBox = new CheckBox(activity);
            hideUnchangedBox.setText("Hide suggestions when no changes are needed");
            hideUnchangedBox.setChecked(seed.hideIfUnchanged);
            hideUnchangedBox.setPadding(0, dp(activity, 4), 0, dp(activity, 8));
            container.addView(hideUnchangedBox);

            // Max suggestions (1 / 2 / 3)
            container.addView(sectionLabel(activity, palette, "Max suggestions"));
            final int[] selectedMax = new int[]{seed.maxSuggestions};
            container.addView(buildSuggestionCountRow(activity, palette, selectedMax));

            // Inline live prompt tester (uses active provider + model)
            container.addView(sectionLabel(activity, palette, "Test prompt"));
            EditText testSampleInput = new EditText(activity);
            testSampleInput.setHint("Type a sample sentence to test…");
            testSampleInput.setSingleLine(false);
            testSampleInput.setMaxLines(3);
            container.addView(testSampleInput);

            TextView testOutput = new TextView(activity);
            testOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            testOutput.setTextColor(palette.secondaryText);
            testOutput.setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 6));
            testOutput.setTextIsSelectable(true);

            Button testButton = new Button(activity);
            testButton.setText("Run test");
            testButton.setOnClickListener(v -> {
                String sample = testSampleInput.getText() == null
                        ? "" : testSampleInput.getText().toString().trim();
                String sysPrompt = promptInput.getText() == null
                        ? "" : promptInput.getText().toString().trim();
                if (sample.isEmpty()) {
                    testOutput.setText("Enter a sample sentence first.");
                    return;
                }
                if (sysPrompt.isEmpty()) {
                    testOutput.setText("Enter a system prompt first.");
                    return;
                }
                GboardCustomAiWriterSettings.Snapshot snap =
                        GboardCustomAiWriterSettings.snapshot(activity);
                if (snap.providerSpec.requiresApiKey && snap.apiKey.isEmpty()) {
                    testOutput.setText("Add your " + snap.providerSpec.displayName
                            + " API key in Settings first.");
                    return;
                }
                if (snap.effectiveBaseUrl.isEmpty()) {
                    testOutput.setText("Set your custom endpoint URL in Settings first.");
                    return;
                }
                CustomAiPrompt draft = new CustomAiPrompt(
                        isNew ? "" : seed.id,
                        nameInput.getText() == null ? "Test" : nameInput.getText().toString(),
                        sysPrompt,
                        selectedIcon[0],
                        toolbarMenuBox.isChecked(),
                        hideUnchangedBox.isChecked(),
                        selectedMax[0]);
                testButton.setEnabled(false);
                testOutput.setText("Testing with " + snap.providerSpec.displayName
                        + " (" + snap.model + ")…");
                TEST_EXECUTOR.execute(() -> {
                    GeminiApiClient client = new GeminiApiClient();
                    GeminiApiClient.GenerationResult res = client.generate(
                            snap.providerSpec,
                            snap.effectiveBaseUrl,
                            snap.apiKey,
                            snap.model,
                            draft,
                            sample,
                            snap.thinkingMode,
                            null);
                    MAIN.post(() -> {
                        if (activity.isFinishing()) {
                            return;
                        }
                        testButton.setEnabled(true);
                        if (!res.success) {
                            testOutput.setText("Error: " + res.errorMessage);
                        } else if (!res.changed || res.suggestions.isEmpty()) {
                            testOutput.setText("✓ No issues (" + res.latencyMs + " ms)");
                        } else {
                            SpannableStringBuilder sb = new SpannableStringBuilder();
                            sb.append("Done (").append(String.valueOf(res.latencyMs))
                                    .append(" ms):\n");
                            for (int i = 0; i < res.suggestions.size(); i++) {
                                if (res.suggestions.size() > 1) {
                                    sb.append(String.valueOf(i + 1)).append(". ");
                                }
                                String suggestion = res.suggestions.get(i);
                                sb.append(snap.highlightDiffs
                                        ? CustomAiDiffHighlighter.buildInlinePreviewText(
                                                sample, suggestion, palette)
                                        : suggestion);
                                if (i + 1 < res.suggestions.size()) {
                                    sb.append("\n");
                                }
                            }
                            testOutput.setText(sb);
                        }
                    });
                });
            });
            container.addView(testButton);
            container.addView(testOutput);

            scrollView.addView(container, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                    .setTitle(isNew ? "New writing tool" : "Edit " + seed.name)
                    .setView(scrollView)
                    .setPositiveButton("Save", null)
                    .setNegativeButton("Cancel", null);
            if (!isNew && canDelete) {
                builder.setNeutralButton("Delete", null);
            }
            AlertDialog dialog = builder.create();
            dialog.setOnShowListener(ignored -> {
                configureKeyboardFlags(dialog);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String name = nameInput.getText() == null
                            ? "" : nameInput.getText().toString().trim();
                    String sysPrompt = promptInput.getText() == null
                            ? "" : promptInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        nameInput.setError("Required");
                        nameInput.requestFocus();
                        return;
                    }
                    if (sysPrompt.isEmpty()) {
                        promptInput.setError("Required");
                        promptInput.requestFocus();
                        return;
                    }
                    CustomAiPrompt updated = new CustomAiPrompt(
                            isNew ? "" : seed.id,
                            name,
                            sysPrompt,
                            selectedIcon[0],
                            toolbarMenuBox.isChecked(),
                            hideUnchangedBox.isChecked(),
                            selectedMax[0]);
                    boolean toolbarChanged = isNew
                            ? updated.availableInToolbarMenu
                            : (updated.availableInToolbarMenu != seed.availableInToolbarMenu
                                    || (updated.availableInToolbarMenu
                                            && (!updated.iconKey.equals(seed.iconKey)
                                                    || !updated.name.equals(seed.name))));
                    if (callbacks != null) {
                        callbacks.onSave(updated, toolbarChanged);
                    }
                    dialog.dismiss();
                });
                Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (neutral != null) {
                    neutral.setOnClickListener(v -> {
                        if (callbacks != null) {
                            callbacks.onDelete();
                        }
                        dialog.dismiss();
                    });
                }
            });
            dialog.setOnDismissListener(ignored -> {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            });
            dialog.show();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressLint("SetTextI18n")
    static boolean showApiKeyDialog(
            Activity activity,
            AiProviderCatalog.ProviderSpec provider,
            String currentKey,
            StringCallback onSave,
            Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            AiProviderCatalog.ProviderSpec spec = provider != null
                    ? provider : AiProviderCatalog.resolve(AiProviderCatalog.PROVIDER_GEMINI);
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(activity, 22), dp(activity, 12),
                    dp(activity, 22), dp(activity, 8));

            EditText input = new EditText(activity);
            input.setHint(spec.apiKeyHint);
            input.setSingleLine(true);
            input.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setText(currentKey == null ? "" : currentKey);
            container.addView(input);

            CheckBox reveal = new CheckBox(activity);
            reveal.setText("Show API key");
            reveal.setOnCheckedChangeListener((btn, checked) -> {
                int sel = input.getSelectionEnd();
                input.setInputType(checked
                        ? (InputType.TYPE_CLASS_TEXT
                                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT
                                | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                if (sel >= 0 && sel <= input.length()) {
                    input.setSelection(sel);
                }
            });
            container.addView(reveal);

            String note = spec.requiresApiKey
                    ? "Stored privately on this device for " + spec.displayName
                            + " and excluded from JSON backups."
                    : "Optional for local endpoints (like Ollama). Stored privately and excluded from backups.";

            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle(spec.displayName + " API key")
                    .setMessage(note)
                    .setView(container)
                    .setPositiveButton("Save", (d, w) -> {
                        String value = input.getText() == null
                                ? "" : input.getText().toString().trim();
                        if (onSave != null) {
                            onSave.accept(value);
                        }
                    })
                    .setNeutralButton("Clear", (d, w) -> {
                        if (onSave != null) {
                            onSave.accept("");
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .create();
            dialog.setOnShowListener(ignored -> configureKeyboardFlags(dialog));
            dialog.setOnDismissListener(ignored -> {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            });
            dialog.show();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Searchable model picker dialog designed for large provider catalogs (NVIDIA NIM,
     * OpenRouter, Groq, Gemini) plus direct custom model ID entry.
     */
    @SuppressLint("SetTextI18n")
    static boolean showModelPickerDialog(
            Activity activity,
            String providerName,
            List<String> models,
            String currentModel,
            StringCallback onSelected,
            Runnable onCustomRequested,
            Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            final CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(activity);
            final List<String> allModels = models == null
                    ? new ArrayList<String>() : new ArrayList<String>(models);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 10),
                    dp(activity, 20), dp(activity, 6));

            EditText searchInput = new EditText(activity);
            searchInput.setHint("Search " + allModels.size() + " models (e.g. llama, flash, :free)…");
            searchInput.setSingleLine(true);
            searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
            root.addView(searchInput);

            TextView countLabel = new TextView(activity);
            countLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            countLabel.setTextColor(palette.secondaryText);
            countLabel.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 6));
            root.addView(countLabel);

            ScrollView scroll = new ScrollView(activity);
            scroll.setVerticalScrollBarEnabled(true);
            final LinearLayout list = new LinearLayout(activity);
            list.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(list, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 300)));

            final AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle(providerName + " model")
                    .setView(root)
                    .setNeutralButton("Custom model…", (d, w) -> {
                        if (onCustomRequested != null) {
                            onCustomRequested.run();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .create();

            final Runnable render = () -> {
                String query = searchInput.getText() == null
                        ? "" : searchInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                list.removeAllViews();
                int shown = 0;
                for (final String modelId : allModels) {
                    if (!query.isEmpty() && !modelId.toLowerCase(Locale.ROOT).contains(query)) {
                        continue;
                    }
                    shown++;
                    boolean selected = modelId.equals(currentModel);
                    TextView row = new TextView(activity);
                    row.setText(selected ? "✓  " + modelId : modelId);
                    row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    row.setTypeface(selected
                            ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            : Typeface.DEFAULT);
                    row.setTextColor(selected ? palette.accentText : palette.primaryText);
                    row.setPadding(dp(activity, 12), dp(activity, 10),
                            dp(activity, 12), dp(activity, 10));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(dp(activity, 12));
                    bg.setColor(selected ? palette.accentSurface : 0x00000000);
                    row.setBackground(bg);
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setOnClickListener(v -> {
                        if (onSelected != null) {
                            onSelected.accept(modelId);
                        }
                        dialog.dismiss();
                    });
                    list.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                countLabel.setText(shown == 0
                        ? "No matching models — tap Custom model… to enter any ID."
                        : shown + (shown == 1 ? " model" : " models"));
            };

            searchInput.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    render.run();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
            render.run();

            dialog.setOnShowListener(ignored -> configureKeyboardFlags(dialog));
            dialog.setOnDismissListener(ignored -> {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            });
            dialog.show();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Dialog for viewing, editing, resetting, and live-testing the AI Vocabulary system prompt.
     */
    @SuppressLint("SetTextI18n")
    static boolean showVocabularyPromptDialog(
            Activity activity,
            String currentPrompt,
            StringCallback onSave,
            Runnable onResetDefault,
            Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(activity);
            ScrollView scrollView = new ScrollView(activity);
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(activity, 22), dp(activity, 10),
                    dp(activity, 22), dp(activity, 18));

            container.addView(sectionLabel(activity, palette, "Vocabulary system prompt"));
            EditText promptInput = new EditText(activity);
            promptInput.setHint("Describe how AI Vocabulary should find words and synonyms…");
            promptInput.setInputType(
                    InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            promptInput.setMinLines(5);
            promptInput.setMaxLines(10);
            promptInput.setGravity(Gravity.TOP | Gravity.START);
            promptInput.setText(GboardCustomAiWriterSettings.normalizeVocabularyPrompt(
                    currentPrompt));
            container.addView(promptInput);

            container.addView(sectionLabel(activity, palette, "Test vocabulary search"));
            EditText testSampleInput = new EditText(activity);
            testSampleInput.setHint("e.g. kisi ko manana, resilient, or describe a word…");
            testSampleInput.setSingleLine(false);
            testSampleInput.setMaxLines(3);
            container.addView(testSampleInput);

            TextView testOutput = new TextView(activity);
            testOutput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            testOutput.setTextColor(palette.secondaryText);
            testOutput.setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 6));
            testOutput.setTextIsSelectable(true);

            Button testButton = new Button(activity);
            testButton.setText("Run test");
            testButton.setOnClickListener(v -> {
                String sample = testSampleInput.getText() == null
                        ? "" : testSampleInput.getText().toString().trim();
                String sysPrompt = promptInput.getText() == null
                        ? "" : promptInput.getText().toString().trim();
                if (sample.isEmpty()) {
                    testOutput.setText("Enter a word or description first.");
                    return;
                }
                GboardCustomAiWriterSettings.Snapshot snap =
                        GboardCustomAiWriterSettings.snapshot(activity);
                if (snap.providerSpec.requiresApiKey && snap.apiKey.isEmpty()) {
                    testOutput.setText("Add your " + snap.providerSpec.displayName
                            + " API key in Settings first.");
                    return;
                }
                if (snap.effectiveBaseUrl.isEmpty()) {
                    testOutput.setText("Set your custom endpoint URL in Settings first.");
                    return;
                }
                testButton.setEnabled(false);
                testOutput.setText("Searching with " + snap.providerSpec.displayName
                        + " (" + snap.model + ")…");
                TEST_EXECUTOR.execute(() -> {
                    GeminiApiClient client = new GeminiApiClient();
                    GeminiApiClient.VocabularyResult res = client.searchVocabulary(
                            snap.providerSpec,
                            snap.effectiveBaseUrl,
                            snap.apiKey,
                            snap.model,
                            sysPrompt,
                            sample,
                            snap.thinkingMode,
                            null);
                    MAIN.post(() -> {
                        if (activity.isFinishing()) {
                            return;
                        }
                        testButton.setEnabled(true);
                        if (!res.success) {
                            testOutput.setText("Error: " + res.errorMessage);
                        } else if (res.items.isEmpty()) {
                            testOutput.setText("No words returned (" + res.latencyMs + " ms)");
                        } else {
                            StringBuilder sb = new StringBuilder();
                            sb.append("Done (").append(res.latencyMs).append(" ms):\n");
                            for (int i = 0; i < res.items.size(); i++) {
                                GeminiApiClient.VocabularyItem item = res.items.get(i);
                                sb.append(i + 1).append(". ").append(item.word);
                                if (item.hasDescription()) {
                                    sb.append(" — ").append(item.description);
                                }
                                if (i + 1 < res.items.size()) {
                                    sb.append("\n");
                                }
                            }
                            testOutput.setText(sb.toString());
                        }
                    });
                });
            });
            container.addView(testButton);
            container.addView(testOutput);

            scrollView.addView(container, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("Vocabulary prompt")
                    .setView(scrollView)
                    .setPositiveButton("Save", null)
                    .setNeutralButton("Reset default", null)
                    .setNegativeButton("Cancel", null)
                    .create();
            dialog.setOnShowListener(ignored -> {
                configureKeyboardFlags(dialog);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String entered = promptInput.getText() == null
                            ? "" : promptInput.getText().toString().trim();
                    if (entered.isEmpty()) {
                        promptInput.setError("Required");
                        promptInput.requestFocus();
                        return;
                    }
                    if (onSave != null) {
                        onSave.accept(entered);
                    }
                    dialog.dismiss();
                });
                Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (neutral != null) {
                    neutral.setOnClickListener(v -> {
                        if (onResetDefault != null) {
                            onResetDefault.run();
                        }
                        dialog.dismiss();
                    });
                }
            });
            dialog.setOnDismissListener(ignored -> {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            });
            dialog.show();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void configureKeyboardFlags(AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private static View buildIconPicker(Activity activity, CustomAiOverlayPalette palette,
            final String[] selectedIcon) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(activity, 4), 0, dp(activity, 4));

        final List<TextView> chips = new ArrayList<TextView>();
        final List<CustomAiIconCatalog.Entry> entries = CustomAiIconCatalog.all();
        for (int index = 0; index < entries.size(); index++) {
            final CustomAiIconCatalog.Entry entry = entries.get(index);
            TextView chip = new TextView(activity);
            chip.setText(entry.shortLabel);
            chip.setContentDescription(entry.displayName);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, entry.letter ? 14f : 13f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setGravity(Gravity.CENTER);
            chip.setMinWidth(dp(activity, 36));
            chip.setPadding(dp(activity, 8), 0, dp(activity, 8), 0);
            chip.setClickable(true);
            chip.setFocusable(true);
            styleSelectableChip(activity, chip, palette, entry.key.equals(selectedIcon[0]));
            chip.setOnClickListener(v -> {
                selectedIcon[0] = entry.key;
                for (int i = 0; i < chips.size(); i++) {
                    styleSelectableChip(activity, chips.get(i), palette,
                            entries.get(i).key.equals(selectedIcon[0]));
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 36));
            if (index > 0) {
                params.setMarginStart(dp(activity, 6));
            }
            chips.add(chip);
            row.addView(chip, params);
        }
        scroll.addView(row);
        return scroll;
    }

    private static View buildSuggestionCountRow(Activity activity, CustomAiOverlayPalette palette,
            final int[] selectedMax) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(activity, 4), 0, dp(activity, 4));
        final List<TextView> buttons = new ArrayList<TextView>();
        for (int count = CustomAiPrompt.MIN_SUGGESTIONS;
             count <= CustomAiPrompt.MAX_SUGGESTIONS; count++) {
            final int value = count;
            TextView chip = new TextView(activity);
            chip.setText(String.valueOf(value));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setGravity(Gravity.CENTER);
            chip.setClickable(true);
            chip.setFocusable(true);
            styleSelectableChip(activity, chip, palette, value == selectedMax[0]);
            chip.setOnClickListener(v -> {
                selectedMax[0] = value;
                for (int i = 0; i < buttons.size(); i++) {
                    styleSelectableChip(activity, buttons.get(i), palette,
                            (i + CustomAiPrompt.MIN_SUGGESTIONS) == selectedMax[0]);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    dp(activity, 48), dp(activity, 34));
            if (count > CustomAiPrompt.MIN_SUGGESTIONS) {
                params.setMarginStart(dp(activity, 8));
            }
            buttons.add(chip);
            row.addView(chip, params);
        }
        return row;
    }

    private static void styleSelectableChip(Activity activity, TextView view,
            CustomAiOverlayPalette palette, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 18));
        bg.setColor(selected ? palette.accentSurface : palette.chipSurface);
        if (selected) {
            bg.setStroke(dp(activity, 1), palette.successTint);
        }
        view.setBackground(bg);
        view.setTextColor(selected ? palette.accentText : palette.primaryText);
    }

    private static TextView sectionLabel(Activity activity, CustomAiOverlayPalette palette,
            String text) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(palette.secondaryText);
        label.setPadding(0, dp(activity, 10), 0, dp(activity, 2));
        return label;
    }

    private static int dp(Activity activity, int value) {
        float density = activity.getResources().getDisplayMetrics().density;
        return Math.max(1, Math.round(value * density));
    }
}
