package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

/**
 * Material 3 live mini-keyboard preview and real-time slider controls for Keyboard Watermark.
 *
 * <p>Dragging any slider updates the watermark rendered over realistic keycaps immediately at
 * 60fps and persists on touch release without triggering jarring full-screen rebuilds.
 */
final class GboardKeyboardWatermarkPreviewView extends LinearLayout {
    private final Context appContext;
    private final MiniKeyboardCanvasView keyboardCanvas;
    private final TextView darkChip;
    private final TextView lightChip;

    private GboardKeyboardWatermarkSettings.Snapshot liveSnapshot;
    private boolean previewDark;

    private int opacityPercent;
    private int scalePercent;
    private int offsetXPercent;
    private int offsetYPercent;
    private int rotationDegrees;

    GboardKeyboardWatermarkPreviewView(
            Context context, GboardKeyboardWatermarkSettings.Snapshot initialSnapshot) {
        super(context);
        this.appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.liveSnapshot = initialSnapshot != null
                ? initialSnapshot
                : GboardKeyboardWatermarkSettings.defaultSnapshot();
        this.opacityPercent = liveSnapshot.opacityPercent;
        this.scalePercent = liveSnapshot.scalePercent;
        this.offsetXPercent = liveSnapshot.offsetXPercent;
        this.offsetYPercent = liveSnapshot.offsetYPercent;
        this.rotationDegrees = liveSnapshot.rotationDegrees;
        this.previewDark = isSystemNightMode(context);

        setOrientation(VERTICAL);
        int padH = dp(16);
        int padV = dp(12);
        setPadding(padH, padV, padH, padV);

        boolean uiNight = isSystemNightMode(context);
        int surfaceColor = uiNight ? 0xFF1E2025 : 0xFFF3F6FC;
        int strokeColor = uiNight ? 0xFF31353D : 0xFFDDE3EE;
        int accentColor = resolveAccentColor(context, uiNight);
        int onSurface = uiNight ? 0xFFE3E3E3 : 0xFF1F1F1F;
        int onSurfaceVariant = uiNight ? 0xFFAAB0BA : 0xFF5F6368;

        // Outer Material 3 card container
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(surfaceColor);
        cardBg.setCornerRadius(dp(20));
        cardBg.setStroke(dp(1), strokeColor);
        card.setBackground(cardBg);
        addView(card, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Preview header row: title on left, Dark / Light preview segmented pill on right
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams headerParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        headerParams.bottomMargin = dp(10);
        card.addView(headerRow, headerParams);

        TextView previewLabel = new TextView(context);
        previewLabel.setText(GboardSettingsText.get(
                context, R.string.gboard_watermark_preview_title));
        previewLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        previewLabel.setTypeface(Typeface.DEFAULT_BOLD);
        previewLabel.setTextColor(onSurfaceVariant);
        LayoutParams titleParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        headerRow.addView(previewLabel, titleParams);

        LinearLayout modeSwitch = new LinearLayout(context);
        modeSwitch.setOrientation(HORIZONTAL);
        modeSwitch.setPadding(dp(2), dp(2), dp(2), dp(2));
        GradientDrawable switchBg = new GradientDrawable();
        switchBg.setColor(uiNight ? 0xFF2B2E35 : 0xFFE3E8F2);
        switchBg.setCornerRadius(dp(16));
        modeSwitch.setBackground(switchBg);
        headerRow.addView(modeSwitch, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        darkChip = buildThemeChip(context,
                GboardSettingsText.get(context, R.string.gboard_watermark_preview_dark));
        lightChip = buildThemeChip(context,
                GboardSettingsText.get(context, R.string.gboard_watermark_preview_light));
        darkChip.setOnClickListener(v -> {
            previewDark = true;
            updateThemeChips(uiNight, accentColor, onSurfaceVariant);
            refreshPreview();
        });
        lightChip.setOnClickListener(v -> {
            previewDark = false;
            updateThemeChips(uiNight, accentColor, onSurfaceVariant);
            refreshPreview();
        });
        modeSwitch.addView(darkChip);
        modeSwitch.addView(lightChip);
        updateThemeChips(uiNight, accentColor, onSurfaceVariant);

        // Live mini-keyboard canvas
        FrameLayout previewFrame = new FrameLayout(context);
        LayoutParams frameParams = new LayoutParams(LayoutParams.MATCH_PARENT, dp(196));
        frameParams.bottomMargin = dp(14);
        card.addView(previewFrame, frameParams);

        keyboardCanvas = new MiniKeyboardCanvasView(context);
        previewFrame.addView(keyboardCanvas, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Interactive Material 3 adjustment sliders
        boolean controlsEnabled = liveSnapshot.enabled;
        addSliderRow(
                card,
                GboardSettingsText.get(context, R.string.gboard_watermark_opacity_title),
                GboardKeyboardWatermarkSettings.MIN_OPACITY_PERCENT,
                GboardKeyboardWatermarkSettings.MAX_OPACITY_PERCENT,
                opacityPercent,
                value -> value + "%",
                controlsEnabled,
                accentColor,
                onSurface,
                uiNight,
                newValue -> {
                    opacityPercent = newValue;
                    refreshPreview();
                },
                finalValue -> GboardKeyboardWatermarkSettings.setOpacityPercent(
                        appContext, finalValue));

        addSliderRow(
                card,
                GboardSettingsText.get(context, R.string.gboard_watermark_scale_title),
                GboardKeyboardWatermarkSettings.MIN_SCALE_PERCENT,
                GboardKeyboardWatermarkSettings.MAX_SCALE_PERCENT,
                scalePercent,
                value -> value + "%",
                controlsEnabled,
                accentColor,
                onSurface,
                uiNight,
                newValue -> {
                    scalePercent = newValue;
                    refreshPreview();
                },
                finalValue -> GboardKeyboardWatermarkSettings.setScalePercent(
                        appContext, finalValue));

        addSliderRow(
                card,
                GboardSettingsText.get(context, R.string.gboard_watermark_offset_x_title),
                GboardKeyboardWatermarkSettings.MIN_OFFSET_PERCENT,
                GboardKeyboardWatermarkSettings.MAX_OFFSET_PERCENT,
                offsetXPercent,
                GboardKeyboardWatermarkPreviewView::formatSignedPercent,
                controlsEnabled,
                accentColor,
                onSurface,
                uiNight,
                newValue -> {
                    offsetXPercent = newValue;
                    refreshPreview();
                },
                finalValue -> GboardKeyboardWatermarkSettings.setOffsetXPercent(
                        appContext, finalValue));

        addSliderRow(
                card,
                GboardSettingsText.get(context, R.string.gboard_watermark_offset_y_title),
                GboardKeyboardWatermarkSettings.MIN_OFFSET_PERCENT,
                GboardKeyboardWatermarkSettings.MAX_OFFSET_PERCENT,
                offsetYPercent,
                GboardKeyboardWatermarkPreviewView::formatSignedPercent,
                controlsEnabled,
                accentColor,
                onSurface,
                uiNight,
                newValue -> {
                    offsetYPercent = newValue;
                    refreshPreview();
                },
                finalValue -> GboardKeyboardWatermarkSettings.setOffsetYPercent(
                        appContext, finalValue));

        addSliderRow(
                card,
                GboardSettingsText.get(context, R.string.gboard_watermark_rotation_title),
                GboardKeyboardWatermarkSettings.MIN_ROTATION_DEGREES,
                GboardKeyboardWatermarkSettings.MAX_ROTATION_DEGREES,
                rotationDegrees,
                value -> value + "\u00B0",
                controlsEnabled,
                accentColor,
                onSurface,
                uiNight,
                newValue -> {
                    rotationDegrees = newValue;
                    refreshPreview();
                },
                finalValue -> GboardKeyboardWatermarkSettings.setRotationDegrees(
                        appContext, finalValue));

        refreshPreview();
    }

    private void refreshPreview() {
        GboardKeyboardWatermarkSettings.Snapshot updated = liveSnapshot.withAdjustments(
                opacityPercent,
                scalePercent,
                offsetXPercent,
                offsetYPercent,
                rotationDegrees);
        Bitmap bitmap = GboardKeyboardWatermarkImages.resolveBitmap(appContext, updated);
        keyboardCanvas.render(appContext, bitmap, updated, previewDark);
    }

    private TextView buildThemeChip(Context context, String label) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(12), dp(5), dp(12), dp(5));
        chip.setMinHeight(dp(30));
        return chip;
    }

    private void updateThemeChips(boolean uiNight, int accentColor, int unselectedText) {
        int selectedText = uiNight ? 0xFF0B2545 : Color.WHITE;
        styleChip(darkChip, previewDark, accentColor, selectedText, unselectedText);
        styleChip(lightChip, !previewDark, accentColor, selectedText, unselectedText);
    }

    private void styleChip(
            TextView chip,
            boolean selected,
            int selectedBg,
            int selectedText,
            int unselectedText) {
        if (selected) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(selectedBg);
            bg.setCornerRadius(dp(14));
            chip.setBackground(bg);
            chip.setTextColor(selectedText);
        } else {
            chip.setBackground(null);
            chip.setTextColor(unselectedText);
        }
    }

