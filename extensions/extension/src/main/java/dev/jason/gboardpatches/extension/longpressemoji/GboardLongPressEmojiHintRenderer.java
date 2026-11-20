package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.text.TextPaint;
import android.util.LruCache;

/**
 * Renders crisp, cached key-corner emoji hint bitmaps with luminance-preserving Material You
 * tonal tinting so facial expressions and icon details remain sharp on both dark and light keys.
 */
final class GboardLongPressEmojiHintRenderer {
    private static final int MAX_CACHE_ENTRIES = 64;
    private static final int ORIGINAL_HINT_ALPHA = 224; // ~88%
    private static final int MATERIAL_KEY_HINT_ALPHA = 191; // ~75%
    private static final int MATERIAL_ACCENT_HINT_ALPHA = 224; // ~88%

    private static final LruCache<String, Bitmap> BITMAP_CACHE =
            new LruCache<String, Bitmap>(MAX_CACHE_ENTRIES);

    private GboardLongPressEmojiHintRenderer() {
    }

    static void clearCache() {
        synchronized (BITMAP_CACHE) {
            BITMAP_CACHE.evictAll();
        }
    }

    static float hintSizeDp(String hintSize) {
        if (GboardLongPressEmojiSettings.SIZE_SMALL.equals(hintSize)) {
            return 9.5f;
        }
        if (GboardLongPressEmojiSettings.SIZE_LARGE.equals(hintSize)) {
            return 13.0f;
        }
        return 11.2f;
    }

    static boolean isDarkKeySurface(Context context, int sampledKeyTextColor) {
        if (sampledKeyTextColor != 0) {
            float lum = perceptualLuminance(
                    Color.red(sampledKeyTextColor),
                    Color.green(sampledKeyTextColor),
                    Color.blue(sampledKeyTextColor));
            return lum >= 0.50f;
        }
        return context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static int resolveTintColor(Context context, String colorMode, boolean darkSurface,
            int sampledKeyTextColor) {
        String normalized = GboardLongPressEmojiSettings.normalizeColorMode(colorMode);
        if (GboardLongPressEmojiSettings.COLOR_ORIGINAL.equals(normalized)) {
            return 0;
        }
        if (GboardLongPressEmojiSettings.COLOR_MATERIAL_KEY.equals(normalized)) {
            int base = sampledKeyTextColor != 0
                    ? sampledKeyTextColor
                    : (darkSurface ? 0xFFE8EAED : 0xFF3C4043);
            return withAlpha(base, MATERIAL_KEY_HINT_ALPHA);
        }
        // Default: Material Theme (Accent)
        int accent = resolveMaterialAccentColor(context, darkSurface);
        return withAlpha(accent, MATERIAL_ACCENT_HINT_ALPHA);
    }

    static int resolveMaterialAccentColor(Context context, boolean darkSurface) {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return context.getColor(darkSurface
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Throwable ignored) {
                // Fall back to Google Material 3 baseline accent tokens.
            }
        }
        return darkSurface ? 0xFFA8C7FA : 0xFF1B6EF3;
    }

    static Bitmap renderHintBitmap(Context context, String emoji, String colorMode,
            int sizePx, boolean darkSurface, int sampledKeyTextColor) {
        if (emoji == null || emoji.isEmpty() || sizePx <= 0) {
            return null;
        }
        int clampedSize = Math.max(8, Math.min(sizePx, 128));
        String normalizedMode = GboardLongPressEmojiSettings.normalizeColorMode(colorMode);
        int tintColor = resolveTintColor(context, normalizedMode, darkSurface, sampledKeyTextColor);
        String cacheKey = emoji + "|" + normalizedMode + "|" + clampedSize
                + "|" + (darkSurface ? "D" : "L") + "|" + tintColor;

        synchronized (BITMAP_CACHE) {
            Bitmap cached = BITMAP_CACHE.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
        }

        Bitmap rendered = drawGlyphBitmap(emoji, clampedSize);
        if (rendered == null) {
            return null;
        }
        if (GboardLongPressEmojiSettings.COLOR_ORIGINAL.equals(normalizedMode)) {
            applyUniformAlpha(rendered, ORIGINAL_HINT_ALPHA);
        } else {
            tintBitmapPreservingLuminance(rendered, tintColor, darkSurface);
        }

        synchronized (BITMAP_CACHE) {
            BITMAP_CACHE.put(cacheKey, rendered);
        }
        return rendered;
    }

