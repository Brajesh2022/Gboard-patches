package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Native Material 3 Expressive inline drag-and-drop list for Custom AI Writing Tools.
 * Tap any row to edit; touch and drag the right-side 6-dot handle to reorder with haptic
 * feedback, a floating lift snapshot, and smooth sibling spring animations.
 */
final class CustomAiDraggableToolsView extends LinearLayout {
    interface Listener {
        void onToolClicked(int index);

        void onToolsReordered(List<CustomAiPrompt> reordered);
    }

    private static final int SEGMENT_OUTER_RADIUS_DP = 24;
    private static final int SEGMENT_INNER_RADIUS_DP = 6;
    private static final int SEGMENT_GAP_DP = 2;
    private static final long SIBLING_ANIM_MS = 260L;
    private static final float SIBLING_OVERSHOOT = 0.65f;
    private static final PathInterpolator SNAP_EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final List<CustomAiPrompt> items;
    private final List<RowHolder> holders = new ArrayList<RowHolder>();
    private final boolean enabledState;
    private final Listener listener;
    private final String toolbarMenuText;
    private final String collectiveOnlyText;
    private final String hideUnchangedText;
    private final int touchSlop;
    private final CardColors colors;

    private RowHolder dragging;
    private DragOverlay overlay;
    private boolean orderChangedDuringDrag;

    CustomAiDraggableToolsView(
            Context context,
            List<CustomAiPrompt> prompts,
            boolean enabled,
            String toolbarMenuText,
            String collectiveOnlyText,
            String hideUnchangedText,
            Listener listener) {
        super(context);
        this.items = new ArrayList<CustomAiPrompt>(prompts);
        this.enabledState = enabled;
        this.toolbarMenuText = toolbarMenuText;
        this.collectiveOnlyText = collectiveOnlyText;
        this.hideUnchangedText = hideUnchangedText;
        this.listener = listener;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.colors = CardColors.from(context);

        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setAlpha(enabled ? 1f : 0.45f);
        rebuildRows();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cleanupOverlay();
    }

    private void rebuildRows() {
        removeAllViews();
        holders.clear();
        int count = items.size();
        for (int index = 0; index < count; index++) {
            RowHolder holder = buildRow(items.get(index), index, count);
            holders.add(holder);
            LayoutParams params = new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (index > 0) {
                params.topMargin = dp(SEGMENT_GAP_DP);
            }
            addView(holder.root, params);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private RowHolder buildRow(CustomAiPrompt prompt, int index, int totalCount) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(8), dp(14));
        row.setClickable(enabledState);
        row.setFocusable(enabledState);

        // Leading icon badge (clean Google tonal circle)
        CustomAiIconCatalog.Entry iconEntry = CustomAiIconCatalog.resolve(prompt.iconKey);
        TextView badge = new TextView(context);
        badge.setText(iconEntry.shortLabel);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, iconEntry.letter ? 14f : 13f);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setTextColor(colors.badgeText);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(colors.badgeBg);
        badge.setBackground(badgeBg);
        LayoutParams badgeParams = new LayoutParams(dp(38), dp(38));
        badgeParams.setMarginEnd(dp(14));
        row.addView(badge, badgeParams);

        // Title + concise summary
        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(prompt.name);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setTextColor(colors.textPrimary);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(titleView);

        TextView summaryView = new TextView(context);
        summaryView.setText(describe(prompt));
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        summaryView.setTextColor(colors.textSecondary);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        summaryView.setPadding(0, dp(2), 0, 0);
        textCol.addView(summaryView);

        LayoutParams textParams = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.setMarginEnd(dp(8));
        row.addView(textCol, textParams);

        // 6-dot Material drag handle on the right
        DragHandleView handle = new DragHandleView(context, colors.handleTint);
        handle.setContentDescription("Drag to reorder " + prompt.name);
        LayoutParams handleParams = new LayoutParams(dp(44), dp(44));
        row.addView(handle, handleParams);

        RowHolder holder = new RowHolder(row, prompt);
        applySegmentStyle(row, index, totalCount);

