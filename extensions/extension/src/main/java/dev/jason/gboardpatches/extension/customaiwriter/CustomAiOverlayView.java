package dev.jason.gboardpatches.extension.customaiwriter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Minimalist Google Material 3 inline strip & suggestion card mounted cleanly onto Gboard's
 * input area right below the top toolbar.
 */
final class CustomAiOverlayView {
    static final String OVERLAY_TAG = "gboard-patches-custom-ai-overlay";
    private static final String PROMPT_PICKER_TAG = "gboard-patches-custom-ai-prompt-picker";
    private static final int STRIP_HEIGHT_DP = 44;
    private static final int MAX_CARD_HEIGHT_DP = 152;
    private static final long ANIMATION_MS = 150L;

    interface PromptPickerListener {
        void onPromptSelected(CustomAiPrompt prompt);

        void onDismiss();
    }

    interface SuggestionListener {
        void onAccept(String suggestion);

        void onCopy(String suggestion);

        void onDismiss();
    }

    private CustomAiOverlayView() {
    }

    static boolean isShowingPromptPicker(FrameLayout host) {
        View existing = findExisting(host);
        return existing != null && PROMPT_PICKER_TAG.equals(existing.getTag());
    }

    static void dismiss(FrameLayout host) {
        if (host == null) {
            return;
        }
        for (int index = host.getChildCount() - 1; index >= 0; index--) {
            View child = host.getChildAt(index);
            if (child != null && isOverlayTag(child.getTag())) {
                host.removeViewAt(index);
            }
        }
    }

