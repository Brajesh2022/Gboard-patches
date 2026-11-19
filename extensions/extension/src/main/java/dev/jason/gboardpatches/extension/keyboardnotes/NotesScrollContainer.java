package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/**
 * ScrollView wrapper with a deterministic, theme-independent Google Material 3 pill scrollbar.
 * Always visible (subtle resting alpha) whenever content overflows, brightening smoothly while
 * actively scrolling, and hidden automatically when all content fits without scrolling.
 */
final class NotesScrollContainer extends FrameLayout {
    private static final float RESTING_ALPHA = 0.48f;
    private static final float ACTIVE_ALPHA = 0.84f;
    private static final long IDLE_FADE_DELAY_MS = 650L;

    private final ScrollView scrollView;
    private final View thumbView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable fadeToResting;
    private final int trackInsetPx;
    private final int minThumbHeightPx;

    private View contentView;

    NotesScrollContainer(Context context, NotesPalette palette) {
        super(context);
        this.trackInsetPx = dp(context, 6);
        this.minThumbHeightPx = dp(context, 28);

        this.scrollView = new ScrollView(context);
        this.scrollView.setVerticalScrollBarEnabled(false);
        this.scrollView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.scrollView.setVerticalFadingEdgeEnabled(true);
        this.scrollView.setFadingEdgeLength(dp(context, 12));
        this.scrollView.setClipToPadding(false);
        addView(scrollView, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int thumbWidth = Math.max(dp(context, 3), Math.round(3.5f * density(context)));
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setColor(palette.secondaryText);
        thumbBg.setCornerRadius(thumbWidth * 0.5f);

        this.thumbView = new View(context);
        this.thumbView.setBackground(thumbBg);
        this.thumbView.setAlpha(RESTING_ALPHA);
        this.thumbView.setVisibility(GONE);
        this.thumbView.setClickable(false);
        this.thumbView.setFocusable(false);

        LayoutParams thumbLp = new LayoutParams(thumbWidth, minThumbHeightPx);
        thumbLp.gravity = Gravity.TOP | Gravity.END;
        thumbLp.setMarginEnd(dp(context, 3));
        addView(thumbView, thumbLp);

        this.fadeToResting = () -> thumbView.animate()
                .alpha(RESTING_ALPHA)
                .setDuration(220L)
                .start();

        this.scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            updateThumbPosition();
            if (thumbView.getVisibility() == VISIBLE) {
                thumbView.animate().cancel();
                thumbView.setAlpha(ACTIVE_ALPHA);
                handler.removeCallbacks(fadeToResting);
                handler.postDelayed(fadeToResting, IDLE_FADE_DELAY_MS);
            }
        });
        this.scrollView.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> updateThumbPosition());
    }

    ScrollView scrollView() {
        return scrollView;
    }

    void setContentView(View content) {
        this.contentView = content;
        scrollView.removeAllViews();
        scrollView.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateThumbPosition());
        post(this::updateThumbPosition);
    }

    void syncScrollbar() {
        post(this::updateThumbPosition);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(fadeToResting);
        super.onDetachedFromWindow();
    }

    private void updateThumbPosition() {
        if (contentView == null) {
            thumbView.setVisibility(GONE);
            return;
        }
        int viewportHeight = scrollView.getHeight();
        int contentHeight = contentView.getHeight();
        if (viewportHeight <= 0 || contentHeight <= viewportHeight + dp(getContext(), 2)) {
            thumbView.setVisibility(GONE);
            return;
        }

        int trackHeight = Math.max(minThumbHeightPx, viewportHeight - (trackInsetPx * 2));
        int thumbHeight = Math.max(
                minThumbHeightPx,
                Math.min(trackHeight, Math.round(trackHeight * ((float) viewportHeight / contentHeight))));

        ViewGroup.LayoutParams lp = thumbView.getLayoutParams();
        if (lp != null && lp.height != thumbHeight) {
            lp.height = thumbHeight;
            thumbView.setLayoutParams(lp);
        }

        int maxScroll = Math.max(1, contentHeight - viewportHeight);
        float fraction = Math.max(0f, Math.min(1f, (float) scrollView.getScrollY() / maxScroll));
        float thumbTop = trackInsetPx + ((trackHeight - thumbHeight) * fraction);
        thumbView.setTranslationY(thumbTop);

        if (thumbView.getVisibility() != VISIBLE) {
            thumbView.setVisibility(VISIBLE);
        }
        thumbView.bringToFront();
    }

    private static float density(Context context) {
        return context != null ? context.getResources().getDisplayMetrics().density : 1f;
    }

    private static int dp(Context context, int value) {
        return Math.max(1, Math.round(value * density(context)));
    }
}