        if (enabledState) {
            row.setOnClickListener(v -> {
                if (dragging != null || listener == null) {
                    return;
                }
                int currentIdx = holders.indexOf(holder);
                if (currentIdx >= 0) {
                    listener.onToolClicked(currentIdx);
                }
            });
            if (totalCount > 1) {
                handle.setOnTouchListener(new HandleTouchListener(holder));
            } else {
                handle.setAlpha(0.3f);
            }
        }
        return holder;
    }

    private String describe(CustomAiPrompt prompt) {
        StringBuilder sb = new StringBuilder();
        sb.append(prompt.availableInToolbarMenu ? toolbarMenuText : collectiveOnlyText);
        if (prompt.hideIfUnchanged) {
            sb.append(" · ").append(hideUnchangedText);
        }
        return sb.toString();
    }

    private void applySegmentStyle(View row, int index, int count) {
        float outer = dp(SEGMENT_OUTER_RADIUS_DP);
        float inner = dp(SEGMENT_INNER_RADIUS_DP);
        float top = index == 0 ? outer : inner;
        float bottom = index == count - 1 ? outer : inner;
        float[] radii = new float[]{top, top, top, top, bottom, bottom, bottom, bottom};

        GradientDrawable surface = new GradientDrawable();
        surface.setColor(colors.surface);
        surface.setCornerRadii(radii);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadii(radii);

        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(colors.ripple), surface, mask));
    }

    private void refreshAllSegmentStyles() {
        int count = holders.size();
        for (int i = 0; i < count; i++) {
            RowHolder holder = holders.get(i);
            applySegmentStyle(holder.root, i, count);
            LayoutParams lp = (LayoutParams) holder.root.getLayoutParams();
            if (lp != null) {
                lp.topMargin = i == 0 ? 0 : dp(SEGMENT_GAP_DP);
                holder.root.setLayoutParams(lp);
            }
        }
    }

    private void startDrag(RowHolder holder, float rawY) {
        if (dragging != null || holders.size() < 2) {
            return;
        }
        dragging = holder;
        orderChangedDuringDrag = false;
        disallowParentIntercept(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        overlay = DragOverlay.attach(this, holder.root, rawY);
        holder.root.setVisibility(INVISIBLE);
    }

    private void updateDrag(float rawY) {
        if (dragging == null || overlay == null) {
            return;
        }
        overlay.updateRawY(rawY);
        maybeAutoScrollParent(rawY);

        float centerY = overlay.centerYInHost();
        int currentIndex = holders.indexOf(dragging);
        if (currentIndex < 0) {
            return;
        }
        int targetIndex = currentIndex;
        if (currentIndex > 0) {
            View prev = holders.get(currentIndex - 1).root;
            float prevMid = prev.getTop() + prev.getHeight() * 0.5f;
            if (centerY < prevMid) {
                targetIndex = currentIndex - 1;
            }
        }
        if (targetIndex == currentIndex && currentIndex + 1 < holders.size()) {
            View next = holders.get(currentIndex + 1).root;
            float nextMid = next.getTop() + next.getHeight() * 0.5f;
            if (centerY > nextMid) {
                targetIndex = currentIndex + 1;
            }
        }
        if (targetIndex != currentIndex) {
            swapPositions(currentIndex, targetIndex);
        }
    }

    private void swapPositions(int fromIndex, int toIndex) {
        List<RowTop> beforeTops = captureSiblingTops(dragging.root);
        Collections.swap(items, fromIndex, toIndex);
        Collections.swap(holders, fromIndex, toIndex);

        View moved = dragging.root;
        removeView(moved);
        addView(moved, toIndex);
        refreshAllSegmentStyles();
        animateSiblings(beforeTops, moved);

        orderChangedDuringDrag = true;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void finishDrag(boolean commit) {
        disallowParentIntercept(false);
        final RowHolder released = dragging;
        final DragOverlay activeOverlay = overlay;
        final boolean changed = commit && orderChangedDuringDrag;
        dragging = null;
        overlay = null;
        orderChangedDuringDrag = false;

        if (released == null) {
            if (activeOverlay != null) {
                activeOverlay.remove();
            }
            return;
        }
        Runnable reveal = () -> {
            released.root.setVisibility(VISIBLE);
            if (changed && listener != null) {
                listener.onToolsReordered(new ArrayList<CustomAiPrompt>(items));
            }
        };
        if (activeOverlay != null) {
            activeOverlay.animateTo(released.root, reveal);
        } else {
            reveal.run();
        }
    }

    private void cleanupOverlay() {
        if (overlay != null) {
            overlay.remove();
            overlay = null;
        }
        if (dragging != null) {
            dragging.root.setVisibility(VISIBLE);
            dragging = null;
        }
    }

    private void disallowParentIntercept(boolean disallow) {
        ViewParent parent = getParent();
        while (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow);
            parent = parent.getParent();
        }
    }

    private void maybeAutoScrollParent(float rawY) {
        ScrollView scroller = findAncestorScrollView();
        if (scroller == null) {
            return;
        }
        int[] loc = new int[2];
        scroller.getLocationOnScreen(loc);
        int topEdge = loc[1] + dp(56);
        int bottomEdge = loc[1] + scroller.getHeight() - dp(56);
        if (rawY < topEdge) {
            scroller.scrollBy(0, -dp(8));
        } else if (rawY > bottomEdge) {
            scroller.scrollBy(0, dp(8));
        }
    }

    private ScrollView findAncestorScrollView() {
        ViewParent parent = getParent();
        while (parent != null) {
            if (parent instanceof ScrollView sv) {
                return sv;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private List<RowTop> captureSiblingTops(View excluded) {
        List<RowTop> list = new ArrayList<RowTop>();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child != null && child != excluded) {
                list.add(new RowTop(child, child.getTop() + child.getTranslationY()));
            }
        }
        return list;
    }

    private void animateSiblings(final List<RowTop> beforeTops, final View excluded) {
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (getViewTreeObserver().isAlive()) {
                    getViewTreeObserver().removeOnPreDrawListener(this);
                }
                for (RowTop item : beforeTops) {
                    View view = item.view;
                    if (view == null || view == excluded || view.getParent() != CustomAiDraggableToolsView.this) {
                        continue;
                    }
                    float delta = item.visualTop - view.getTop();
                    view.animate().cancel();
                    if (Math.abs(delta) < 0.5f) {
                        view.setTranslationY(0f);
                        continue;
                    }
                    view.setTranslationY(delta);
                    view.animate()
                            .translationY(0f)
                            .setDuration(SIBLING_ANIM_MS)
                            .setInterpolator(new OvershootInterpolator(SIBLING_OVERSHOOT))
                            .start();
                }
                return true;
            }
        });
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.max(1, Math.round(value * density));
    }

    private final class HandleTouchListener implements OnTouchListener {
        private final RowHolder holder;
        private float downRawY;
        private boolean started;

        HandleTouchListener(RowHolder holder) {
            this.holder = holder;
        }

        @Override
        @SuppressLint("ClickableViewAccessibility")
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawY = event.getRawY();
                    started = false;
                    disallowParentIntercept(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float rawY = event.getRawY();
                    if (!started && Math.abs(rawY - downRawY) >= touchSlop * 0.5f) {
                        started = true;
                        startDrag(holder, rawY);
                    }
                    if (started) {
                        updateDrag(rawY);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (started) {
                        finishDrag(true);
                    } else {
                        disallowParentIntercept(false);
                    }
                    started = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (started) {
                        finishDrag(false);
                    } else {
                        disallowParentIntercept(false);
                    }
                    started = false;
                    return true;
                default:
                    return false;
            }
        }
    }

    private static final class RowHolder {
        final LinearLayout root;
        final CustomAiPrompt prompt;

        RowHolder(LinearLayout root, CustomAiPrompt prompt) {
            this.root = root;
            this.prompt = prompt;
        }
    }

    private static final class RowTop {
        final View view;
        final float visualTop;

        RowTop(View view, float visualTop) {
            this.view = view;
            this.visualTop = visualTop;
        }
    }

    /** Custom 6-dot Material drag handle (2 columns x 3 rows). */
    private static final class DragHandleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        DragHandleView(Context context, int tintColor) {
            super(context);
            paint.setColor(tintColor);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float density = getResources().getDisplayMetrics().density;
            float r = 1.8f * density;
            float colSpacing = 5.5f * density;
            float rowSpacing = 5.5f * density;
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            for (int row = -1; row <= 1; row++) {
                float y = cy + (row * rowSpacing);
                canvas.drawCircle(cx - (colSpacing * 0.5f), y, r, paint);
                canvas.drawCircle(cx + (colSpacing * 0.5f), y, r, paint);
            }
        }
    }

    private static final class DragOverlay {
        private final ViewGroup host;
        private final ImageView overlayView;
        private final Bitmap bitmap;
        private final float touchOffsetY;
        private final int height;

        private DragOverlay(ViewGroup host, ImageView overlayView, Bitmap bitmap,
                float touchOffsetY, int height) {
            this.host = host;
            this.overlayView = overlayView;
            this.bitmap = bitmap;
            this.touchOffsetY = touchOffsetY;
            this.height = height;
        }

        static DragOverlay attach(ViewGroup host, View source, float rawY) {
            if (host == null || source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                return null;
            }
            Bitmap bitmap = Bitmap.createBitmap(
                    source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            source.draw(canvas);

            ImageView view = new ImageView(source.getContext());
            view.setImageBitmap(bitmap);
            view.setScaleType(ImageView.ScaleType.FIT_XY);
            view.measure(
                    MeasureSpec.makeMeasureSpec(source.getWidth(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(source.getHeight(), MeasureSpec.EXACTLY));
            view.layout(0, 0, source.getWidth(), source.getHeight());
            int[] hostLoc = new int[2];
            int[] srcLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            source.getLocationOnScreen(srcLoc);
            view.setX(srcLoc[0] - hostLoc[0]);
            view.setY(srcLoc[1] - hostLoc[1]);
            view.setScaleX(1.02f);
            view.setScaleY(1.02f);
            view.setAlpha(0.96f);
            host.getOverlay().add(view);
            return new DragOverlay(host, view, bitmap, rawY - srcLoc[1], source.getHeight());
        }

        void updateRawY(float rawY) {
            int[] hostLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            float minY = -height * 0.25f;
            float maxY = Math.max(minY, host.getHeight() - height * 0.75f);
            float y = rawY - hostLoc[1] - touchOffsetY;
            overlayView.setY(Math.max(minY, Math.min(maxY, y)));
        }

        float centerYInHost() {
            return overlayView.getY() + (height * 0.5f);
        }

        void animateTo(View target, Runnable onEnd) {
            int[] hostLoc = new int[2];
            int[] targetLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            target.getLocationOnScreen(targetLoc);
            float targetY = (targetLoc[1] - hostLoc[1]) + target.getTranslationY();
            overlayView.animate()
                    .y(targetY)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(190L)
                    .setInterpolator(SNAP_EASE)
                    .withEndAction(() -> {
                        remove();
                        if (onEnd != null) {
                            onEnd.run();
                        }
                    })
                    .start();
        }

        void remove() {
            try {
                host.getOverlay().remove(overlayView);
                overlayView.setImageBitmap(null);
                if (bitmap != null && !bitmap.isRecycled()) {
                    bitmap.recycle();
                }
            } catch (Throwable ignored) {
                // Safe cleanup.
            }
        }
    }

    private static final class CardColors {
        final int surface;
        final int textPrimary;
        final int textSecondary;
        final int badgeBg;
        final int badgeText;
        final int handleTint;
        final int ripple;

        private CardColors(int surface, int textPrimary, int textSecondary,
                int badgeBg, int badgeText, int handleTint, int ripple) {
            this.surface = surface;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.badgeBg = badgeBg;
            this.badgeText = badgeText;
            this.handleTint = handleTint;
            this.ripple = ripple;
        }

        static CardColors from(Context context) {
            boolean night = (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (night) {
                return new CardColors(
                        0xFF1D2126, 0xFFE2E2E6, 0xFFC4C6D0,
                        0xFF435174, 0xFFD6E2FF, 0xFF8E9099, 0x24A8C7FA);
            }
            return new CardColors(
                    0xFFFFFFFF, 0xFF191C20, 0xFF44474E,
                    0xFFD3E3FD, 0xFF132A56, 0xFF74777F, 0x1F0B57D0);
        }
    }
}
