package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;

/** Authentic Google Material You / Gboard dynamic surface & typography tokens for Keyboard Notes. */
final class NotesPalette {
    final boolean dark;
    final int panelSurface;
    final int cardSurface;
    final int accentSurface;
    final int accentText;
    final int accentTint;
    final int primaryText;
    final int secondaryText;
    final int mutedIcon;
    final int hairlineStroke;
    final int ripple;
    final int dangerText;
    final int scrim;
    final int toastSurface;
    final int toastText;
    final int toastActionText;

    private NotesPalette(
            boolean dark,
            int panelSurface,
            int cardSurface,
            int accentSurface,
            int accentText,
            int accentTint,
            int primaryText,
            int secondaryText,
            int mutedIcon,
            int hairlineStroke,
            int ripple,
            int dangerText,
            int scrim,
            int toastSurface,
            int toastText,
            int toastActionText) {
        this.dark = dark;
        this.panelSurface = panelSurface;
        this.cardSurface = cardSurface;
        this.accentSurface = accentSurface;
        this.accentText = accentText;
        this.accentTint = accentTint;
        this.primaryText = primaryText;
        this.secondaryText = secondaryText;
        this.mutedIcon = mutedIcon;
        this.hairlineStroke = hairlineStroke;
        this.ripple = ripple;
        this.dangerText = dangerText;
        this.scrim = scrim;
        this.toastSurface = toastSurface;
        this.toastText = toastText;
        this.toastActionText = toastActionText;
    }

    static NotesPalette from(Context context) {
        boolean dark = context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (dark) {
                    int surface = context.getColor(android.R.color.system_neutral1_900);
                    int card = context.getColor(android.R.color.system_neutral2_800);
                    int accentContainer = context.getColor(android.R.color.system_accent1_700);
                    int accentOn = context.getColor(android.R.color.system_accent1_100);
                    int accent = context.getColor(android.R.color.system_accent1_200);
                    int onSurface = context.getColor(android.R.color.system_neutral1_50);
                    int onSurfaceVariant = context.getColor(android.R.color.system_neutral2_300);
                    int inverseSurface = context.getColor(android.R.color.system_neutral1_100);
                    int inverseOnSurface = context.getColor(android.R.color.system_neutral1_900);
                    int inverseAccent = context.getColor(android.R.color.system_accent1_600);
                    return new NotesPalette(
                            true,
                            surface,
                            card,
                            accentContainer,
                            accentOn,
                            accent,
                            onSurface,
                            onSurfaceVariant,
                            withAlpha(onSurfaceVariant, 0xA6),
                            withAlpha(onSurface, 0x1A),
                            withAlpha(accent, 0x2E),
                            0xFFF2B8B5,
                            0x66000000,
                            inverseSurface,
                            inverseOnSurface,
                            inverseAccent);
                } else {
                    int surface = context.getColor(android.R.color.system_neutral1_50);
                    int card = context.getColor(android.R.color.system_neutral2_100);
                    int accentContainer = context.getColor(android.R.color.system_accent1_100);
                    int accentOn = context.getColor(android.R.color.system_accent1_900);
                    int accent = context.getColor(android.R.color.system_accent1_600);
                    int onSurface = context.getColor(android.R.color.system_neutral1_900);
                    int onSurfaceVariant = context.getColor(android.R.color.system_neutral2_600);
                    int inverseSurface = context.getColor(android.R.color.system_neutral1_800);
                    int inverseOnSurface = context.getColor(android.R.color.system_neutral1_50);
                    int inverseAccent = context.getColor(android.R.color.system_accent1_200);
                    return new NotesPalette(
                            false,
                            surface,
                            card,
                            accentContainer,
                            accentOn,
                            accent,
                            onSurface,
                            onSurfaceVariant,
                            withAlpha(onSurfaceVariant, 0xA6),
                            withAlpha(onSurface, 0x14),
                            withAlpha(accent, 0x22),
                            0xFFB3261E,
                            0x52000000,
                            inverseSurface,
                            inverseOnSurface,
                            inverseAccent);
                }
            } catch (Throwable ignored) {
                // Fall back to Google Material 3 baseline tokens below.
            }
        }

        if (dark) {
            return new NotesPalette(
                    true,
                    0xFF1F1F1F,
                    0xFF2D2F33,
                    0xFF394457,
                    0xFFD3E3FD,
                    0xFFA8C7FA,
                    0xFFE8EAED,
                    0xFFBDC1C6,
                    0xA6BDC1C6,
                    0x1AFFFFFF,
                    0x2EA8C7FA,
                    0xFFF2B8B5,
                    0x66000000,
                    0xFFE3E3E3,
                    0xFF1F1F1F,
                    0xFF0B57D0);
        }
        return new NotesPalette(
                false,
                0xFFF8F9FA,
                0xFFECEFF4,
                0xFFD3E3FD,
                0xFF041E49,
                0xFF0B57D0,
                0xFF1F1F1F,
                0xFF5F6368,
                0xA65F6368,
                0x14000000,
                0x220B57D0,
                0xFFB3261E,
                0x52000000,
                0xFF303030,
                0xFFF2F2F2,
                0xFFA8C7FA);
    }

    static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
