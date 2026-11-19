package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Android dialog for creating, editing, reordering, and live-testing a writing prompt. */
final class CustomAiPromptEditorDialog {
    interface Callbacks {
        void onSave(CustomAiPrompt edited, boolean toolbarRegistrationChanged);

        void onDelete();

        void onMove(int delta);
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
            boolean canMoveUp,
            boolean canMoveDown,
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
            promptInput.setHint("Describe exactly how Gemini should process the text…");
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

            // Reorder controls when editing an existing tool
            final Runnable[] dismissRef = new Runnable[1];
            if (!isNew && (canMoveUp || canMoveDown)) {
                LinearLayout moveRow = new LinearLayout(activity);
                moveRow.setOrientation(LinearLayout.HORIZONTAL);
                moveRow.setPadding(0, dp(activity, 12), 0, dp(activity, 4));
                if (canMoveUp) {
                    Button upButton = new Button(activity);
                    upButton.setText("Move up");
                    upButton.setOnClickListener(v -> {
                        if (callbacks != null) {
                            callbacks.onMove(-1);
                        }
                        if (dismissRef[0] != null) {
                            dismissRef[0].run();
                        }
                    });
                    moveRow.addView(upButton);
                }
                if (canMoveDown) {
                    Button downButton = new Button(activity);
                    downButton.setText("Move down");
                    downButton.setOnClickListener(v -> {
                        if (callbacks != null) {
                            callbacks.onMove(1);
                        }
                        if (dismissRef[0] != null) {
                            dismissRef[0].run();
                        }
                    });
                    moveRow.addView(downButton);
                }
                container.addView(moveRow);
            }

            // Inline live prompt tester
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
                if (snap.apiKey.isEmpty()) {
                    testOutput.setText("Add your Gemini API key in Settings first.");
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
                testOutput.setText("Testing with " + snap.model + "…");
                TEST_EXECUTOR.execute(() -> {
                    GeminiApiClient client = new GeminiApiClient();
                    GeminiApiClient.GenerationResult res = client.generate(
                            snap.apiKey, snap.model, draft, sample, snap.thinkingMode, null);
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
                            StringBuilder sb = new StringBuilder();
                            sb.append("Done (").append(res.latencyMs).append(" ms):\n");
                            for (int i = 0; i < res.suggestions.size(); i++) {
                                if (res.suggestions.size() > 1) {
                                    sb.append(i + 1).append(". ");
                                }
                                sb.append(res.suggestions.get(i));
                                if (i + 1 < res.suggestions.size()) {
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

            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                    .setTitle(isNew ? "New writing tool" : "Edit " + seed.name)
                    .setView(scrollView)
                    .setPositiveButton("Save", null)
                    .setNegativeButton("Cancel", null);
            if (!isNew && canDelete) {
                builder.setNeutralButton("Delete", null);
            }
            AlertDialog dialog = builder.create();
            dismissRef[0] = dialog::dismiss;
            dialog.setOnShowListener(ignored -> {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                    dialog.getWindow().setSoftInputMode(
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                }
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
            String currentKey,
            GboardPatchesSettingsContractProxy onSave,
            Runnable onDismiss) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(activity, 22), dp(activity, 12),
                    dp(activity, 22), dp(activity, 8));

            EditText input = new EditText(activity);
            input.setHint("AIza…");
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

            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("Gemini API key")
                    .setMessage("Stored privately on this device and excluded from JSON backups.")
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
            dialog.setOnShowListener(ignored -> {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                    dialog.getWindow().setSoftInputMode(
                            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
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

    interface GboardPatchesSettingsContractProxy {
        void accept(String value);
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
