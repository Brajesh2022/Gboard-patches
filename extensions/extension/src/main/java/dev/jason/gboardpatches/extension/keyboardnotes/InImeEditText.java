package dev.jason.gboardpatches.extension.keyboardnotes;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Layout;
import android.text.Selection;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.EditText;

/**
 * EditText tuned for hosting inside a non-focusable IME PopupWindow.
 * Positions the cursor cleanly on tap, draws a crisp Material 3 blinking caret, and provides
 * native-grade long-press/double-tap word selection with translucent selection highlight and
 * draggable Material 3 teardrop selection handles — all without taking Android window focus so
 * Gboard underneath remains 100% active.
 */
public final class InImeEditText extends EditText {
    public interface CursorListener {
        void onFieldTapped(InImeEditText field);

        void onCursorOrTextChanged(InImeEditText field, int selStart, int selEnd);
    }

    public interface MagnifierListener {
        void onMagnifierMove(InImeEditText field, float sourceX, float sourceY);

        void onMagnifierHide();
    }

    private static final long BLINK_INTERVAL_MS = 530L;
    private static final long INSERTION_HANDLE_TIMEOUT_MS = 4_000L;
    private static final int DRAG_NONE = 0;
    private static final int DRAG_START_HANDLE = 1;
    private static final int DRAG_END_HANDLE = 2;
    private static final int DRAG_LONG_PRESS_EXTEND = 3;
    private static final int DRAG_CURSOR_HANDLE = 4;

    private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF highlightRect = new RectF();
    private final Path handlePath = new Path();
    private final float caretWidthPx;
    private final float selectionCornerPx;
    private final float handleRadiusPx;
    private final float handleHitRadiusPx;
    private final float handleHitBiasYPx;
    private final int touchSlop;
    private final int doubleTapSlop;
    private final long longPressTimeoutMs;
    private final long doubleTapTimeoutMs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable blinkRunnable;
    private final Runnable longPressRunnable;
    private final Runnable hideInsertionHandleRunnable;

    private boolean activeField;
    private boolean caretVisible = true;
    private boolean insertionHandleVisible;
    private boolean drawingForMagnifier;
    private CursorListener cursorListener;
    private MagnifierListener magnifierListener;
    private float downX;
    private float downY;
    private float lastTouchX;
    private boolean movedDuringTouch;
    private boolean horizontalPanning;
    private int dragMode = DRAG_NONE;
    private int dragAnchorStart;
    private int dragAnchorEnd;
    private float dragTouchOffsetX;
    private float dragTouchOffsetY;
    private long lastTapUpTimeMs;
    private float lastTapUpX;
    private float lastTapUpY;

    public InImeEditText(Context context, int caretColor) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        this.caretWidthPx = Math.max(2f, 2f * density);
        this.selectionCornerPx = 3f * density;
        this.handleRadiusPx = 7.5f * density;
        this.handleHitRadiusPx = 30f * density;
        this.handleHitBiasYPx = 4f * density;
        ViewConfiguration vc = ViewConfiguration.get(context);
        this.touchSlop = vc.getScaledTouchSlop();
        this.doubleTapSlop = vc.getScaledDoubleTapSlop();
        this.longPressTimeoutMs = ViewConfiguration.getLongPressTimeout();
        this.doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout();

        caretPaint.setColor(caretColor);
        caretPaint.setStyle(Paint.Style.FILL);

        selectionPaint.setColor(Color.argb(
                0x46,
                Color.red(caretColor),
                Color.green(caretColor),
                Color.blue(caretColor)));
        selectionPaint.setStyle(Paint.Style.FILL);

        handlePaint.setColor(caretColor);
        handlePaint.setStyle(Paint.Style.FILL);

        setShowSoftInputOnFocus(false);
        setCursorVisible(false);
        setHighlightColor(Color.TRANSPARENT);
        setLongClickable(false);

