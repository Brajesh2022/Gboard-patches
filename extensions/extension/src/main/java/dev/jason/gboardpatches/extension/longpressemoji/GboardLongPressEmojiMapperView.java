package dev.jason.gboardpatches.extension.longpressemoji;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/**
 * Interactive minimalist Material 3 QWERTY preview & key mapper for rows 2 & 3 (A-L, Z-M).
 * Each keycap live-renders its assigned emoji using the active Material theme tint & size.
 */
final class GboardLongPressEmojiMapperView extends LinearLayout {
    private static final String[] QUICK_PICK_EMOJIS = {
            "\uD83D\uDE02", // 😂
            "\uD83D\uDE0A", // 😊
            "\uD83D\uDE0D", // 😍
            "\uD83D\uDD25", // 🔥
            "\uD83D\uDC4D", // 👍
            "\u2764\uFE0F", // ❤️
            "\uD83C\uDF89", // 🎉
            "\uD83D\uDC4C", // 👌
            "\uD83D\uDE2D", // 😭
            "\uD83D\uDE4F", // 🙏
            "\u2728",       // ✨
            "\uD83D\uDE0E", // 😎
            "\uD83E\uDD14", // 🤔
            "\uD83D\uDCAF", // 💯
            "\uD83D\uDC4F", // 👏
            "\u270C\uFE0F", // ✌️
            "\uD83D\uDE34", // 😴
            "\u274C",       // ❌
            "\u2705",       // ✅
            "\uD83D\uDE80"  // 🚀
    };

    private final GboardPatchesSettingsContract.FeatureHost host;
    private final GboardLongPressEmojiSettings.Snapshot snapshot;
    private final boolean enabled;
    private final Palette palette;

