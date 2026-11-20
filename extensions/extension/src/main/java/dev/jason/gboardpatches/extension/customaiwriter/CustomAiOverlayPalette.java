package dev.jason.gboardpatches.extension.customaiwriter;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;

/** Resolves an authentic Google Material You / Gboard dynamic color palette. */
final class CustomAiOverlayPalette {
    final boolean dark;
    final int containerSurface;
    final int chipSurface;
    final int accentSurface;
    final int accentText;
    final int primaryText;
    final int secondaryText;
    final int hairlineStroke;
    final int ripple;
    final int successTint;
    final int diffHighlightBg;
    final int diffHighlightText;

    private CustomAiOverlayPalette(
            boolean dark,
            int containerSurface,
            int chipSurface,
            int accentSurface,
            int accentText,
            int primaryText,
            int secondaryText,
            int hairlineStroke,
            int ripple,
            int successTint,
            int diffHighlightBg,
            int diffHighlightText) {
        this.dark = dark;
        this.containerSurface = containerSurface;
        this.chipSurface = chipSurface;
        this.accentSurface = accentSurface;
        this.accentText = accentText;
        this.primaryText = primaryText;
        this.secondaryText = secondaryText;
        this.hairlineStroke = hairlineStroke;
        this.ripple = ripple;
        this.successTint = successTint;
        this.diffHighlightBg = diffHighlightBg;
        this.diffHighlightText = diffHighlightText;
    }

    static CustomAiOverlayPalette from(Context context) {
        boolean dark = context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (dark) {
                    int surface = context.getColor(android.R.color.system_neutral1_900);
                    int chip = context.getColor(android.R.color.system_neutral2_800);
                    int accentContainer = context.getColor(android.R.color.system_accent1_700);
                    int accentOn = context.getColor(android.R.color.system_accent1_100);
                    int onSurface = context.getColor(android.R.color.system_neutral1_50);
                    int onSurfaceVariant = context.getColor(android.R.color.system_neutral2_300);
                    int accent = context.getColor(android.R.color.system_accent1_200);
                    int diffAccent = context.getColor(android.R.color.system_accent1_300);
                    return new CustomAiOverlayPalette(
                            true,
                            surface,
                            chip,
                            accentContainer,
                            accentOn,
                            onSurface,
                            onSurfaceVariant,
                            withAlpha(onSurface, 0x22),
                            withAlpha(accent, 0x33),
                            accent,
                            withAlpha(diffAccent, 0x20),
                            onSurface);
                } else {
                    int surface = context.getColor(android.R.color.system_neutral1_50);
                    int chip = context.getColor(android.R.color.system_neutral2_100);
                    int accentContainer = context.getColor(android.R.color.system_accent1_100);
                    int accentOn = context.getColor(android.R.color.system_accent1_900);
                    int onSurface = context.getColor(android.R.color.system_neutral1_900);
                    int onSurfaceVariant = context.getColor(android.R.color.system_neutral2_600);
                    int accent = context.getColor(android.R.color.system_accent1_600);
                    int diffAccent = context.getColor(android.R.color.system_accent1_500);
                    return new CustomAiOverlayPalette(
                            false,
                            surface,
                            chip,
                            accentContainer,
                            accentOn,
                            onSurface,
                            onSurfaceVariant,
                            withAlpha(onSurface, 0x1A),
                            withAlpha(accent, 0x24),
                            accent,
                            withAlpha(diffAccent, 0x18),
                            onSurface);
                }
            } catch (Throwable ignored) {
                // Fall back to Google Material 3 baseline tokens below.
            }
        }

        if (dark) {
            return new CustomAiOverlayPalette(
                    true,
                    0xFF282A2E,
                    0xFF35373C,
                    0xFF394457,
                    0xFFD3E3FD,
                    0xFFE8EAED,
                    0xFFBDC1C6,
                    0x24FFFFFF,
                    0x33A8C7FA,
                    0xFFA8C7FA,
                    0x20A8C7FA,
                    0xFFE8EAED);
        }
        return new CustomAiOverlayPalette(
                false,
                0xFFF8F9FA,
                0xFFECEFF4,
                0xFFD3E3FD,
                0xFF041E49,
                0xFF1F1F1F,
                0xFF5F6368,
                0x1A000000,
                0x240B57D0,
                0xFF0B57D0,
                0x180B57D0,
                0xFF1F1F1F);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