    private static Bitmap drawGlyphBitmap(String emoji, int sizePx) {
        Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(Color.WHITE);
        paint.setTextSize(sizePx * 0.80f);

        Rect bounds = new Rect();
        paint.getTextBounds(emoji, 0, emoji.length(), bounds);
        float maxDim = Math.max(bounds.width(), bounds.height());
        if (maxDim > sizePx * 0.90f && maxDim > 0f) {
            float scale = (sizePx * 0.86f) / maxDim;
            paint.setTextSize(paint.getTextSize() * scale);
            paint.getTextBounds(emoji, 0, emoji.length(), bounds);
        }

        float centerX = sizePx * 0.5f;
        float baselineY;
        if (bounds.height() > 0) {
            baselineY = (sizePx * 0.5f) - bounds.exactCenterY();
        } else {
            Paint.FontMetrics metrics = paint.getFontMetrics();
            baselineY = (sizePx * 0.5f) - ((metrics.ascent + metrics.descent) * 0.5f);
        }
        canvas.drawText(emoji, centerX, baselineY, paint);
        return bitmap;
    }

    private static void applyUniformAlpha(Bitmap bitmap, int targetAlpha) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int a = (p >>> 24) & 0xFF;
            if (a == 0) {
                continue;
            }
            int scaledA = (a * targetAlpha) / 255;
            pixels[i] = (scaledA << 24) | (p & 0x00FFFFFF);
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    /**
     * Recolors a rendered color-emoji bitmap to match a Material theme color while preserving
     * internal luminance contrast (so eyes, smiles, and icon strokes stay crisp instead of
     * collapsing into a flat silhouette).
     */
    static void tintBitmapPreservingLuminance(Bitmap bitmap, int tintColor, boolean darkSurface) {
        if (bitmap == null) {
            return;
        }
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);

        float minL = 1f;
        float maxL = 0f;
        boolean hasOpaque = false;
        for (int p : pixels) {
            int a = (p >>> 24) & 0xFF;
            if (a < 24) {
                continue;
            }
            float l = perceptualLuminance((p >>> 16) & 0xFF, (p >>> 8) & 0xFF, p & 0xFF);
            if (l < minL) minL = l;
            if (l > maxL) maxL = l;
            hasOpaque = true;
        }
        if (!hasOpaque) {
            return;
        }

        int tintA = Color.alpha(tintColor);
        if (tintA == 0) {
            tintA = 255;
        }
        int tintR = Color.red(tintColor);
        int tintG = Color.green(tintColor);
        int tintB = Color.blue(tintColor);
        float span = maxL - minL;
        boolean flatGlyph = span < 0.14f;

        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int a = (p >>> 24) & 0xFF;
            if (a == 0) {
                continue;
            }
            int outA = (a * tintA) / 255;
            int outR;
            int outG;
            int outB;

            if (flatGlyph) {
                outR = tintR;
                outG = tintG;
                outB = tintB;
            } else {
                float l = perceptualLuminance((p >>> 16) & 0xFF, (p >>> 8) & 0xFF, p & 0xFF);
                float norm = clamp((l - minL) / span, 0f, 1f);
                float curved = (float) Math.pow(norm, 0.85);
                if (darkSurface) {
                    // Dark keys: bright emoji areas take full Material tint; dark details (eyes,
                    // outlines, smiles) shade deeply so facial contrast cuts cleanly through.
                    float shade = 0.18f + 0.82f * curved;
                    outR = clampChannel(Math.round(tintR * shade));
                    outG = clampChannel(Math.round(tintG * shade));
                    outB = clampChannel(Math.round(tintB * shade));
                } else {
                    // Light keys: dark features (eyes, outlines) stay crisp deep accent; bright
                    // fills lift gently toward a softer Material tonal tint.
                    if (curved < 0.45f) {
                        float t = curved / 0.45f;
                        float shade = 0.45f + 0.55f * t;
                        outR = clampChannel(Math.round(tintR * shade));
                        outG = clampChannel(Math.round(tintG * shade));
                        outB = clampChannel(Math.round(tintB * shade));
                    } else {
                        float t = (curved - 0.45f) / 0.55f;
                        float lift = 0.42f * t;
                        outR = clampChannel(Math.round(tintR + (255 - tintR) * lift));
                        outG = clampChannel(Math.round(tintG + (255 - tintG) * lift));
                        outB = clampChannel(Math.round(tintB + (255 - tintB) * lift));
                    }
                }
            }
            pixels[i] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    static float perceptualLuminance(int r, int g, int b) {
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampChannel(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
