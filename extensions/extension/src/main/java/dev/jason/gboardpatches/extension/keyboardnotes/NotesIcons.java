package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Crisp 24dp Material Symbols vector drawables drawn via anti-aliased Canvas geometry.
 * Keeps UI chrome 100% native Google-style with zero emojis or raster bitmaps.
 */
final class NotesIcons {
    static final int ARROW_BACK = 1;
    static final int ADD = 2;
    static final int CAPTURE = 3;
    static final int EDIT = 4;
    static final int PIN_FILLED = 5;
    static final int PIN_OUTLINE = 6;
    static final int COPY = 7;
    static final int DELETE = 8;
    static final int CLOSE = 9;
    static final int NOTE_OUTLINE = 10;
    static final int CHEVRON_DOWN = 11;

    private NotesIcons() {
    }

    static Drawable create(Context context, int icon, int color, int sizeDp) {
        float density = context != null ? context.getResources().getDisplayMetrics().density : 1f;
        return new VectorDrawable(icon, color, Math.max(1, Math.round(sizeDp * density)));
    }

    private static final class VectorDrawable extends Drawable {
        private final int icon;
        private final int sizePx;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        VectorDrawable(int icon, int color, int sizePx) {
            this.icon = icon;
            this.sizePx = sizePx;
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setColor(color);

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float w = bounds.width();
            float h = bounds.height();
            float side = Math.min(w, h);
            if (side <= 0f) {
                return;
            }
            float scale = side / 24f;
            float ox = bounds.left + (w - side) * 0.5f;
            float oy = bounds.top + (h - side) * 0.5f;

            canvas.save();
            canvas.translate(ox, oy);
            canvas.scale(scale, scale);
            strokePaint.setStrokeWidth(1.85f);

            switch (icon) {
                case ARROW_BACK:
                    drawArrowBack(canvas);
                    break;
                case ADD:
                    drawAdd(canvas);
                    break;
                case CAPTURE:
                    drawCapture(canvas);
                    break;
                case EDIT:
                    drawEdit(canvas);
                    break;
                case PIN_FILLED:
                    drawPin(canvas, true);
                    break;
                case PIN_OUTLINE:
                    drawPin(canvas, false);
                    break;
                case COPY:
                    drawCopy(canvas);
                    break;
                case DELETE:
                    drawDelete(canvas);
                    break;
                case CLOSE:
                    drawClose(canvas);
                    break;
                case NOTE_OUTLINE:
                    drawNoteOutline(canvas);
                    break;
                case CHEVRON_DOWN:
                    drawChevronDown(canvas);
                    break;
                default:
                    break;
            }
            canvas.restore();
        }

        private void drawArrowBack(Canvas canvas) {
            path.reset();
            path.moveTo(19f, 12f);
            path.lineTo(5.5f, 12f);
            path.moveTo(11.5f, 6f);
            path.lineTo(5.5f, 12f);
            path.lineTo(11.5f, 18f);
            canvas.drawPath(path, strokePaint);
        }

        private void drawAdd(Canvas canvas) {
            path.reset();
            path.moveTo(12f, 5.5f);
            path.lineTo(12f, 18.5f);
            path.moveTo(5.5f, 12f);
            path.lineTo(18.5f, 12f);
            canvas.drawPath(path, strokePaint);
        }

        /** Downward save-into-tray icon for 1-tap capturing text from the active input field. */
        private void drawCapture(Canvas canvas) {
            path.reset();
            path.moveTo(12f, 4.5f);
            path.lineTo(12f, 14.5f);
            path.moveTo(8.2f, 10.8f);
            path.lineTo(12f, 14.6f);
            path.lineTo(15.8f, 10.8f);
            canvas.drawPath(path, strokePaint);

            path.reset();
            path.moveTo(5f, 15.5f);
            path.lineTo(5f, 18.2f);
            path.quadTo(5f, 19.5f, 6.3f, 19.5f);
            path.lineTo(17.7f, 19.5f);
            path.quadTo(19f, 19.5f, 19f, 18.2f);
            path.lineTo(19f, 15.5f);
            canvas.drawPath(path, strokePaint);
        }

        private void drawEdit(Canvas canvas) {
            strokePaint.setStrokeWidth(1.75f);
            path.reset();
            path.moveTo(4.5f, 19.5f);
            path.lineTo(8.3f, 18.7f);
            path.lineTo(18.7f, 8.3f);
            path.quadTo(19.6f, 7.4f, 18.7f, 6.5f);
            path.lineTo(17.5f, 5.3f);
            path.quadTo(16.6f, 4.4f, 15.7f, 5.3f);
            path.lineTo(5.3f, 15.7f);
            path.close();
            canvas.drawPath(path, strokePaint);
        }

