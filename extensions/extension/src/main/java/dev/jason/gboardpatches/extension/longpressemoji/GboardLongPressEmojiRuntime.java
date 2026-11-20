package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runtime hooks for Long-Press Emoji Keys (A-L, Z-M):
 * - before_stock (#350): prepends mapped emoji to LONG_PRESS ActionDef at index 0.
 * - after_stock (#500): renders Material-themed top-right emoji hint overlay on SoftKeyView.
 * - pointer_owner: ensures long-press scheduling on keys that lack stock accents (f,g,h,j,k,v,b,m).
 */
@SuppressWarnings("unused")
public final class GboardLongPressEmojiRuntime {
    private static final String TAG = "GboardPatches";
    private static final String LOG_PREFIX = "[gboard-long-press-emoji-keys] ";
    static final String OVERLAY_TAG = "gboard-patches:long-press-emoji-hint";

    private static final String ACCESS_POINTS_BAR_ITEM_SOFT_KEY_VIEW =
            "com.google.android.libraries.inputmethod.accesspoint.widget"
                    + ".AccessPointsBarItemSoftKeyView";
    private static final String HEADER_ID_PREFIX = "key_pos_header_";
    private static final String TOP_ROW_PREFIX = "E0";
    private static final String TOP_ROW_E10 = "E10";

    private static final Map<ClassLoader, WeakReference<GboardLongPressEmojiReflectionHandles>>
            HANDLES_BY_CLASS_LOADER = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, WeakReference<Object>> ORIGINAL_METADATA_BY_PATCHED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, CachedPatch> PATCHED_BY_ORIGINAL =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Boolean> BOUND_SOFT_KEY_VIEWS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Integer> HIDDEN_SECONDARY_LABEL_VISIBILITIES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final AtomicInteger ERROR_LOG_COUNT = new AtomicInteger(0);

    private GboardLongPressEmojiRuntime() {
    }

    private static final class CachedPatch {
        final int revision;
        final List<String> emojis;
        final Object patchedMetadata;

        CachedPatch(int revision, List<String> emojis, Object patchedMetadata) {
            this.revision = revision;
            this.emojis = emojis;
            this.patchedMetadata = patchedMetadata;
        }
    }

    public static Object patchIncomingSoftKeyMetadata(View softKeyView, Object metadata) {
        if (softKeyView == null || metadata == null) {
            return metadata;
        }
        Object incoming = metadata;
        try {
            ClassLoader classLoader = metadata.getClass().getClassLoader();
            if (classLoader == null) {
                return metadata;
            }
            GboardLongPressEmojiReflectionHandles handles = reflectionHandles(classLoader);
            Object original = unwrapOriginalMetadata(metadata);
            // Always observe stock text LONG_PRESS templates (including Q-P top row!) before
            // excluding non-A-M keys so accent-less keys (d, f, g, h, j, k, v, b, m) always have
            // a genuine Gboard text popup template ready.
            handles.observeTextLongPressTemplate(original);

            if (isExcludedSoftKeyView(softKeyView)) {
                return metadata;
            }

            GboardLongPressEmojiSettings.Snapshot snapshot =
                    GboardLongPressEmojiSettings.snapshot(softKeyView.getContext());
            if (!snapshot.enabled) {
                return original;
            }
            String pressText = handles.extractPressText(original);
            List<String> emojis = snapshot.emojisForLetter(pressText);
            if (emojis.isEmpty()) {
                return original;
            }

            synchronized (PATCHED_BY_ORIGINAL) {
                CachedPatch cached = PATCHED_BY_ORIGINAL.get(original);
                if (cached != null
                        && cached.revision == snapshot.revision
                        && emojis.equals(cached.emojis)
                        && cached.patchedMetadata != null) {
                    return cached.patchedMetadata;
                }
                Object patched = handles.prependLongPressEmojis(
                        softKeyView.getContext(), original, emojis);
                if (patched == null) {
                    return original;
                }
                if (patched != original) {
                    ORIGINAL_METADATA_BY_PATCHED.put(patched, new WeakReference<>(original));
                }
                PATCHED_BY_ORIGINAL.put(original, new CachedPatch(snapshot.revision, emojis, patched));
                return patched;
            }
        } catch (Throwable throwable) {
            logError("beforeSoftKeyBound failed", throwable);
            return incoming;
        }
    }

    public static void afterSoftKeyBound(Object receiver) {
        if (!(receiver instanceof ViewGroup softKeyView)) {
            return;
        }
        if (isExcludedSoftKeyView(softKeyView)) {
            return;
        }
        try {
            ClassLoader classLoader = softKeyView.getClass().getClassLoader();
            if (classLoader == null) {
                return;
            }
            GboardLongPressEmojiReflectionHandles handles = reflectionHandles(classLoader);
            Object boundMetadata = handles.extractSoftKeyMetadata(softKeyView);
            GboardLongPressEmojiSettings.Snapshot snapshot =
                    GboardLongPressEmojiSettings.snapshot(softKeyView.getContext());

            String emoji = null;
            if (snapshot.enabled && boundMetadata != null) {
                String pressText = handles.extractPressText(boundMetadata);
                String mapped = snapshot.emojiForLetter(pressText);
                if (mapped != null) {
                    String firstLongPress = handles.extractFirstLongPressPayload(boundMetadata);
                    if (mapped.equals(firstLongPress)) {
                        emoji = mapped;
                    }
                }
            }

            if (emoji == null) {
                clearOverlay(softKeyView);
                return;
            }

            synchronized (BOUND_SOFT_KEY_VIEWS) {
                BOUND_SOFT_KEY_VIEWS.put(softKeyView, Boolean.TRUE);
            }
            applyOverlay(softKeyView, emoji, snapshot);
        } catch (Throwable throwable) {
            logError("afterSoftKeyBound failed", throwable);
        }
    }

    public static void maybeEnsureLongPressScheduled(Object pointerTracker, View softKeyView) {
        if (pointerTracker == null || softKeyView == null) {
            return;
        }
        if (isExcludedSoftKeyView(softKeyView)) {
            return;
        }
        try {
            GboardLongPressEmojiSettings.Snapshot snapshot =
                    GboardLongPressEmojiSettings.snapshot(softKeyView.getContext());
            if (!snapshot.enabled) {
                return;
            }
            ClassLoader classLoader = pointerTracker.getClass().getClassLoader();
            if (classLoader == null) {
                return;
            }
            GboardLongPressEmojiReflectionHandles handles = reflectionHandles(classLoader);
            Object metadata = handles.extractSoftKeyMetadata(softKeyView);
            if (metadata == null) {
                return;
            }
            String pressText = handles.extractPressText(metadata);
            String mapped = snapshot.emojiForLetter(pressText);
            if (mapped == null) {
                return;
            }
            String firstLongPress = handles.extractFirstLongPressPayload(metadata);
            if (!mapped.equals(firstLongPress)) {
                return;
            }
            handles.scheduleLongPress(pointerTracker);
        } catch (Throwable throwable) {
            logError("maybeEnsureLongPressScheduled failed", throwable);
        }
    }

    public static void refreshBoundKeys(Context context) {
        List<View> views;
        synchronized (BOUND_SOFT_KEY_VIEWS) {
            views = new ArrayList<View>(BOUND_SOFT_KEY_VIEWS.keySet());
        }
        for (View view : views) {
            if (view == null) {
                continue;
            }
            try {
                view.post(() -> afterSoftKeyBound(view));
            } catch (Throwable ignored) {
                // Ignore detached views.
            }
        }
    }

    private static void applyOverlay(ViewGroup softKeyView, String emoji,
            GboardLongPressEmojiSettings.Snapshot snapshot) {
        Context context = softKeyView.getContext();
        int sampledKeyColor = samplePrimaryLabelColor(softKeyView);
        boolean darkSurface = GboardLongPressEmojiHintRenderer.isDarkKeySurface(
                context, sampledKeyColor);

        float sizeDp = GboardLongPressEmojiHintRenderer.hintSizeDp(snapshot.hintSize);
        int sizePx = Math.max(10, dpToPx(context, sizeDp));
        Bitmap bitmap = GboardLongPressEmojiHintRenderer.renderHintBitmap(
                context, emoji, snapshot.colorMode, sizePx, darkSurface, sampledKeyColor);
        if (bitmap == null) {
            clearOverlay(softKeyView);
            return;
        }

        suppressCollidingSecondaryLabels(softKeyView);

        ImageView overlay = ensureOverlayView(softKeyView, sizePx);
        overlay.setImageBitmap(bitmap);
        overlay.setVisibility(View.VISIBLE);
    }

    private static void clearOverlay(ViewGroup softKeyView) {
        View existing = findOverlayView(softKeyView);
        if (existing != null) {
            existing.setVisibility(View.GONE);
        }
        restoreSecondaryLabels(softKeyView);
    }

    private static ImageView ensureOverlayView(ViewGroup softKeyView, int sizePx) {
        View existing = findOverlayView(softKeyView);
        if (existing instanceof HintOverlayView overlay) {
            overlay.updateMetrics(sizePx);
            return overlay;
        }

        HintOverlayView overlay = new HintOverlayView(softKeyView, sizePx);
        overlay.setTag(OVERLAY_TAG);
        overlay.setScaleType(ImageView.ScaleType.FIT_CENTER);
        overlay.setClickable(false);
        overlay.setLongClickable(false);
        overlay.setFocusable(false);
        overlay.setFocusableInTouchMode(false);
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        overlay.setDuplicateParentStateEnabled(true);

        Context context = softKeyView.getContext();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                sizePx, sizePx, Gravity.TOP | Gravity.END);
        lp.topMargin = dpToPx(context, 2.5f);
        lp.setMarginEnd(dpToPx(context, 3.5f));
        softKeyView.addView(overlay, lp);
        overlay.updatePosition();
        return overlay;
    }

    /**
     * Anchors the top-right emoji hint inside the visible keycap bounds of SoftKeyView.
     * Edge keys such as 'L' (row 2 right) have a wider touch target extending past the visible
     * keycap; tracking layout bounds keeps the emoji neatly inside the keycap on every key.
     */
    static final class HintOverlayView extends ImageView implements View.OnLayoutChangeListener {
        private final ViewGroup softKeyView;
        private int sizePx;

        HintOverlayView(ViewGroup softKeyView, int sizePx) {
            super(softKeyView.getContext());
            this.softKeyView = softKeyView;
            this.sizePx = sizePx;
            softKeyView.addOnLayoutChangeListener(this);
        }

        void updateMetrics(int newSizePx) {
            this.sizePx = newSizePx;
            updatePosition();
        }

        void updatePosition() {
            ViewGroup.LayoutParams rawLp = getLayoutParams();
            if (!(rawLp instanceof FrameLayout.LayoutParams lp)) {
                return;
            }
            Context context = softKeyView.getContext();
            int baseTop = dpToPx(context, 2.5f);
            int baseEnd = dpToPx(context, 3.5f);

            int[] insets = computeKeycapTopEndInsets(softKeyView, this, baseTop, baseEnd);
            int targetTop = insets[0];
            int targetEnd = insets[1];

            if (lp.width != sizePx || lp.height != sizePx
                    || lp.topMargin != targetTop || lp.getMarginEnd() != targetEnd) {
                lp.width = sizePx;
                lp.height = sizePx;
                lp.topMargin = targetTop;
                lp.setMarginEnd(targetEnd);
                setLayoutParams(lp);
            }
        }

        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom,
                int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (getVisibility() == View.VISIBLE) {
                updatePosition();
            }
        }
    }

    /**
     * Computes {topMargin, endMargin} for a Gravity.TOP | Gravity.END child of {@code softKeyView}
     * so it always sits inside the visible keycap even when {@code softKeyView} has extra outer
     * touch-target width (such as 'L' on QWERTY row 2).
     */
    static int[] computeKeycapTopEndInsets(ViewGroup softKeyView, View overlay,
            int baseTopMargin, int baseEndMargin) {
        int width = softKeyView.getWidth();
        int height = softKeyView.getHeight();
        if (width <= 0 || height <= 0) {
            return new int[]{baseTopMargin, baseEndMargin};
        }

        int padTop = softKeyView.getPaddingTop();
        int padEnd = softKeyView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                ? softKeyView.getPaddingLeft()
                : softKeyView.getPaddingRight();
        int visibleTop = padTop;
        int visibleRight = width - padEnd;

        View primaryLabel = softKeyView.findViewById(
                GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID);

        // 1. Check for an inner keycap container wrapping primaryLabel or a child drawing the keycap.
        View keycapView = findInnerKeycapView(softKeyView, primaryLabel, overlay);
        if (keycapView != null && keycapView.getWidth() > 0 && keycapView.getHeight() > 0) {
            Rect bounds = relativeBounds(softKeyView, keycapView);
            int capRight = bounds.right;
            int capTop = bounds.top;
            // If the inner container itself carries asymmetric outer right padding (e.g. 'L'),
            // respect its inner content right edge too.
            int capPadEnd = keycapView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? keycapView.getPaddingLeft()
                    : keycapView.getPaddingRight();
            int capPadStart = keycapView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? keycapView.getPaddingRight()
                    : keycapView.getPaddingLeft();
            if (capPadEnd > capPadStart + dpToPx(softKeyView.getContext(), 4f)) {
                capRight -= capPadEnd;
            }
            visibleTop = Math.max(visibleTop, capTop);
            visibleRight = Math.min(visibleRight, capRight);
        } else {
            // 2. Check SoftKeyView's own background drawable padding (e.g., InsetDrawable / 9-patch).
            Drawable bg = softKeyView.getBackground();
            if (bg != null) {
                Rect bgPad = new Rect();
                if (bg.getPadding(bgPad)) {
                    int bgPadEnd = softKeyView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                            ? bgPad.left
                            : bgPad.right;
                    visibleTop = Math.max(visibleTop, bgPad.top);
                    visibleRight = Math.min(visibleRight, width - bgPadEnd);
                }
            }
        }

        // 3. Fallback via primaryLabel geometry if the keycap is still flush with the outer edge
        //    on an edge-padded key like 'L' (whose label is shifted left of center).
        int extraInsetThreshold = dpToPx(softKeyView.getContext(), 6f);
        if (primaryLabel != null && primaryLabel.getWidth() > 0
                && (width - padEnd) - visibleRight < extraInsetThreshold) {
            Rect labelBounds = relativeBounds(softKeyView, primaryLabel);
            int contentLeft = labelBounds.left + primaryLabel.getPaddingLeft();
            int contentRight = labelBounds.right - primaryLabel.getPaddingRight();
            if (contentRight > contentLeft) {
                float contentCenterX = (contentLeft + contentRight) * 0.5f;
                int contentSpan = contentRight - contentLeft;
                if (contentSpan > width * 0.45f && (width - contentRight) > extraInsetThreshold) {
                    visibleRight = Math.min(visibleRight, contentRight);
                } else if (contentCenterX < width * 0.44f && contentCenterX > 0f) {
                    int inferredCapRight = Math.round(contentCenterX * 2f);
                    visibleRight = Math.min(visibleRight, inferredCapRight);
                }
            }
        }

        int extraTop = Math.max(0, visibleTop - padTop);
        int extraEnd = Math.max(0, (width - padEnd) - visibleRight);
        // Never push the hint past the left half of the key.
        int maxEnd = Math.max(0, width - dpToPx(softKeyView.getContext(), 16f));
        int finalEnd = Math.min(extraEnd + baseEndMargin, maxEnd);
        int finalTop = Math.min(extraTop + baseTopMargin, Math.max(0, height / 2));
        return new int[]{finalTop, finalEnd};
    }

    private static View findInnerKeycapView(ViewGroup softKeyView, View primaryLabel,
            View overlay) {
        if (primaryLabel != null) {
            View current = primaryLabel;
            View innerContainer = null;
            ViewParent parent = current.getParent();
            while (parent instanceof ViewGroup group && group != softKeyView) {
                innerContainer = group;
                parent = group.getParent();
            }
            if (innerContainer != null) {
                return innerContainer;
            }
        }
        int count = softKeyView.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = softKeyView.getChildAt(i);
            if (child == null || child == overlay || child == primaryLabel) {
                continue;
            }
            if (child.getVisibility() == View.VISIBLE && child.getBackground() != null
                    && child.getWidth() > 0 && child.getHeight() > 0) {
                return child;
            }
        }
        return null;
    }

    private static Rect relativeBounds(ViewGroup ancestor, View descendant) {
        int left = 0;
        int top = 0;
        View current = descendant;
        while (current != null && current != ancestor) {
            left += current.getLeft();
            top += current.getTop();
            ViewParent parent = current.getParent();
            if (!(parent instanceof View)) {
                break;
            }
            current = (View) parent;
        }
        return new Rect(left, top, left + descendant.getWidth(), top + descendant.getHeight());
    }

    private static View findOverlayView(ViewGroup softKeyView) {
        int count = softKeyView.getChildCount();
        for (int i = count - 1; i >= 0; i--) {
            View child = softKeyView.getChildAt(i);
            if (child != null && OVERLAY_TAG.equals(child.getTag())) {
                return child;
            }
        }
        return null;
    }

    private static int samplePrimaryLabelColor(ViewGroup softKeyView) {
        View primary = softKeyView.findViewById(
                GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        if (primary instanceof TextView textView) {
            return textView.getCurrentTextColor();
        }
        int count = softKeyView.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = softKeyView.getChildAt(i);
            if (child instanceof TextView textView && textView.getVisibility() == View.VISIBLE) {
                CharSequence text = textView.getText();
                if (text != null && text.length() == 1) {
                    return textView.getCurrentTextColor();
                }
            }
        }
        return 0;
    }

    private static void suppressCollidingSecondaryLabels(ViewGroup softKeyView) {
        int count = softKeyView.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = softKeyView.getChildAt(i);
            if (child == null || OVERLAY_TAG.equals(child.getTag())) {
                continue;
            }
            if (child.getId() == GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID) {
                continue;
            }
            if (child instanceof TextView && child.getVisibility() == View.VISIBLE) {
                synchronized (HIDDEN_SECONDARY_LABEL_VISIBILITIES) {
                    if (!HIDDEN_SECONDARY_LABEL_VISIBILITIES.containsKey(child)) {
                        HIDDEN_SECONDARY_LABEL_VISIBILITIES.put(child, child.getVisibility());
                    }
                }
                child.setVisibility(View.INVISIBLE);
            }
        }
    }

    private static void restoreSecondaryLabels(ViewGroup softKeyView) {
        int count = softKeyView.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = softKeyView.getChildAt(i);
            if (child == null) {
                continue;
            }
            Integer originalVisibility;
            synchronized (HIDDEN_SECONDARY_LABEL_VISIBILITIES) {
                originalVisibility = HIDDEN_SECONDARY_LABEL_VISIBILITIES.remove(child);
            }
            if (originalVisibility != null) {
                child.setVisibility(originalVisibility.intValue());
            }
        }
    }

    private static Object unwrapOriginalMetadata(Object metadata) {
        WeakReference<Object> ref = ORIGINAL_METADATA_BY_PATCHED.get(metadata);
        Object original = ref == null ? null : ref.get();
        return original != null ? original : metadata;
    }

    private static boolean isExcludedSoftKeyView(View view) {
        if (view == null) {
            return true;
        }
        String className = view.getClass().getName();
        if (ACCESS_POINTS_BAR_ITEM_SOFT_KEY_VIEW.equals(className)) {
            return true;
        }
        int id = view.getId();
        if (id != View.NO_ID) {
            try {
                String entryName = view.getResources().getResourceEntryName(id);
                if (entryName != null) {
                    if (entryName.startsWith(HEADER_ID_PREFIX)
                            || entryName.startsWith(TOP_ROW_PREFIX)
                            || TOP_ROW_E10.equals(entryName)) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
                // Synthetic/unmapped resource ID is fine.
            }
        }
        return false;
    }

    private static GboardLongPressEmojiReflectionHandles reflectionHandles(ClassLoader classLoader)
            throws Throwable {
        synchronized (HANDLES_BY_CLASS_LOADER) {
            WeakReference<GboardLongPressEmojiReflectionHandles> ref =
                    HANDLES_BY_CLASS_LOADER.get(classLoader);
            GboardLongPressEmojiReflectionHandles cached = ref == null ? null : ref.get();
            if (cached != null) {
                return cached;
            }
            GboardLongPressEmojiReflectionHandles created =
                    new GboardLongPressEmojiReflectionHandles(classLoader);
            HANDLES_BY_CLASS_LOADER.put(classLoader, new WeakReference<>(created));
            return created;
        }
    }

    private static int dpToPx(Context context, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics()));
    }

    private static void logError(String message, Throwable throwable) {
        try {
            if (ERROR_LOG_COUNT.getAndIncrement() < 8) {
                Log.w(TAG, LOG_PREFIX + message, throwable);
            }
        } catch (Throwable ignored) {
            // Logging must never affect the keyboard path.
        }
    }
}