    GboardLongPressEmojiMapperView(
            Context context,
            GboardPatchesSettingsContract.FeatureHost host,
            GboardLongPressEmojiSettings.Snapshot snapshot) {
        super(context);
        this.host = host;
        this.snapshot = snapshot;
        this.enabled = snapshot.enabled;
        this.palette = Palette.from(context);

        setOrientation(VERTICAL);
        setPadding(dp(12), dp(10), dp(12), dp(12));

        TextView caption = new TextView(context);
        caption.setText(GboardSettingsText.get(
                context, R.string.gboard_long_press_emoji_mapper_hint));
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        caption.setTextColor(palette.secondaryText);
        caption.setPadding(dp(4), 0, dp(4), dp(10));
        addView(caption, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout boardCard = new LinearLayout(context);
        boardCard.setOrientation(VERTICAL);
        boardCard.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable boardBg = new GradientDrawable();
        boardBg.setColor(palette.boardSurface);
        boardBg.setCornerRadius(dp(16));
        boardBg.setStroke(dp(1), palette.hairline);
        boardCard.setBackground(boardBg);

        boardCard.addView(buildKeyRow(GboardLongPressEmojiSettings.ROW2_KEYS, 0),
                new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row3 = buildKeyRow(GboardLongPressEmojiSettings.ROW3_KEYS, dp(18));
        LayoutParams row3Lp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row3Lp.topMargin = dp(6);
        boardCard.addView(row3, row3Lp);

        addView(boardCard, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setAlpha(enabled ? 1.0f : 0.48f);
    }

    private LinearLayout buildKeyRow(String[] keys, int sideInsetPx) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(sideInsetPx, 0, sideInsetPx, 0);

        int gap = dp(4);
        int keyHeight = dp(46);
        for (int i = 0; i < keys.length; i++) {
            View cap = buildKeycap(keys[i]);
            LayoutParams lp = new LayoutParams(0, keyHeight, 1f);
            if (i > 0) {
                lp.leftMargin = gap;
            }
            row.addView(cap, lp);
        }
        return row;
    }

    private View buildKeycap(String key) {
        Context context = getContext();
        String upper = key.toUpperCase(Locale.ROOT);
        GboardLongPressEmojiSettings.KeyMapping mapping = snapshot.rawMappingForKey(key);
        String emoji = mapping.base;
        int variantCount = mapping.variants.size();

        FrameLayout cap = new FrameLayout(context);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(palette.keySurface);
        shape.setCornerRadius(dp(8));
        shape.setStroke(dp(1), palette.hairline);
        cap.setBackground(new RippleDrawable(
                ColorStateList.valueOf(palette.ripple), shape, null));
        cap.setClickable(enabled);
        cap.setEnabled(enabled);

        TextView letterView = new TextView(context);
        letterView.setText(upper);
        letterView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        letterView.setTypeface(Typeface.DEFAULT_BOLD);
        letterView.setTextColor(palette.keyText);
        letterView.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams letterLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        letterLp.topMargin = dp(4);
        cap.addView(letterView, letterLp);

        if (emoji != null && !emoji.isEmpty()) {
            float hintDp = GboardLongPressEmojiHintRenderer.hintSizeDp(snapshot.hintSize);
            int hintPx = Math.max(10, dp(hintDp));
            Bitmap bmp = GboardLongPressEmojiHintRenderer.renderHintBitmap(
                    context, emoji, snapshot.colorMode, hintPx, palette.dark, palette.keyText);
            if (bmp != null) {
                ImageView emojiView = new ImageView(context);
                emojiView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                emojiView.setImageBitmap(bmp);
                FrameLayout.LayoutParams emojiLp = new FrameLayout.LayoutParams(
                        hintPx, hintPx, Gravity.TOP | Gravity.END);
                emojiLp.topMargin = dp(3);
                emojiLp.setMarginEnd(dp(3));
                cap.addView(emojiView, emojiLp);
            }
            if (variantCount > 0) {
                TextView badge = new TextView(context);
                badge.setText("+" + variantCount);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
                badge.setTextColor(palette.secondaryText);
                badge.setIncludeFontPadding(false);
                FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.END);
                badgeLp.bottomMargin = dp(2);
                badgeLp.setMarginEnd(dp(3));
                cap.addView(badge, badgeLp);
            }
        }

        cap.setContentDescription(upper + (emoji.isEmpty() ? "" : " " + emoji));
        cap.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            showKeyEditorDialog(key);
        });
        return cap;
    }

    private void showKeyEditorDialog(String key) {
        Context context = getContext();
        String upper = key.toUpperCase(Locale.ROOT);
        GboardLongPressEmojiSettings.KeyMapping current = snapshot.rawMappingForKey(key);
        GboardLongPressEmojiSettings.KeyMapping defaults =
                GboardLongPressEmojiSettings.defaultMappingForKey(key);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(8));

        TextView baseLabel = new TextView(context);
        baseLabel.setText(GboardSettingsText.get(
                context, R.string.gboard_long_press_emoji_base_label));
        baseLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        baseLabel.setTypeface(Typeface.DEFAULT_BOLD);
        baseLabel.setTextColor(palette.secondaryText);
        content.addView(baseLabel, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText baseInput = new EditText(context);
        baseInput.setText(current.base);
        baseInput.setSelection(current.base.length());
        baseInput.setHint(defaults.base);
        baseInput.setSingleLine(true);
        baseInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        baseInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        baseInput.setGravity(Gravity.CENTER);
        baseInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        LayoutParams baseInputLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        baseInputLp.topMargin = dp(4);
        content.addView(baseInput, baseInputLp);

        TextView variantsLabel = new TextView(context);
        variantsLabel.setText(GboardSettingsText.get(
                context, R.string.gboard_long_press_emoji_variants_label));
        variantsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        variantsLabel.setTypeface(Typeface.DEFAULT_BOLD);
        variantsLabel.setTextColor(palette.secondaryText);
        LayoutParams variantsLabelLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        variantsLabelLp.topMargin = dp(12);
        content.addView(variantsLabel, variantsLabelLp);

        TextView variantsHint = new TextView(context);
        variantsHint.setText(GboardSettingsText.get(
                context, R.string.gboard_long_press_emoji_variants_hint));
        variantsHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        variantsHint.setTextColor(palette.secondaryText);
        LayoutParams variantsHintLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        variantsHintLp.topMargin = dp(2);
        content.addView(variantsHint, variantsHintLp);

        String formattedVariants = current.formattedVariants();
        EditText variantsInput = new EditText(context);
        variantsInput.setText(formattedVariants);
        variantsInput.setSelection(formattedVariants.length());
        variantsInput.setHint(defaults.formattedVariants());
        variantsInput.setSingleLine(true);
        variantsInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        variantsInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        variantsInput.setGravity(Gravity.CENTER);
        variantsInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        LayoutParams variantsInputLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        variantsInputLp.topMargin = dp(4);
        content.addView(variantsInput, variantsInputLp);

        TextView quickLabel = new TextView(context);
        quickLabel.setText(GboardSettingsText.get(
                context, R.string.gboard_long_press_emoji_quick_pick));
        quickLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        quickLabel.setTextColor(palette.secondaryText);
        LayoutParams quickLabelLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLabelLp.topMargin = dp(12);
        quickLabelLp.bottomMargin = dp(6);
        content.addView(quickLabel, quickLabelLp);

        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(context);
        strip.setOrientation(HORIZONTAL);
        for (String candidate : QUICK_PICK_EMOJIS) {
            TextView chip = new TextView(context);
            chip.setText(candidate);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setColor(palette.keySurface);
            chipBg.setCornerRadius(dp(10));
            chipBg.setStroke(dp(1), palette.hairline);
            chip.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(palette.ripple), chipBg, null));
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (variantsInput.hasFocus()) {
                    String existing = variantsInput.getText().toString().trim();
                    String updated = existing.isEmpty() ? candidate : (existing + " " + candidate);
                    variantsInput.setText(updated);
                    variantsInput.setSelection(updated.length());
                } else {
                    baseInput.setText(candidate);
                    baseInput.setSelection(candidate.length());
                }
            });
            LayoutParams chipLp = new LayoutParams(dp(40), dp(40));
            chipLp.rightMargin = dp(6);
            strip.addView(chip, chipLp);
        }
        scroll.addView(strip);
        content.addView(scroll, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String dialogTitle = GboardSettingsText.format(
                context, R.string.gboard_long_press_emoji_dialog_title, upper);
        new AlertDialog.Builder(context)
                .setTitle(dialogTitle)
                .setView(content)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    GboardLongPressEmojiSettings.setKeyMapping(
                            context,
                            key,
                            baseInput.getText().toString(),
                            variantsInput.getText().toString());
                    GboardPatchesSettingsContract.refresh(host);
                })
                .setNeutralButton(
                        GboardSettingsText.get(context, R.string.gboard_long_press_emoji_clear_key),
                        (d, which) -> {
                            GboardLongPressEmojiSettings.setKeyMapping(context, key, "", "");
                            GboardPatchesSettingsContract.refresh(host);
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static final class Palette {
        final boolean dark;
        final int boardSurface;
        final int keySurface;
        final int keyText;
        final int secondaryText;
        final int hairline;
        final int ripple;

        private Palette(boolean dark, int boardSurface, int keySurface, int keyText,
                int secondaryText, int hairline, int ripple) {
            this.dark = dark;
            this.boardSurface = boardSurface;
            this.keySurface = keySurface;
            this.keyText = keyText;
            this.secondaryText = secondaryText;
            this.hairline = hairline;
            this.ripple = ripple;
        }

        static Palette from(Context context) {
            boolean dark = context != null
                    && (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    if (dark) {
                        int board = context.getColor(android.R.color.system_neutral1_900);
                        int key = context.getColor(android.R.color.system_neutral2_800);
                        int text = context.getColor(android.R.color.system_neutral1_50);
                        int sec = context.getColor(android.R.color.system_neutral2_300);
                        int accent = context.getColor(android.R.color.system_accent1_200);
                        return new Palette(true, board, key, text, sec,
                                (text & 0x00FFFFFF) | 0x1A000000,
                                (accent & 0x00FFFFFF) | 0x2E000000);
                    } else {
                        int board = context.getColor(android.R.color.system_neutral2_100);
                        int key = context.getColor(android.R.color.system_neutral1_0);
                        int text = context.getColor(android.R.color.system_neutral1_900);
                        int sec = context.getColor(android.R.color.system_neutral2_600);
                        int accent = context.getColor(android.R.color.system_accent1_600);
                        return new Palette(false, board, key, text, sec,
                                (text & 0x00FFFFFF) | 0x14000000,
                                (accent & 0x00FFFFFF) | 0x22000000);
                    }
                } catch (Throwable ignored) {
                    // Fall back to Material 3 baseline tokens.
                }
            }
            if (dark) {
                return new Palette(true, 0xFF1F1F1F, 0xFF2D2F33, 0xFFE8EAED,
                        0xFFBDC1C6, 0x1AFFFFFF, 0x2EA8C7FA);
            }
            return new Palette(false, 0xFFE9EEF6, 0xFFFFFFFF, 0xFF1F1F1F,
                    0xFF5F6368, 0x14000000, 0x221B6EF3);
        }
    }
}