        private void drawPin(Canvas canvas, boolean filled) {
            canvas.save();
            canvas.rotate(45f, 12f, 12f);
            path.reset();
            path.moveTo(9f, 4.5f);
            path.lineTo(15f, 4.5f);
            path.lineTo(14.3f, 11.2f);
            path.lineTo(16.8f, 13.5f);
            path.lineTo(16.8f, 15f);
            path.lineTo(7.2f, 15f);
            path.lineTo(7.2f, 13.5f);
            path.lineTo(9.7f, 11.2f);
            path.close();
            if (filled) {
                canvas.drawPath(path, fillPaint);
            } else {
                strokePaint.setStrokeWidth(1.7f);
                canvas.drawPath(path, strokePaint);
            }
            strokePaint.setStrokeWidth(1.85f);
            canvas.drawLine(12f, 15f, 12f, 20.2f, strokePaint);
            canvas.restore();
        }

        private void drawCopy(Canvas canvas) {
            strokePaint.setStrokeWidth(1.75f);
            rect.set(8.5f, 7.5f, 18.5f, 19.5f);
            canvas.drawRoundRect(rect, 2f, 2f, strokePaint);
            path.reset();
            path.moveTo(15.5f, 7.5f);
            path.lineTo(15.5f, 6f);
            path.quadTo(15.5f, 4.5f, 14f, 4.5f);
            path.lineTo(7f, 4.5f);
            path.quadTo(5.5f, 4.5f, 5.5f, 6f);
            path.lineTo(5.5f, 15f);
            path.quadTo(5.5f, 16.5f, 7f, 16.5f);
            path.lineTo(8.5f, 16.5f);
            canvas.drawPath(path, strokePaint);
        }

        private void drawDelete(Canvas canvas) {
            strokePaint.setStrokeWidth(1.75f);
            canvas.drawLine(5.5f, 7f, 18.5f, 7f, strokePaint);
            path.reset();
            path.moveTo(9.5f, 7f);
            path.lineTo(9.5f, 5.2f);
            path.quadTo(9.5f, 4.5f, 10.2f, 4.5f);
            path.lineTo(13.8f, 4.5f);
            path.quadTo(14.5f, 4.5f, 14.5f, 5.2f);
            path.lineTo(14.5f, 7f);
            canvas.drawPath(path, strokePaint);

            path.reset();
            path.moveTo(7f, 7f);
            path.lineTo(7.8f, 18.2f);
            path.quadTo(7.9f, 19.5f, 9.2f, 19.5f);
            path.lineTo(14.8f, 19.5f);
            path.quadTo(16.1f, 19.5f, 16.2f, 18.2f);
            path.lineTo(17f, 7f);
            canvas.drawPath(path, strokePaint);
        }

        private void drawClose(Canvas canvas) {
            path.reset();
            path.moveTo(6.5f, 6.5f);
            path.lineTo(17.5f, 17.5f);
            path.moveTo(17.5f, 6.5f);
            path.lineTo(6.5f, 17.5f);
            canvas.drawPath(path, strokePaint);
        }

        private void drawNoteOutline(Canvas canvas) {
            strokePaint.setStrokeWidth(1.75f);
            path.reset();
            path.moveTo(6.2f, 4.5f);
            path.lineTo(17.8f, 4.5f);
            path.quadTo(19.5f, 4.5f, 19.5f, 6.2f);
            path.lineTo(19.5f, 14.2f);
            path.lineTo(14.2f, 19.5f);
            path.lineTo(6.2f, 19.5f);
            path.quadTo(4.5f, 19.5f, 4.5f, 17.8f);
            path.lineTo(4.5f, 6.2f);
            path.quadTo(4.5f, 4.5f, 6.2f, 4.5f);
            path.close();
            canvas.drawPath(path, strokePaint);

            path.reset();
            path.moveTo(14.2f, 19.5f);
            path.lineTo(14.2f, 15.2f);
            path.quadTo(14.2f, 14.2f, 15.2f, 14.2f);
            path.lineTo(19.5f, 14.2f);
            canvas.drawPath(path, strokePaint);

            canvas.drawLine(8f, 9.2f, 16f, 9.2f, strokePaint);
            canvas.drawLine(8f, 12.8f, 12.5f, 12.8f, strokePaint);
        }

        private void drawChevronDown(Canvas canvas) {
            path.reset();
            path.moveTo(6.5f, 9.2f);
            path.lineTo(12f, 14.8f);
            path.lineTo(17.5f, 9.2f);
            canvas.drawPath(path, strokePaint);
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }

        @Override
        public void setAlpha(int alpha) {
            strokePaint.setAlpha(alpha);
            fillPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            strokePaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
