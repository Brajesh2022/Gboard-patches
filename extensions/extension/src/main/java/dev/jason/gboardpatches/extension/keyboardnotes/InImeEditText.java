package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.Selection;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.EditText;

/**
 * EditText tuned for hosting inside a non-focusable IME PopupWindow.
 * Positions the cursor cleanly on tap and draws a crisp Material 3 blinking caret even
 * without Android window focus, keeping Gboard's keyboard underneath 100% active.
 */
public final class InImeEditText extends EditText {
    public interface CursorListener {
        void onFieldTapped(InImeEditText field);

        void onCursorOrTextChanged(InImeEditText field, int selStart, int selEnd);
    }

    private static final long BLINK_INTERVAL_MS = 530L;

    private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float caretWidthPx;
    private final int touchSlop;
    private final Handler blinkHandler = new Handler(Looper.getMainLooper());
    private final Runnable blinkRunnable;

    private boolean activeField;
    private boolean caretVisible = true;
    private CursorListener cursorListener;
    private float downX;
    private float downY;
    private boolean movedDuringTouch;

    public InImeEditText(Context context, int caretColor) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        this.caretWidthPx = Math.max(2f, 2f * density);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        caretPaint.setColor(caretColor);
        caretPaint.setStyle(Paint.Style.FILL);

        setShowSoftInputOnFocus(false);
        setCursorVisible(false);
        setLongClickable(false);

        this.blinkRunnable = new Runnable() {
            @Override
            public void run() {
                if (!activeField || !isAttachedToWindow()) {
                    return;
                }
                caretVisible = !caretVisible;
                invalidate();
                blinkHandler.postDelayed(this, BLINK_INTERVAL_MS);
            }
        };
    }

    public void setCursorListener(CursorListener listener) {
        this.cursorListener = listener;
    }

    public void setActiveField(boolean active) {
        if (this.activeField == active) {
            if (active) {
                resetCaretBlink();
            }
            return;
        }
        this.activeField = active;
        blinkHandler.removeCallbacks(blinkRunnable);
        if (active) {
            requestFocus();
            caretVisible = true;
            blinkHandler.postDelayed(blinkRunnable, BLINK_INTERVAL_MS);
        } else {
            caretVisible = false;
        }
        invalidate();
    }

    public boolean isActiveField() {
        return activeField;
    }

    public void resetCaretBlink() {
        if (!activeField) {
            return;
        }
        blinkHandler.removeCallbacks(blinkRunnable);
        caretVisible = true;
        invalidate();
        blinkHandler.postDelayed(blinkRunnable, BLINK_INTERVAL_MS);
    }

    public int cursorLineBottomPx() {
        Layout layout = getLayout();
        if (layout == null) {
            return getHeight();
        }
        int offset = Math.max(0, Math.min(getSelectionEnd(), length()));
        int line = layout.getLineForOffset(offset);
        return getTotalPaddingTop() + layout.getLineBottom(line);
    }

    public int cursorLineTopPx() {
        Layout layout = getLayout();
        if (layout == null) {
            return 0;
        }
        int offset = Math.max(0, Math.min(getSelectionEnd(), length()));
        int line = layout.getLineForOffset(offset);
        return getTotalPaddingTop() + layout.getLineTop(line);
    }

    @Override
    protected void onDetachedFromWindow() {
        blinkHandler.removeCallbacks(blinkRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        if (activeField) {
            resetCaretBlink();
            notifyCursorChanged();
        }
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (activeField) {
            resetCaretBlink();
            notifyCursorChanged();
        }
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                movedDuringTouch = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(event.getX() - downX, event.getY() - downY) > touchSlop) {
                    movedDuringTouch = true;
                }
                return !movedDuringTouch;
            case MotionEvent.ACTION_UP:
                if (!movedDuringTouch) {
                    int offset = getOffsetForPosition(event.getX(), event.getY());
                    int clamped = Math.max(0, Math.min(offset, length()));
                    if (getText() != null) {
                        Selection.setSelection(getText(), clamped);
                    }
                    if (cursorListener != null) {
                        cursorListener.onFieldTapped(this);
                    }
                    resetCaretBlink();
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!activeField || !caretVisible) {
            return;
        }
        Layout layout = getLayout();
        if (layout == null) {
            return;
        }
        int start = getSelectionStart();
        int end = getSelectionEnd();
        int offset = end >= 0 ? Math.min(end, length()) : length();
        if (start != end && start >= 0 && end >= 0) {
            // Selection range is already highlighted; still draw caret at active end.
            offset = Math.min(end, length());
        }
        int line = layout.getLineForOffset(offset);
        float x = getTotalPaddingLeft() + layout.getPrimaryHorizontal(offset) - getScrollX();
        float top = getTotalPaddingTop() + layout.getLineTop(line) + 2f;
        float bottom = getTotalPaddingTop() + layout.getLineBottom(line) - 2f;
        if (bottom <= top) {
            bottom = top + getTextSize();
        }
        float left = Math.max(getTotalPaddingLeft(), x);
        canvas.drawRoundRect(
                left,
                top,
                left + caretWidthPx,
                bottom,
                caretWidthPx * 0.5f,
                caretWidthPx * 0.5f,
                caretPaint);
    }

    private void notifyCursorChanged() {
        if (cursorListener != null) {
            cursorListener.onCursorOrTextChanged(this, getSelectionStart(), getSelectionEnd());
        }
    }
}
