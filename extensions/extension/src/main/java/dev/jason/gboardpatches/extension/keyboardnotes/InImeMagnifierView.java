package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Pure Canvas-rendered Material 3 zoomed magnifier pill for in-IME cursor and selection handle
 * dragging. Renders vector-sharp zoomed text directly from {@link InImeEditText} so it works
 * identically across all Android versions and OEMs inside a non-focusable IME PopupWindow.
 */
public final class InImeMagnifierView extends View {
    private static final float ZOOM_SCALE = 1.35f;
    private static final int WIDTH_DP = 112;
    private static final int HEIGHT_DP = 46;
    private static final int VERTICAL_GAP_DP = 28;

    private final int surfaceColor;
    private final int loupeWidthPx;
    private final int loupeHeightPx;
    private final int verticalGapPx;
    private final int edgePadPx;
    private final float cornerRadiusPx;
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF boundsRect = new RectF();

    private InImeEditText targetField;
    private float sourceX;
    private float sourceY;

    public InImeMagnifierView(Context context, int surfaceColor, int strokeColor) {
        super(context);
        this.surfaceColor = surfaceColor;
        float density = context.getResources().getDisplayMetrics().density;
        this.loupeWidthPx = Math.max(1, Math.round(WIDTH_DP * density));
        this.loupeHeightPx = Math.max(1, Math.round(HEIGHT_DP * density));
        this.verticalGapPx = Math.max(1, Math.round(VERTICAL_GAP_DP * density));
        this.edgePadPx = Math.max(1, Math.round(8 * density));
        this.cornerRadiusPx = loupeHeightPx * 0.5f;

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(strokeColor);
        borderPaint.setStrokeWidth(Math.max(1f, 1f * density));

        GradientDrawable shadowBg = new GradientDrawable();
        shadowBg.setColor(surfaceColor);
        shadowBg.setCornerRadius(cornerRadiusPx);
        setBackground(shadowBg);
        setElevation(Math.max(1f, 10f * density));
        setVisibility(View.GONE);
    }

    public FrameLayout.LayoutParams createOverlayLayoutParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(loupeWidthPx, loupeHeightPx);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    public void showAt(FrameLayout backdrop, InImeEditText field, float srcX, float srcY) {
        if (backdrop == null || field == null || !field.isAttachedToWindow()) {
            hide();
            return;
        }
        int backdropW = backdrop.getWidth();
        int backdropH = backdrop.getHeight();
        if (backdropW <= 0 || backdropH <= 0) {
            return;
        }

        this.targetField = field;
        this.sourceX = srcX;
        this.sourceY = srcY;

        int[] fieldLoc = new int[2];
        int[] backdropLoc = new int[2];
        field.getLocationInWindow(fieldLoc);
        backdrop.getLocationInWindow(backdropLoc);

        float anchorX = (fieldLoc[0] - backdropLoc[0]) + srcX;
        float anchorY = (fieldLoc[1] - backdropLoc[1]) + srcY;

        int maxX = Math.max(edgePadPx, backdropW - loupeWidthPx - edgePadPx);
        int targetX = Math.max(edgePadPx,
                Math.min(maxX, Math.round(anchorX - loupeWidthPx * 0.5f)));

        int topPadding = backdrop.getPaddingTop();
        int minY = topPadding + Math.max(1, edgePadPx / 2);
        int maxY = Math.max(minY, backdropH - loupeHeightPx - edgePadPx);
        int targetY = Math.max(minY,
                Math.min(maxY, Math.round(anchorY - loupeHeightPx - verticalGapPx)));

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        if (lp != null) {
            lp.leftMargin = targetX;
            lp.topMargin = targetY - topPadding;
            setLayoutParams(lp);
        }
        if (getVisibility() != View.VISIBLE) {
            setVisibility(View.VISIBLE);
            bringToFront();
        }
        invalidate();
    }

    public void hide() {
        targetField = null;
        if (getVisibility() != View.GONE) {
            setVisibility(View.GONE);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        boundsRect.set(0f, 0f, w, h);
        clipPath.reset();
        clipPath.addRoundRect(boundsRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (targetField == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        int save = canvas.save();
        try {
            canvas.clipPath(clipPath);
            canvas.drawColor(surfaceColor);
            canvas.translate(getWidth() * 0.5f, getHeight() * 0.5f);
            canvas.scale(ZOOM_SCALE, ZOOM_SCALE);
            canvas.translate(-sourceX, -sourceY);
            targetField.drawForMagnifier(canvas);
        } finally {
            canvas.restoreToCount(save);
        }

        float inset = borderPaint.getStrokeWidth() * 0.5f;
        boundsRect.set(inset, inset, getWidth() - inset, getHeight() - inset);
        canvas.drawRoundRect(boundsRect, cornerRadiusPx, cornerRadiusPx, borderPaint);
    }
}