    static void showPromptPicker(FrameLayout host, List<CustomAiPrompt> prompts,
            PromptPickerListener listener) {
        if (host == null || prompts == null || prompts.isEmpty()) {
            return;
        }
        Context context = host.getContext();
        CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(context);
        LinearLayout bar = buildStripContainer(context, palette);
        bar.setTag(PROMPT_PICKER_TAG);

        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 4), 0, dp(context, 4), 0);

        for (int index = 0; index < prompts.size(); index++) {
            final CustomAiPrompt prompt = prompts.get(index);
            TextView chip = buildPillChip(context, palette, prompt.name, false);
            chip.setOnClickListener(view -> listener.onPromptSelected(prompt));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 32));
            if (index > 0) {
                params.setMarginStart(dp(context, 6));
            }
            row.addView(chip, params);
        }
        scroll.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        bar.addView(scroll, scrollParams);
        bar.addView(buildCloseButton(context, palette, listener::onDismiss));

        attach(host, bar, dp(context, STRIP_HEIGHT_DP));
    }

    @SuppressLint("SetTextI18n")
    static void showLoading(FrameLayout host, String promptName, Runnable onCancel) {
        if (host == null) {
            return;
        }
        Context context = host.getContext();
        CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(context);
        LinearLayout bar = buildStripContainer(context, palette);

        ProgressBar spinner = new ProgressBar(context, null,
                android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(palette.successTint));
        LinearLayout.LayoutParams spinParams = new LinearLayout.LayoutParams(
                dp(context, 18), dp(context, 18));
        spinParams.setMarginStart(dp(context, 10));
        spinParams.setMarginEnd(dp(context, 10));
        bar.addView(spinner, spinParams);

        TextView label = new TextView(context);
        label.setText((promptName == null || promptName.isEmpty() ? "Writing" : promptName) + "…");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        label.setTextColor(palette.secondaryText);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(buildCloseButton(context, palette, onCancel));
        attach(host, bar, dp(context, STRIP_HEIGHT_DP));
    }

    static void showSuggestions(FrameLayout host, String promptName, List<String> suggestions,
            SuggestionListener listener) {
        if (host == null || suggestions == null || suggestions.isEmpty()) {
            return;
        }
        Context context = host.getContext();
        CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(context);

        if (suggestions.size() == 1 && isCompactSingleLine(suggestions.get(0))) {
            showSingleLineSuggestion(host, suggestions.get(0), palette, listener);
            return;
        }

        LinearLayout card = new LinearLayout(context);
        card.setTag(OVERLAY_TAG);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedStroke(
                palette.containerSurface, palette.hairlineStroke, dp(context, 18), dp(context, 1)));
        card.setElevation(dp(context, 8));
        card.setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 6));

        // Compact header bar (prompt name + close button — subtle, Google-minimal).
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 8), dp(context, 2), dp(context, 2), dp(context, 2));

        TextView title = new TextView(context);
        title.setText(promptName == null ? "" : promptName);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(palette.secondaryText);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(buildCloseButton(context, palette, listener::onDismiss));
        card.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 30)));

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int index = 0; index < suggestions.size(); index++) {
            final String text = suggestions.get(index);
            TextView item = new TextView(context);
            item.setText(text);
            item.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            item.setLineSpacing(dp(context, 2), 1f);
            item.setTextColor(palette.primaryText);
            item.setMaxLines(4);
            item.setEllipsize(TextUtils.TruncateAt.END);
            item.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
            item.setBackground(rippleRounded(palette.chipSurface, palette.ripple, dp(context, 12)));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> listener.onAccept(text));
            item.setOnLongClickListener(v -> {
                listener.onCopy(text);
                return true;
            });
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (index > 0) {
                itemParams.topMargin = dp(context, 4);
            }
            list.addView(item, itemParams);
        }
        scroll.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(scroll, scrollParams);

        attachConstrainedCard(host, card, dp(context, MAX_CARD_HEIGHT_DP));
    }

    private static void showSingleLineSuggestion(FrameLayout host, final String suggestion,
            CustomAiOverlayPalette palette, SuggestionListener listener) {
        Context context = host.getContext();
        LinearLayout bar = buildStripContainer(context, palette);

        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setFillViewport(true);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        TextView text = new TextView(context);
        text.setText(suggestion);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        text.setTextColor(palette.primaryText);
        text.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        text.setSingleLine(true);
        text.setPadding(dp(context, 12), 0, dp(context, 12), 0);
        text.setBackground(rippleRounded(palette.chipSurface, palette.ripple, dp(context, 16)));
        text.setClickable(true);
        text.setFocusable(true);
        text.setOnClickListener(v -> listener.onAccept(suggestion));
        text.setOnLongClickListener(v -> {
            listener.onCopy(suggestion);
            return true;
        });

        scroll.addView(text, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                0, dp(context, 34), 1f);
        scrollParams.setMarginStart(dp(context, 4));
        bar.addView(scroll, scrollParams);
        bar.addView(buildCloseButton(context, palette, listener::onDismiss));
        attach(host, bar, dp(context, STRIP_HEIGHT_DP));
    }

    @SuppressLint("SetTextI18n")
    static void showStatusPill(FrameLayout host, String message, String actionLabel,
            Runnable onAction, Runnable onDismiss) {
        if (host == null || message == null || message.isEmpty()) {
            return;
        }
        Context context = host.getContext();
        CustomAiOverlayPalette palette = CustomAiOverlayPalette.from(context);
        LinearLayout bar = buildStripContainer(context, palette);

        TextView text = new TextView(context);
        text.setText(message);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        text.setTextColor(palette.primaryText);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setPadding(dp(context, 12), 0, dp(context, 8), 0);
        bar.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (actionLabel != null && !actionLabel.isEmpty() && onAction != null) {
            TextView action = buildPillChip(context, palette, actionLabel, true);
            action.setOnClickListener(v -> onAction.run());
            LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, 30));
            actionParams.setMarginEnd(dp(context, 4));
            bar.addView(action, actionParams);
        }

        if (onDismiss != null) {
            bar.addView(buildCloseButton(context, palette, onDismiss));
        }

        attach(host, bar, dp(context, 40));
    }

    private static LinearLayout buildStripContainer(Context context,
            CustomAiOverlayPalette palette) {
        LinearLayout bar = new LinearLayout(context);
        bar.setTag(OVERLAY_TAG);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 2));
        bar.setBackground(roundedStroke(
                palette.containerSurface, palette.hairlineStroke, dp(context, 22), dp(context, 1)));
        bar.setElevation(dp(context, 6));
        return bar;
    }

    private static TextView buildPillChip(Context context, CustomAiOverlayPalette palette,
            String label, boolean emphasized) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setTextColor(emphasized ? palette.accentText : palette.primaryText);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        chip.setBackground(rippleRounded(
                emphasized ? palette.accentSurface : palette.chipSurface,
                palette.ripple,
                dp(context, 18)));
        chip.setClickable(true);
        chip.setFocusable(true);
        return chip;
    }

    @SuppressLint("SetTextI18n")
    private static TextView buildCloseButton(Context context, CustomAiOverlayPalette palette,
            Runnable onClick) {
        TextView close = new TextView(context);
        close.setText("×");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        close.setTextColor(palette.secondaryText);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Dismiss");
        close.setBackground(rippleRounded(0x00000000, palette.ripple, dp(context, 18)));
        close.setClickable(true);
        close.setFocusable(true);
        close.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.run();
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                dp(context, 34), dp(context, 34));
        close.setLayoutParams(params);
        return close;
    }

    private static void attach(FrameLayout host, View overlay, int heightPx) {
        Context context = host.getContext();
        int topMargin = resolveTopMargin(host);
        int width = Math.max(dp(context, 240), host.getWidth() - dp(context, 20));
        dismiss(host);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, heightPx);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.topMargin = topMargin;
        animateIn(overlay, context);
        host.addView(overlay, params);
        overlay.bringToFront();
    }

    private static void attachConstrainedCard(FrameLayout host, View card, int maxHeightPx) {
        Context context = host.getContext();
        int topMargin = resolveTopMargin(host);
        int width = Math.max(dp(context, 260), host.getWidth() - dp(context, 20));
        dismiss(host);
        card.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST));
        int measuredHeight = Math.min(maxHeightPx, Math.max(dp(context, 72), card.getMeasuredHeight()));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, measuredHeight);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.topMargin = topMargin;
        animateIn(card, context);
        host.addView(card, params);
        card.bringToFront();
    }

    private static void animateIn(View view, Context context) {
        view.setAlpha(0f);
        view.setTranslationY(-dp(context, 4));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ANIMATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private static int resolveTopMargin(FrameLayout host) {
        Context context = host.getContext();
        int[] hostLocation = new int[2];
        host.getLocationOnScreen(hostLocation);
        int keyboardTop = findKeyboardPanelTop(
                host, host, hostLocation[1], Integer.MAX_VALUE, 0);
        if (keyboardTop == Integer.MAX_VALUE) {
            return dp(context, 4);
        }
        return Math.max(dp(context, 2), keyboardTop - hostLocation[1] + dp(context, 4));
    }

    private static int findKeyboardPanelTop(FrameLayout host, View current,
            int hostScreenTop, int bestScreenTop, int depth) {
        if (current == null || depth > 16 || current.getVisibility() != View.VISIBLE
                || !current.isAttachedToWindow()) {
            return bestScreenTop;
        }
        if (current != host
                && current.getWidth() >= Math.round(host.getWidth() * 0.85f)
                && current.getHeight() >= dp(host.getContext(), 160)) {
            int[] location = new int[2];
            current.getLocationOnScreen(location);
            int hostBottom = hostScreenTop + host.getHeight();
            int minimumTop = hostScreenTop + host.getHeight() / 3;
            if (location[1] >= minimumTop
                    && location[1] + current.getHeight()
                    >= hostBottom - dp(host.getContext(), 48)) {
                bestScreenTop = Math.min(bestScreenTop, location[1]);
            }
        }
        if (current instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                bestScreenTop = findKeyboardPanelTop(
                        host, group.getChildAt(index), hostScreenTop,
                        bestScreenTop, depth + 1);
            }
        }
        return bestScreenTop;
    }

    private static View findExisting(FrameLayout host) {
        if (host == null) {
            return null;
        }
        for (int index = host.getChildCount() - 1; index >= 0; index--) {
            View child = host.getChildAt(index);
            if (child != null && isOverlayTag(child.getTag())) {
                return child;
            }
        }
        return null;
    }

    private static boolean isOverlayTag(Object tag) {
        return OVERLAY_TAG.equals(tag) || PROMPT_PICKER_TAG.equals(tag);
    }

    private static boolean isCompactSingleLine(String text) {
        return text != null && text.indexOf('\n') < 0 && text.length() <= 64;
    }

    private static Drawable rippleRounded(int fillColor, int rippleColor, int radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private static GradientDrawable roundedStroke(int fillColor, int strokeColor,
            int radiusPx, int strokeWidthPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(radiusPx);
        drawable.setStroke(strokeWidthPx, strokeColor);
        return drawable;
    }

    private static int dp(Context context, int value) {
        float density = context != null
                ? context.getResources().getDisplayMetrics().density : 1f;
        return Math.max(1, Math.round(value * density));
    }
}