        this.blinkRunnable = new Runnable() {
            @Override
            public void run() {
                if (!activeField || !isAttachedToWindow()) {
                    return;
                }
                caretVisible = !caretVisible;
                invalidate();
                mainHandler.postDelayed(this, BLINK_INTERVAL_MS);
            }
        };
        this.longPressRunnable = this::performLongPressWordSelection;
        this.hideInsertionHandleRunnable = () -> {
            if (dragMode == DRAG_CURSOR_HANDLE) {
                return;
            }
            if (insertionHandleVisible) {
                insertionHandleVisible = false;
                invalidate();
            }
        };
    }

    public void setCursorListener(CursorListener listener) {
        this.cursorListener = listener;
    }

    public void setMagnifierListener(MagnifierListener listener) {
        this.magnifierListener = listener;
    }

    /** Renders text, selection highlight, and caret stem without handles into a zoomed Canvas. */
    public void drawForMagnifier(Canvas canvas) {
        if (canvas == null) {
            return;
        }
        drawingForMagnifier = true;
        int save = canvas.save();
        try {
            canvas.translate(-getScrollX(), -getScrollY());
            onDraw(canvas);
        } finally {
            canvas.restoreToCount(save);
            drawingForMagnifier = false;
        }
    }

    public void setActiveField(boolean active) {
        if (this.activeField == active) {
            if (active) {
                resetCaretBlink();
            }
            return;
        }
        this.activeField = active;
        mainHandler.removeCallbacks(blinkRunnable);
        mainHandler.removeCallbacks(longPressRunnable);
        mainHandler.removeCallbacks(hideInsertionHandleRunnable);
        if (active) {
            requestFocus();
            caretVisible = true;
            mainHandler.postDelayed(blinkRunnable, BLINK_INTERVAL_MS);
        } else {
            caretVisible = false;
            insertionHandleVisible = false;
            hideMagnifier();
            collapseSelectionToEnd();
        }
        invalidate();
    }

    public boolean isActiveField() {
        return activeField;
    }

    public boolean isInsertionHandleVisible() {
        return insertionHandleVisible;
    }

    public void showInsertionHandle() {
        if (!activeField || length() == 0 || hasTextSelection()) {
            hideInsertionHandle();
            return;
        }
        insertionHandleVisible = true;
        mainHandler.removeCallbacks(hideInsertionHandleRunnable);
        mainHandler.postDelayed(hideInsertionHandleRunnable, INSERTION_HANDLE_TIMEOUT_MS);
        invalidate();
    }

    public void hideInsertionHandle() {
        mainHandler.removeCallbacks(hideInsertionHandleRunnable);
        if (insertionHandleVisible) {
            insertionHandleVisible = false;
            invalidate();
        }
    }

    public boolean hasTextSelection() {
        int start = getSelectionStart();
        int end = getSelectionEnd();
        return start >= 0 && end >= 0 && start != end;
    }

    public boolean isDraggingSelection() {
        return dragMode != DRAG_NONE;
    }

    /**
     * Returns {@code true} when {@code (localX, localY)} (in this view's local coordinates,
     * including regions slightly below the bottom edge where teardrop handles overhang) hits an
     * active selection or insertion handle.
     */
    public boolean isPointOnSelectionHandle(float localX, float localY) {
        return hitTestSelectionHandle(localX, localY) != DRAG_NONE;
    }

    /**
     * Populates {@code out} with the visual bounds of the active selection in this view's local
     * coordinate space (accounting for padding and internal scroll). Returns {@code false} if no
     * selection or layout is available.
     */
    public boolean computeSelectionBoundsInView(RectF out) {
        if (out == null || !activeField || !hasTextSelection()) {
            return false;
        }
        Layout layout = getLayout();
        int len = length();
        if (layout == null || len == 0) {
            return false;
        }
        int selMin = Math.max(0, Math.min(Math.min(getSelectionStart(), getSelectionEnd()), len));
        int selMax = Math.max(selMin, Math.min(Math.max(getSelectionStart(), getSelectionEnd()), len));
        if (selMin >= selMax) {
            return false;
        }
        int startLine = layout.getLineForOffset(selMin);
        int endLine = layout.getLineForOffset(Math.max(selMin, selMax - 1));
        int lineCount = layout.getLineCount();

        float startX = computeOffsetX(layout, startLine, selMin, false);
        float endX;
        if (startLine == endLine) {
            endX = computeOffsetX(layout, endLine, selMax, true);
        } else {
            // Anchor horizontal center to the top line of a multi-line selection.
            int firstLineVisEnd = layout.getLineVisibleEnd(startLine);
            endX = computeOffsetX(layout, startLine, firstLineVisEnd, true);
        }
        float left = Math.min(startX, endX);
        float right = Math.max(startX, endX);
        float top = getExtendedPaddingTop() + layout.getLineTop(startLine) - getScrollY();
        float spacingBottom = (endLine < lineCount - 1) ? layout.getSpacingAdd() : 0f;
        float bottom = getExtendedPaddingTop() + layout.getLineBottom(endLine) - spacingBottom
                - getScrollY();
        out.set(left, top, Math.max(left + 1f, right), Math.max(top + 1f, bottom));
        return true;
    }

    public void collapseSelectionToEnd() {
        Editable text = getText();
        if (text == null) {
            return;
        }
        int start = getSelectionStart();
        int end = getSelectionEnd();
        if (start != end && end >= 0) {
            Selection.setSelection(text, Math.max(0, Math.min(end, text.length())));
        }
    }

    public void resetCaretBlink() {
        if (!activeField) {
            return;
        }
        mainHandler.removeCallbacks(blinkRunnable);
        caretVisible = true;
        invalidate();
        mainHandler.postDelayed(blinkRunnable, BLINK_INTERVAL_MS);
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
        mainHandler.removeCallbacks(blinkRunnable);
        mainHandler.removeCallbacks(longPressRunnable);
        mainHandler.removeCallbacks(hideInsertionHandleRunnable);
        hideMagnifier();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        if (activeField) {
            // Hide the insertion drag handle the instant the user starts typing or deleting.
            hideInsertionHandle();
            resetCaretBlink();
            notifyCursorChanged();
        }
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (activeField) {
            if (selStart != selEnd) {
                hideInsertionHandle();
            }
            resetCaretBlink();
            notifyCursorChanged();
        }
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = event.getX();
                downY = event.getY();
                lastTouchX = downX;
                movedDuringTouch = false;
                horizontalPanning = false;
                mainHandler.removeCallbacks(longPressRunnable);

                boolean isDoubleTapCandidate = length() > 0
                        && lastTapUpTimeMs > 0L
                        && (event.getEventTime() - lastTapUpTimeMs) <= doubleTapTimeoutMs
                        && Math.hypot(downX - lastTapUpX, downY - lastTapUpY) <= doubleTapSlop;

                int hitHandle = hitTestSelectionHandle(downX, downY);
                if (hitHandle == DRAG_CURSOR_HANDLE && isDoubleTapCandidate) {
                    // Never let the just-shown insertion handle hijack the second tap of a double-tap.
                    hitHandle = DRAG_NONE;
                }
                if (hitHandle != DRAG_NONE) {
                    dragMode = hitHandle;
                    if (hitHandle == DRAG_CURSOR_HANDLE) {
                        mainHandler.removeCallbacks(hideInsertionHandleRunnable);
                        caretVisible = true;
                    } else {
                        int s = Math.max(0, getSelectionStart());
                        int e = Math.max(0, getSelectionEnd());
                        dragAnchorStart = Math.min(s, e);
                        dragAnchorEnd = Math.max(s, e);
                    }
                    disallowParentIntercept(true);
                    if (cursorListener != null) {
                        cursorListener.onFieldTapped(this);
                    }
                    if (hitHandle == DRAG_CURSOR_HANDLE) {
                        int cursorOffset = Math.max(0, getSelectionEnd());
                        captureDragTouchOffset(cursorOffset, false, downX, downY);
                        updateMagnifierForOffset(cursorOffset, false);
                    } else if (hitHandle == DRAG_START_HANDLE) {
                        captureDragTouchOffset(dragAnchorStart, false, downX, downY);
                        updateMagnifierForOffset(dragAnchorStart, false);
                    } else if (hitHandle == DRAG_END_HANDLE) {
                        captureDragTouchOffset(dragAnchorEnd, true, downX, downY);
                        updateMagnifierForOffset(dragAnchorEnd, true);
                    }
                    notifyCursorChanged();
                    return true;
                }

                dragMode = DRAG_NONE;
                if (length() > 0) {
                    mainHandler.postDelayed(longPressRunnable, longPressTimeoutMs);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragMode == DRAG_CURSOR_HANDLE) {
                    updateCursorHandleDrag(event.getX(), event.getY());
                    return true;
                }
                if (dragMode == DRAG_START_HANDLE || dragMode == DRAG_END_HANDLE) {
                    updateHandleDrag(event.getX(), event.getY());
                    return true;
                }
                if (dragMode == DRAG_LONG_PRESS_EXTEND) {
                    updateLongPressExtend(event.getX(), event.getY());
                    return true;
                }
                if (horizontalPanning) {
                    float dx = lastTouchX - event.getX();
                    lastTouchX = event.getX();
                    panSingleLineHorizontally(dx);
                    return true;
                }
                if (Math.hypot(event.getX() - downX, event.getY() - downY) > touchSlop) {
                    movedDuringTouch = true;
                    mainHandler.removeCallbacks(longPressRunnable);
                    if (canPanSingleLineHorizontally()
                            && Math.abs(event.getX() - downX) >= Math.abs(event.getY() - downY)) {
                        horizontalPanning = true;
                        disallowParentIntercept(true);
                        float dx = lastTouchX - event.getX();
                        lastTouchX = event.getX();
                        panSingleLineHorizontally(dx);
                        return true;
                    }
                }
                return !movedDuringTouch;
            }
            case MotionEvent.ACTION_UP: {
                mainHandler.removeCallbacks(longPressRunnable);
                if (horizontalPanning) {
                    horizontalPanning = false;
                    disallowParentIntercept(false);
                    return true;
                }
                if (dragMode != DRAG_NONE) {
                    boolean wasCursorHandle = dragMode == DRAG_CURSOR_HANDLE;
                    dragMode = DRAG_NONE;
                    disallowParentIntercept(false);
                    hideMagnifier();
                    if (wasCursorHandle) {
                        showInsertionHandle();
                    }
                    invalidate();
                    notifyCursorChanged();
                    return true;
                }
                if (!movedDuringTouch) {
                    long now = event.getEventTime();
                    boolean isDoubleTap = length() > 0
                            && lastTapUpTimeMs > 0L
                            && (now - lastTapUpTimeMs) <= doubleTapTimeoutMs
                            && Math.hypot(event.getX() - lastTapUpX, event.getY() - lastTapUpY)
                                    <= doubleTapSlop;
                    int offset = safeOffsetForPosition(event.getX(), event.getY());
                    if (cursorListener != null) {
                        cursorListener.onFieldTapped(this);
                    }
                    if (isDoubleTap && selectWordAtOffset(offset)) {
                        hideInsertionHandle();
                        lastTapUpTimeMs = 0L;
                    } else {
                        Editable text = getText();
                        if (text != null) {
                            Selection.setSelection(text, offset);
                        }
                        if (length() > 0) {
                            showInsertionHandle();
                        } else {
                            hideInsertionHandle();
                        }
                        lastTapUpTimeMs = now;
                        lastTapUpX = event.getX();
                        lastTapUpY = event.getY();
                    }
                    resetCaretBlink();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                mainHandler.removeCallbacks(longPressRunnable);
                if (horizontalPanning) {
                    horizontalPanning = false;
                    disallowParentIntercept(false);
                }
                if (dragMode != DRAG_NONE) {
                    boolean wasCursorHandle = dragMode == DRAG_CURSOR_HANDLE;
                    dragMode = DRAG_NONE;
                    disallowParentIntercept(false);
                    hideMagnifier();
                    if (wasCursorHandle) {
                        showInsertionHandle();
                    }
                    notifyCursorChanged();
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        int len = length();
        int rawStart = getSelectionStart();
        int rawEnd = getSelectionEnd();
        boolean hasSelection = activeField && layout != null && len > 0
                && rawStart >= 0 && rawEnd >= 0 && rawStart != rawEnd;
        int selMin = hasSelection ? Math.max(0, Math.min(Math.min(rawStart, rawEnd), len)) : 0;
        int selMax = hasSelection ? Math.max(selMin, Math.min(Math.max(rawStart, rawEnd), len)) : 0;

        if (hasSelection && selMin < selMax) {
            drawSelectionHighlight(canvas, layout, selMin, selMax);
        }

        super.onDraw(canvas);

        if (!activeField || layout == null) {
            return;
        }
        if (hasSelection && selMin < selMax) {
            drawSelectionHandles(canvas, layout, selMin, selMax);
            return;
        }
        int offset = rawEnd >= 0 ? Math.min(rawEnd, len) : len;
        int line = layout.getLineForOffset(offset);
        float anchorX = computeOffsetX(layout, line, offset, false);
        float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
        float top = getTotalPaddingTop() + layout.getLineTop(line) + 2f - getScrollY();
        float bottom = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom - 2f
                - getScrollY();
        if (bottom <= top) {
            bottom = top + getTextSize();
        }
        boolean showSolidCaret = drawingForMagnifier
                || dragMode == DRAG_CURSOR_HANDLE
                || insertionHandleVisible;
        if (caretVisible || showSolidCaret) {
            float left = Math.max(getTotalPaddingLeft(), anchorX);
            canvas.drawRoundRect(
                    left,
                    top,
                    left + caretWidthPx,
                    bottom,
                    caretWidthPx * 0.5f,
                    caretWidthPx * 0.5f,
                    caretPaint);
        }
        if (!drawingForMagnifier && insertionHandleVisible && len > 0) {
            drawInsertionHandle(canvas, anchorX, bottom + 2f);
        }
    }

    private void performLongPressWordSelection() {
        if (movedDuringTouch || dragMode != DRAG_NONE || !isAttachedToWindow()) {
            return;
        }
        int offset = safeOffsetForPosition(downX, downY);
        if (cursorListener != null) {
            cursorListener.onFieldTapped(this);
        }
        if (selectWordAtOffset(offset)) {
            int s = Math.max(0, getSelectionStart());
            int e = Math.max(0, getSelectionEnd());
            dragAnchorStart = Math.min(s, e);
            dragAnchorEnd = Math.max(s, e);
            dragMode = DRAG_LONG_PRESS_EXTEND;
            disallowParentIntercept(true);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            invalidate();
            notifyCursorChanged();
        }
    }

    boolean selectWordAtOffset(int offset) {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return false;
        }
        int[] bounds = findWordBounds(text, offset);
        if (bounds == null || bounds[0] >= bounds[1]) {
            return false;
        }
        Selection.setSelection(text, bounds[0], bounds[1]);
        return true;
    }

    private void updateCursorHandleDrag(float x, float y) {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return;
        }
        int offset = safeOffsetForPosition(x - dragTouchOffsetX, y - dragTouchOffsetY);
        Selection.setSelection(text, offset);
        bringPointIntoView(offset);
        invalidate();
        updateMagnifierForOffset(offset, false);
    }

    private void updateHandleDrag(float x, float y) {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return;
        }
        int offset = safeOffsetForPosition(x - dragTouchOffsetX, y - dragTouchOffsetY);
        int focusOffset = offset;
        boolean focusIsEnd = (dragMode == DRAG_END_HANDLE);
        if (dragMode == DRAG_START_HANDLE) {
            int fixedEnd = dragAnchorEnd;
            if (offset < fixedEnd) {
                Selection.setSelection(text, offset, fixedEnd);
                focusOffset = offset;
                focusIsEnd = false;
            } else if (offset > fixedEnd) {
                Selection.setSelection(text, fixedEnd, offset);
                focusOffset = offset;
                focusIsEnd = true;
            } else if (fixedEnd > 0) {
                Selection.setSelection(text, fixedEnd - 1, fixedEnd);
                focusOffset = fixedEnd - 1;
                focusIsEnd = false;
            }
        } else if (dragMode == DRAG_END_HANDLE) {
            int fixedStart = dragAnchorStart;
            if (offset > fixedStart) {
                Selection.setSelection(text, fixedStart, offset);
                focusOffset = offset;
                focusIsEnd = true;
            } else if (offset < fixedStart) {
                Selection.setSelection(text, offset, fixedStart);
                focusOffset = offset;
                focusIsEnd = false;
            } else if (fixedStart < text.length()) {
                Selection.setSelection(text, fixedStart, fixedStart + 1);
                focusOffset = fixedStart + 1;
                focusIsEnd = true;
            }
        }
        bringPointIntoView(focusOffset);
        invalidate();
        updateMagnifierForOffset(focusOffset, focusIsEnd);
    }

    private void updateLongPressExtend(float x, float y) {
        Editable text = getText();
        if (text == null || text.length() == 0) {
            return;
        }
        int offset = safeOffsetForPosition(x, y);
        int[] hovered = findWordBounds(text, offset);
        int newStart = dragAnchorStart;
        int newEnd = dragAnchorEnd;
        int focusOffset = offset;
        boolean focusIsEnd = true;
        if (offset < dragAnchorStart) {
            newStart = hovered != null ? Math.min(hovered[0], dragAnchorStart) : offset;
            focusOffset = newStart;
            focusIsEnd = false;
        } else if (offset > dragAnchorEnd) {
            newEnd = hovered != null ? Math.max(hovered[1], dragAnchorEnd) : offset;
            focusOffset = newEnd;
            focusIsEnd = true;
        }
        if (newStart < newEnd) {
            Selection.setSelection(text, newStart, newEnd);
            bringPointIntoView(focusOffset);
            invalidate();
            updateMagnifierForOffset(focusOffset, focusIsEnd);
        }
    }

    private boolean canPanSingleLineHorizontally() {
        Layout layout = getLayout();
        if (layout == null || layout.getLineCount() != 1) {
            return false;
        }
        int available = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
        return available > 0 && layout.getLineWidth(0) > available + 2f;
    }

    private void panSingleLineHorizontally(float deltaX) {
        Layout layout = getLayout();
        if (layout == null || layout.getLineCount() != 1) {
            return;
        }
        int available = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
        int maxScroll = Math.max(0, Math.round(layout.getLineWidth(0)) - available + Math.round(caretWidthPx * 2f));
        if (maxScroll <= 0) {
            return;
        }
        int target = Math.max(0, Math.min(maxScroll, getScrollX() + Math.round(deltaX)));
        if (target != getScrollX()) {
            scrollTo(target, getScrollY());
            invalidate();
            notifyCursorChanged();
        }
    }

    private int hitTestSelectionHandle(float touchX, float touchY) {
        if (!activeField) {
            return DRAG_NONE;
        }
        Layout layout = getLayout();
        int len = length();
        if (layout == null || len == 0) {
            return DRAG_NONE;
        }
        if (hasTextSelection()) {
            int selMin = Math.max(0, Math.min(Math.min(getSelectionStart(), getSelectionEnd()), len));
            int selMax = Math.max(selMin, Math.min(Math.max(getSelectionStart(), getSelectionEnd()), len));
            if (selMin >= selMax) {
                return DRAG_NONE;
            }
            float[] startPos = computeHandleCenter(layout, selMin, true);
            float[] endPos = computeHandleCenter(layout, selMax, false);
            double distStart = Math.hypot(
                    touchX - startPos[0], touchY - (startPos[1] + handleHitBiasYPx));
            double distEnd = Math.hypot(
                    touchX - endPos[0], touchY - (endPos[1] + handleHitBiasYPx));
            if (distStart <= handleHitRadiusPx && distStart <= distEnd) {
                return DRAG_START_HANDLE;
            }
            if (distEnd <= handleHitRadiusPx) {
                return DRAG_END_HANDLE;
            }
            return DRAG_NONE;
        }
        if (insertionHandleVisible) {
            int offset = Math.max(0, Math.min(getSelectionEnd(), len));
            int line = layout.getLineForOffset(offset);
            float anchorX = computeOffsetX(layout, line, offset, false);
            float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
            float lineBottom = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom
                    - getScrollY();
            // Only grab the insertion handle when touching on/below the teardrop itself,
            // leaving taps directly on the text line free for caret placement & double-tap select.
            if (touchY >= lineBottom - caretWidthPx) {
                float cy = lineBottom + handleRadiusPx * 1.35f + handleHitBiasYPx;
                if (Math.hypot(touchX - anchorX, touchY - cy) <= handleHitRadiusPx) {
                    return DRAG_CURSOR_HANDLE;
                }
            }
        }
        return DRAG_NONE;
    }

    /**
     * Records the exact touch delta relative to the handle's text-line anchor so grabbing the
     * lower tail of any teardrop handle never jumps lines and tracks 1:1 with the thumb.
     */
    private void captureDragTouchOffset(int rawOffset, boolean isEndEdge,
            float touchX, float touchY) {
        Layout layout = getLayout();
        int len = length();
        if (layout == null || len == 0) {
            dragTouchOffsetX = 0f;
            dragTouchOffsetY = 0f;
            return;
        }
        int clamped = Math.max(0, Math.min(rawOffset, len));
        int line = (isEndEdge && clamped > 0)
                ? layout.getLineForOffset(clamped - 1)
                : layout.getLineForOffset(clamped);
        float anchorX = computeOffsetX(layout, line, clamped, isEndEdge);
        float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
        float lineTop = getTotalPaddingTop() + layout.getLineTop(line) - getScrollY();
        float lineBottom = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom
                - getScrollY();
        float anchorCenterY = (lineTop + lineBottom) * 0.5f;
        dragTouchOffsetX = touchX - anchorX;
        dragTouchOffsetY = touchY - anchorCenterY;
    }

    private float[] computeHandleCenter(Layout layout, int offset, boolean isStart) {
        int line = isStart
                ? layout.getLineForOffset(offset)
                : layout.getLineForOffset(Math.max(0, offset - 1));
        float anchorX = computeOffsetX(layout, line, offset, !isStart);
        float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
        float anchorY = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom
                - getScrollY();
        float cx = anchorX + (isStart ? -handleRadiusPx * 0.55f : handleRadiusPx * 0.55f);
        float cy = anchorY + handleRadiusPx;
        return new float[]{cx, cy};
    }

    private void drawSelectionHighlight(Canvas canvas, Layout layout, int selMin, int selMax) {
        int startLine = layout.getLineForOffset(selMin);
        int endLine = layout.getLineForOffset(Math.max(selMin, selMax - 1));
        int lineCount = layout.getLineCount();
        canvas.save();
        canvas.translate(
                getCompoundPaddingLeft() - getScrollX(),
                getExtendedPaddingTop() - getScrollY());
        for (int line = startLine; line <= endLine && line < lineCount; line++) {
            int lineStart = layout.getLineStart(line);
            int lineVisibleEnd = layout.getLineVisibleEnd(line);
            int segStart = (line == startLine) ? selMin : lineStart;
            int segEnd = (line == endLine) ? Math.min(selMax, lineVisibleEnd) : lineVisibleEnd;
            if (segStart >= segEnd) {
                continue;
            }
            float x1 = layout.getPrimaryHorizontal(segStart);
            float x2;
            if (line < lineCount - 1 && segEnd >= layout.getLineEnd(line)) {
                x2 = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                        ? layout.getLineLeft(line)
                        : layout.getLineRight(line);
            } else {
                x2 = layout.getPrimaryHorizontal(segEnd);
            }
            float left = Math.min(x1, x2);
            float right = Math.max(x1, x2);
            float spacingBottom = (line < lineCount - 1) ? layout.getSpacingAdd() : 0f;
            float top = layout.getLineTop(line);
            float bottom = layout.getLineBottom(line) - spacingBottom;
            if (right > left && bottom > top) {
                highlightRect.set(left, top, right, bottom);
                canvas.drawRoundRect(
                        highlightRect, selectionCornerPx, selectionCornerPx, selectionPaint);
            }
        }
        canvas.restore();
    }

    private void drawSelectionHandles(Canvas canvas, Layout layout, int selMin, int selMax) {
        drawSingleHandle(canvas, layout, selMin, true);
        drawSingleHandle(canvas, layout, selMax, false);
    }

    /** Draws a centered Material 3 teardrop insertion handle directly below the blinking caret. */
    private void drawInsertionHandle(Canvas canvas, float anchorX, float lineBottom) {
        float r = handleRadiusPx;
        float cx = anchorX + caretWidthPx * 0.5f;
        float cy = lineBottom + r * 1.35f;
        canvas.drawCircle(cx, cy, r, handlePaint);
        handlePath.reset();
        handlePath.moveTo(cx, lineBottom);
        handlePath.lineTo(cx - r * 0.72f, cy - r * 0.68f);
        handlePath.lineTo(cx + r * 0.72f, cy - r * 0.68f);
        handlePath.close();
        canvas.drawPath(handlePath, handlePaint);
    }

    private void drawSingleHandle(Canvas canvas, Layout layout, int offset, boolean isStart) {
        int line = isStart
                ? layout.getLineForOffset(offset)
                : layout.getLineForOffset(Math.max(0, offset - 1));
        float anchorX = computeOffsetX(layout, line, offset, !isStart);
        float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
        float lineTop = getTotalPaddingTop() + layout.getLineTop(line) - getScrollY();
        float lineBottom = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom
                - getScrollY();

        // Crisp vertical stem at the selection edge.
        float stemHalf = caretWidthPx * 0.5f;
        canvas.drawRect(anchorX - stemHalf, lineTop, anchorX + stemHalf, lineBottom + 1f,
                handlePaint);
        if (drawingForMagnifier) {
            return;
        }

        // Material 3 teardrop bulb anchored right at (anchorX, lineBottom).
        float r = handleRadiusPx;
        float cx = anchorX + (isStart ? -r * 0.55f : r * 0.55f);
        float cy = lineBottom + r;
        canvas.drawCircle(cx, cy, r, handlePaint);
        handlePath.reset();
        handlePath.moveTo(anchorX, lineBottom);
        if (isStart) {
            handlePath.lineTo(cx, cy - r);
            handlePath.lineTo(cx + r, cy);
        } else {
            handlePath.lineTo(cx, cy - r);
            handlePath.lineTo(cx - r, cy);
        }
        handlePath.close();
        canvas.drawPath(handlePath, handlePaint);
    }

    private float computeOffsetX(Layout layout, int line, int offset, boolean isEndEdge) {
        float localX;
        if (isEndEdge && line < layout.getLineCount() - 1 && offset >= layout.getLineEnd(line)) {
            localX = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                    ? layout.getLineLeft(line)
                    : layout.getLineRight(line);
        } else {
            localX = layout.getPrimaryHorizontal(offset);
        }
        return getCompoundPaddingLeft() + localX - getScrollX();
    }

    private int safeOffsetForPosition(float x, float y) {
        int len = length();
        Layout layout = getLayout();
        if (layout == null || len == 0) {
            return 0;
        }
        try {
            int offset = getOffsetForPosition(x, y);
            return Math.max(0, Math.min(offset, len));
        } catch (RuntimeException ignored) {
            try {
                float localY = Math.max(0f, y - getTotalPaddingTop() + getScrollY());
                int line = Math.max(0, Math.min(
                        layout.getLineForVertical((int) localY), layout.getLineCount() - 1));
                float localX = Math.max(0f, x - getTotalPaddingLeft() + getScrollX());
                int start = layout.getLineStart(line);
                int end = Math.min(len, layout.getLineEnd(line));
                int best = start;
                float bestDist = Float.MAX_VALUE;
                for (int i = start; i <= end; i++) {
                    float dist = Math.abs(layout.getPrimaryHorizontal(i) - localX);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = i;
                    }
                }
                return Math.max(0, Math.min(best, len));
            } catch (RuntimeException fallbackIgnored) {
                return 0;
            }
        }
    }

    private void disallowParentIntercept(boolean disallow) {
        ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow);
        }
    }

    private void notifyCursorChanged() {
        if (cursorListener != null) {
            cursorListener.onCursorOrTextChanged(this, getSelectionStart(), getSelectionEnd());
        }
    }

    private void updateMagnifierForOffset(int rawOffset, boolean isEndEdge) {
        if (magnifierListener == null) {
            return;
        }
        Layout layout = getLayout();
        int len = length();
        if (layout == null || len == 0) {
            return;
        }
        int clamped = Math.max(0, Math.min(rawOffset, len));
        int line = (isEndEdge && clamped > 0)
                ? layout.getLineForOffset(clamped - 1)
                : layout.getLineForOffset(clamped);
        float srcX = computeOffsetX(layout, line, clamped, isEndEdge);
        float spacingBottom = (line < layout.getLineCount() - 1) ? layout.getSpacingAdd() : 0f;
        float lineTop = getTotalPaddingTop() + layout.getLineTop(line) - getScrollY();
        float lineBottom = getTotalPaddingTop() + layout.getLineBottom(line) - spacingBottom
                - getScrollY();
        float srcY = (lineTop + lineBottom) * 0.5f;
        magnifierListener.onMagnifierMove(this, srcX, srcY);
    }

    private void hideMagnifier() {
        if (magnifierListener != null) {
            magnifierListener.onMagnifierHide();
        }
    }

    /**
     * Finds Unicode-aware word boundaries {@code [start, end)} around {@code offset}, keeping
     * combining marks (e.g. Devanagari matras) and internal contractions ({@code don't}) intact.
     */
    public static int[] findWordBounds(CharSequence text, int offset) {
        if (text == null || text.length() == 0) {
            return null;
        }
        int len = text.length();
        int pos = Math.max(0, Math.min(offset, len - 1));
        if (offset >= len && len > 0) {
            pos = len - 1;
        }

        // Align surrogate pair to high surrogate.
        if (pos > 0 && Character.isLowSurrogate(text.charAt(pos))
                && Character.isHighSurrogate(text.charAt(pos - 1))) {
            pos--;
        }

        // If user long-pressed right after a word (on trailing space/punctuation), prefer the word.
        if (!isWordCodePoint(Character.codePointAt(text, pos)) && pos > 0) {
            int prevIdx = prevCodePointStart(text, pos);
            if (isWordCodePoint(Character.codePointAt(text, prevIdx))) {
                pos = prevIdx;
            }
        }

        int cp = Character.codePointAt(text, pos);
        if (isWordCodePoint(cp)) {
            int start = pos;
            while (start > 0) {
                int prevIdx = prevCodePointStart(text, start);
                int prevCp = Character.codePointAt(text, prevIdx);
                if (isWordCodePoint(prevCp)) {
                    start = prevIdx;
                } else if (isApostrophe(prevCp) && prevIdx > 0) {
                    int beforeApos = prevCodePointStart(text, prevIdx);
                    if (isWordCodePoint(Character.codePointAt(text, beforeApos))) {
                        start = beforeApos;
                    } else {
                        break;
                    }
                } else {
                    break;
                }
            }
            int end = pos + Character.charCount(cp);
            while (end < len) {
                int nextCp = Character.codePointAt(text, end);
                int nextLen = Character.charCount(nextCp);
                if (isWordCodePoint(nextCp)) {
                    end += nextLen;
                } else if (isApostrophe(nextCp) && end + nextLen < len
                        && isWordCodePoint(Character.codePointAt(text, end + nextLen))) {
                    end += nextLen;
                } else {
                    break;
                }
            }
            return new int[]{start, end};
        }

        // Non-word character: select the single code point (or nearby word if whitespace).
        if (!Character.isWhitespace(cp)) {
            return new int[]{pos, pos + Character.charCount(cp)};
        }
        // Look right on same line for a word if tapped on leading whitespace.
        int scan = pos;
        while (scan < len) {
            int scanCp = Character.codePointAt(text, scan);
            if (scanCp == '\n' || scanCp == '\r') {
                break;
            }
            if (!Character.isWhitespace(scanCp)) {
                return findWordBounds(text, scan);
            }
            scan += Character.charCount(scanCp);
        }
        return new int[]{pos, Math.min(len, pos + Character.charCount(cp))};
    }

    private static int prevCodePointStart(CharSequence text, int index) {
        int prev = index - 1;
        if (prev > 0 && Character.isLowSurrogate(text.charAt(prev))
                && Character.isHighSurrogate(text.charAt(prev - 1))) {
            return prev - 1;
        }
        return Math.max(0, prev);
    }

    private static boolean isWordCodePoint(int cp) {
        if (Character.isLetterOrDigit(cp) || cp == '_') {
            return true;
        }
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    private static boolean isApostrophe(int cp) {
        return cp == '\'' || cp == '\u2019';
    }
}