    private interface IntFormatter {
        String format(int value);
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private void addSliderRow(
            LinearLayout parent,
            String label,
            int minValue,
            int maxValue,
            int initialValue,
            IntFormatter formatter,
            boolean enabled,
            int accentColor,
            int textColor,
            boolean uiNight,
            IntConsumer onLiveChange,
            IntConsumer onCommit) {
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(VERTICAL);
        block.setAlpha(enabled ? 1f : 0.48f);
        LayoutParams blockParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        blockParams.topMargin = dp(4);
        blockParams.bottomMargin = dp(2);
        parent.addView(block, blockParams);

        LinearLayout labelRow = new LinearLayout(getContext());
        labelRow.setOrientation(HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        block.addView(labelRow, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView titleView = new TextView(getContext());
        titleView.setText(label);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        titleView.setTextColor(textColor);
        labelRow.addView(titleView, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView valuePill = new TextView(getContext());
        valuePill.setText(formatter.format(initialValue));
        valuePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        valuePill.setTypeface(Typeface.DEFAULT_BOLD);
        valuePill.setTextColor(accentColor);
        valuePill.setPadding(dp(8), dp(2), dp(8), dp(2));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(uiNight ? 0xFF28303D : 0xFFE2ECF9);
        pillBg.setCornerRadius(dp(10));
        valuePill.setBackground(pillBg);
        labelRow.addView(valuePill, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        SeekBar seekBar = new SeekBar(getContext());
        seekBar.setMax(maxValue - minValue);
        seekBar.setProgress(Math.max(0, Math.min(maxValue - minValue, initialValue - minValue)));
        seekBar.setEnabled(enabled);
        seekBar.setMinimumHeight(dp(42));
        ColorStateList tint = ColorStateList.valueOf(accentColor);
        seekBar.setProgressTintList(tint);
        seekBar.setThumbTintList(tint);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = minValue + progress;
                valuePill.setText(formatter.format(value));
                if (fromUser) {
                    onLiveChange.accept(value);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                onCommit.accept(minValue + bar.getProgress());
            }
        });
        block.addView(seekBar, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private static String formatSignedPercent(int value) {
        if (value > 0) {
            return String.format(Locale.US, "+%d%%", value);
        }
        return String.format(Locale.US, "%d%%", value);
    }

    private static boolean isSystemNightMode(Context context) {
        return context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int resolveAccentColor(Context context, boolean night) {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return context.getColor(night
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Throwable ignored) {
                // Fall back to Material 3 baseline blue.
            }
        }
        return night ? 0xFFA8C7FA : 0xFF1B6EF3;
    }

    private int dp(int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()));
    }

    /**
     * Draws a crisp Material 3 QWERTY keyboard mock with the real watermark Drawable overlaid
     * on top of the keys (or full keyboard) so settings edits match live IME rendering 1:1.
     */
    private static final class MiniKeyboardCanvasView extends View {
        private static final String[] ROW_1 = {"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"};
        private static final String[] ROW_2 = {"A", "S", "D", "F", "G", "H", "J", "K", "L"};
        private static final String[] ROW_3 = {"Z", "X", "C", "V", "B", "N", "M"};

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final GboardKeyboardWatermarkDrawable watermarkDrawable =
                new GboardKeyboardWatermarkDrawable();

        private boolean darkTheme = true;
        private boolean watermarkEnabled;
        private boolean fullKeyboardCoverage;
        private String disabledBadgeText = "";

        MiniKeyboardCanvasView(Context context) {
            super(context);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
            disabledBadgeText = GboardSettingsText.get(
                    context, R.string.gboard_watermark_preview_off_badge);
        }

        void render(
                Context context,
                Bitmap bitmap,
                GboardKeyboardWatermarkSettings.Snapshot snapshot,
                boolean darkTheme) {
            this.darkTheme = darkTheme;
            this.watermarkEnabled = snapshot != null && snapshot.enabled;
            this.fullKeyboardCoverage = snapshot != null
                    && GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD.equals(
                    snapshot.coverageArea);
            watermarkDrawable.update(context, bitmap, snapshot, darkTheme);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }

            float density = getResources().getDisplayMetrics().density;
            float outerRadius = 16f * density;
            float keyRadius = 6f * density;
            float pad = 6f * density;
            float toolbarH = 26f * density;

            int kbBg = darkTheme ? 0xFF14171C : 0xFFE9EEF6;
            int toolbarBg = darkTheme ? 0xFF1B1F26 : 0xFFDFE6F2;
            int keyBg = darkTheme ? 0xFF2B303A : 0xFFFFFFFF;
            int modKeyBg = darkTheme ? 0xFF232832 : 0xFFD5DFEE;
            int actionKeyBg = darkTheme ? 0xFFA8C7FA : 0xFF1B6EF3;
            int keyText = darkTheme ? 0xFFECEFF4 : 0xFF1F1F1F;
            int actionText = darkTheme ? 0xFF062E6F : 0xFFFFFFFF;
            int pillColor = darkTheme ? 0xFF3A414E : 0xFFC5D0E2;

            // Clip outer rounded keyboard surface
            android.graphics.Path clipPath = new android.graphics.Path();
            rect.set(0, 0, w, h);
            clipPath.addRoundRect(rect, outerRadius, outerRadius, android.graphics.Path.Direction.CW);
            int outerSave = canvas.save();
            canvas.clipPath(clipPath);

            // Keyboard base background
            paint.setColor(kbBg);
            canvas.drawRect(0, 0, w, h, paint);

            // Top toolbar / suggestion strip
            paint.setColor(toolbarBg);
            canvas.drawRect(0, 0, w, toolbarH, paint);
            paint.setColor(pillColor);
            float pillY = toolbarH * 0.5f;
            for (int i = 0; i < 4; i++) {
                float cx = pad + (i + 0.5f) * ((w - pad * 2f) / 4f);
                rect.set(cx - 16f * density, pillY - 3.5f * density,
                        cx + 16f * density, pillY + 3.5f * density);
                canvas.drawRoundRect(rect, 3.5f * density, 3.5f * density, paint);
            }

            // Keys grid area
            float bodyTop = toolbarH + pad * 0.7f;
            float bodyBottom = h - pad;
            float bodyHeight = Math.max(1f, bodyBottom - bodyTop);
            float rowGap = 5f * density;
            float keyGap = 4f * density;
            float rowH = (bodyHeight - rowGap * 3f) / 4f;
            textPaint.setTextSize(Math.max(9f * density, rowH * 0.42f));

            // Row 1: Q..P (10 keys)
            float y = bodyTop;
            drawUniformRow(canvas, ROW_1, pad, y, w - pad * 2f, rowH, keyGap, keyRadius,
                    keyBg, keyText);

            // Row 2: A..L (9 keys, inset slightly)
            y += rowH + rowGap;
            float row2Inset = (w - pad * 2f) * 0.05f;
            drawUniformRow(canvas, ROW_2, pad + row2Inset, y,
                    w - (pad + row2Inset) * 2f, rowH, keyGap, keyRadius, keyBg, keyText);

            // Row 3: Shift + Z..M + Backspace
            y += rowH + rowGap;
            float totalW = w - pad * 2f;
            float modW = totalW * 0.13f;
            drawKey(canvas, pad, y, pad + modW, y + rowH, keyRadius, modKeyBg, keyText, "\u21E7");
            float midLeft = pad + modW + keyGap;
            float midRight = w - pad - modW - keyGap;
            drawUniformRow(canvas, ROW_3, midLeft, y, midRight - midLeft, rowH, keyGap, keyRadius,
                    keyBg, keyText);
            drawKey(canvas, w - pad - modW, y, w - pad, y + rowH, keyRadius,
                    modKeyBg, keyText, "\u232B");

            // Row 4: ?123, comma, spacebar, period, enter
            y += rowH + rowGap;
            float symW = totalW * 0.16f;
            float punctW = totalW * 0.09f;
            float enterW = totalW * 0.16f;
            float x = pad;
            drawKey(canvas, x, y, x + symW, y + rowH, keyRadius, modKeyBg, keyText, "?123");
            x += symW + keyGap;
            drawKey(canvas, x, y, x + punctW, y + rowH, keyRadius, keyBg, keyText, ",");
            x += punctW + keyGap;
            float spaceW = Math.max(20f,
                    totalW - symW - punctW * 2f - enterW - keyGap * 4f);
            drawKey(canvas, x, y, x + spaceW, y + rowH, keyRadius, keyBg, keyText, "Bboard");
            x += spaceW + keyGap;
            drawKey(canvas, x, y, x + punctW, y + rowH, keyRadius, keyBg, keyText, ".");
            x += punctW + keyGap;
            drawKey(canvas, x, y, w - pad, y + rowH, keyRadius, actionKeyBg, actionText, "\u21B5");

            // Draw the watermark OVER THE KEYS using the exact same Drawable as live IME!
            if (watermarkEnabled) {
                int overlayTop = fullKeyboardCoverage ? 0 : Math.round(toolbarH);
                watermarkDrawable.setBounds(0, overlayTop, w, h);
                watermarkDrawable.draw(canvas);
            } else if (!disabledBadgeText.isEmpty()) {
                // Subtle pill indicating watermark is currently off
                paint.setColor(darkTheme ? 0xCC1E2025 : 0xCCF1F4F9);
                textPaint.setTextSize(11f * density);
                float textW = textPaint.measureText(disabledBadgeText);
                float badgeW = textW + 20f * density;
                float badgeH = 24f * density;
                float bx = (w - badgeW) * 0.5f;
                float by = bodyTop + (bodyHeight - badgeH) * 0.5f;
                rect.set(bx, by, bx + badgeW, by + badgeH);
                canvas.drawRoundRect(rect, badgeH * 0.5f, badgeH * 0.5f, paint);
                textPaint.setColor(darkTheme ? 0xFFCFD6E0 : 0xFF444746);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(disabledBadgeText, rect.centerX(), baseline, textPaint);
            }

            canvas.restoreToCount(outerSave);
        }

        private void drawUniformRow(
                Canvas canvas,
                String[] labels,
                float left,
                float top,
                float width,
                float height,
                float gap,
                float radius,
                int bgColor,
                int textColor) {
            int count = labels.length;
            float keyW = (width - gap * (count - 1)) / count;
            for (int i = 0; i < count; i++) {
                float x = left + i * (keyW + gap);
                drawKey(canvas, x, top, x + keyW, top + height, radius, bgColor, textColor, labels[i]);
            }
        }

        private void drawKey(
                Canvas canvas,
                float left,
                float top,
                float right,
                float bottom,
                float radius,
                int bgColor,
                int textColor,
                String label) {
            paint.setColor(bgColor);
            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, radius, radius, paint);
            textPaint.setColor(textColor);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, rect.centerX(), baseline, textPaint);
        }
    }
}
