package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;

import androidx.annotation.RequiresApi;

/**
 * Hardware-accelerated overlay Drawable that renders the watermark bitmap over keyboard keys
 * with configurable opacity, scale, X/Y offset, rotation, blend mode, and adaptive/Material You
 * tinting.
 *
 * <p>Shared identically by the live IME {@code ViewOverlay} and the interactive Settings preview.
 */
public final class GboardKeyboardWatermarkDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix drawMatrix = new Matrix();

    private Bitmap bitmap;
    private GboardKeyboardWatermarkSettings.Snapshot snapshot =
            GboardKeyboardWatermarkSettings.defaultSnapshot();
    private boolean darkKeyboard = true;
    private Context tintContext;
    private int resolvedTintColor;
    private boolean tintEnabled;
    private int externalAlpha = 255;

    public GboardKeyboardWatermarkDrawable() {
    }

    public void update(
            Context context,
            Bitmap bitmap,
            GboardKeyboardWatermarkSettings.Snapshot snapshot,
            boolean darkKeyboard) {
        this.tintContext = context;
        this.bitmap = bitmap;
        this.snapshot = snapshot != null
                ? snapshot
                : GboardKeyboardWatermarkSettings.defaultSnapshot();
        this.darkKeyboard = darkKeyboard;
        updatePaint();
        invalidateSelf();
    }

    public GboardKeyboardWatermarkSettings.Snapshot getSnapshot() {
        return snapshot;
    }

    public int getResolvedTintColor() {
        return resolvedTintColor;
    }

    public boolean isTintEnabled() {
        return tintEnabled;
    }

    private void updatePaint() {
        int baseAlpha = Math.round((snapshot.opacityPercent * 255f) / 100f);
        int effectiveAlpha = Math.max(0, Math.min(255, (baseAlpha * externalAlpha) / 255));
        paint.setAlpha(effectiveAlpha);
        applyBlendMode(paint, snapshot.blendMode);

        String mode = snapshot.tintMode;
        if (GboardKeyboardWatermarkSettings.TINT_ORIGINAL.equals(mode)) {
            tintEnabled = false;
            resolvedTintColor = 0;
            paint.setColorFilter(null);
            return;
        }

        tintEnabled = true;
        resolvedTintColor = resolveTintColor(tintContext, snapshot, darkKeyboard);
        paint.setColorFilter(new PorterDuffColorFilter(resolvedTintColor, PorterDuff.Mode.SRC_IN));
    }

    static void applyBlendMode(Paint targetPaint, String blendMode) {
        String normalized = GboardKeyboardWatermarkSettings.normalizeBlendMode(blendMode);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            BlendMode mode = resolveBlendModeQ(normalized);
            targetPaint.setBlendMode(mode);
            return;
        }
        PorterDuff.Mode legacyMode = resolveLegacyPorterDuffMode(normalized);
        targetPaint.setXfermode(legacyMode == null ? null : new PorterDuffXfermode(legacyMode));
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static BlendMode resolveBlendModeQ(String blendMode) {
        switch (blendMode) {
            case GboardKeyboardWatermarkSettings.BLEND_SCREEN:
                return BlendMode.SCREEN;
            case GboardKeyboardWatermarkSettings.BLEND_OVERLAY:
                return BlendMode.OVERLAY;
            case GboardKeyboardWatermarkSettings.BLEND_SOFT_LIGHT:
                return BlendMode.SOFT_LIGHT;
            case GboardKeyboardWatermarkSettings.BLEND_MULTIPLY:
                return BlendMode.MULTIPLY;
            case GboardKeyboardWatermarkSettings.BLEND_PLUS:
                return BlendMode.PLUS;
            case GboardKeyboardWatermarkSettings.BLEND_NORMAL:
            default:
                return BlendMode.SRC_OVER;
        }
    }

    private static PorterDuff.Mode resolveLegacyPorterDuffMode(String blendMode) {
        switch (blendMode) {
            case GboardKeyboardWatermarkSettings.BLEND_SCREEN:
                return PorterDuff.Mode.SCREEN;
            case GboardKeyboardWatermarkSettings.BLEND_OVERLAY:
                return PorterDuff.Mode.OVERLAY;
            case GboardKeyboardWatermarkSettings.BLEND_MULTIPLY:
                return PorterDuff.Mode.MULTIPLY;
            case GboardKeyboardWatermarkSettings.BLEND_PLUS:
                return PorterDuff.Mode.ADD;
            case GboardKeyboardWatermarkSettings.BLEND_SOFT_LIGHT:
            case GboardKeyboardWatermarkSettings.BLEND_NORMAL:
            default:
                return null;
        }
    }

    public static int resolveTintColor(
            Context context,
            GboardKeyboardWatermarkSettings.Snapshot snapshot,
            boolean darkKeyboard) {
        String mode = snapshot == null
                ? GboardKeyboardWatermarkSettings.DEFAULT_TINT_MODE
                : snapshot.tintMode;
        switch (mode) {
            case GboardKeyboardWatermarkSettings.TINT_MATERIAL_ACCENT:
                return resolveMaterialAccent(context, darkKeyboard);
            case GboardKeyboardWatermarkSettings.TINT_SPIDER_RED:
                return GboardKeyboardWatermarkSettings.SPIDER_RED_COLOR;
            case GboardKeyboardWatermarkSettings.TINT_WHITE:
                return Color.WHITE;
            case GboardKeyboardWatermarkSettings.TINT_BLACK:
                return Color.BLACK;
            case GboardKeyboardWatermarkSettings.TINT_CUSTOM:
                return GboardKeyboardWatermarkSettings.parseHexColor(
                        snapshot.customTintHex, Color.WHITE);
            case GboardKeyboardWatermarkSettings.TINT_AUTO:
            default:
                return darkKeyboard
                        ? GboardKeyboardWatermarkSettings.AUTO_DARK_SURFACE_COLOR
                        : GboardKeyboardWatermarkSettings.AUTO_LIGHT_SURFACE_COLOR;
        }
    }

    private static int resolveMaterialAccent(Context context, boolean darkKeyboard) {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return context.getColor(darkKeyboard
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Throwable ignored) {
                // Fall back to Google Material 3 baseline accent tokens.
            }
        }
        return darkKeyboard ? 0xFFA8C7FA : 0xFF1B6EF3;
    }

    @Override
    public void draw(Canvas canvas) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        Rect bounds = getBounds();
        int width = bounds.width();
        int height = bounds.height();
        if (width <= 0 || height <= 0) {
            return;
        }
        int bmpW = bitmap.getWidth();
        int bmpH = bitmap.getHeight();
        if (bmpW <= 0 || bmpH <= 0) {
            return;
        }

        // Fit proportionally within the target bounds at 100%, then apply user scale.
        float fitScale = Math.min((float) width / bmpW, (float) height / bmpH);
        float scale = fitScale * (snapshot.scalePercent / 100f);

        float centerX = bounds.exactCenterX() + (width * (snapshot.offsetXPercent / 100f));
        float centerY = bounds.exactCenterY() + (height * (snapshot.offsetYPercent / 100f));

        drawMatrix.reset();
        drawMatrix.postTranslate(-bmpW * 0.5f, -bmpH * 0.5f);
        drawMatrix.postScale(scale, scale);
        if (snapshot.rotationDegrees != 0) {
            drawMatrix.postRotate(snapshot.rotationDegrees);
        }
        drawMatrix.postTranslate(centerX, centerY);

        int save = canvas.save();
        try {
            canvas.clipRect(bounds);
            canvas.drawBitmap(bitmap, drawMatrix, paint);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        externalAlpha = Math.max(0, Math.min(255, alpha));
        updatePaint();
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
