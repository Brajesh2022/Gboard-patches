package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
        final String emoji;
        final Object patchedMetadata;

        CachedPatch(int revision, String emoji, Object patchedMetadata) {
            this.revision = revision;
            this.emoji = emoji;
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
            String emoji = snapshot.emojiForLetter(pressText);
            if (emoji == null) {
                return original;
            }

            synchronized (PATCHED_BY_ORIGINAL) {
                CachedPatch cached = PATCHED_BY_ORIGINAL.get(original);
                if (cached != null
                        && cached.revision == snapshot.revision
                        && emoji.equals(cached.emoji)
                        && cached.patchedMetadata != null) {
                    return cached.patchedMetadata;
                }
                Object patched = handles.prependLongPressEmoji(
                        softKeyView.getContext(), original, emoji);
                if (patched == null) {
                    return original;
                }
                if (patched != original) {
                    ORIGINAL_METADATA_BY_PATCHED.put(patched, new WeakReference<>(original));
                }
                PATCHED_BY_ORIGINAL.put(original, new CachedPatch(snapshot.revision, emoji, patched));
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
        Context context = softKeyView.getContext();
        int topMargin = dpToPx(context, 2.5f);
        int endMargin = dpToPx(context, 3.5f);

        View existing = findOverlayView(softKeyView);
        if (existing instanceof ImageView imageView) {
            ViewGroup.LayoutParams lp = imageView.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams flp) {
                if (flp.width != sizePx || flp.height != sizePx
                        || flp.topMargin != topMargin || flp.getMarginEnd() != endMargin) {
                    flp.width = sizePx;
                    flp.height = sizePx;
                    flp.topMargin = topMargin;
                    flp.setMarginEnd(endMargin);
                    imageView.setLayoutParams(flp);
                }
            }
            return imageView;
        }

        ImageView overlay = new ImageView(context);
        overlay.setTag(OVERLAY_TAG);
        overlay.setScaleType(ImageView.ScaleType.FIT_CENTER);
        overlay.setClickable(false);
        overlay.setLongClickable(false);
        overlay.setFocusable(false);
        overlay.setFocusableInTouchMode(false);
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        overlay.setDuplicateParentStateEnabled(true);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                sizePx, sizePx, Gravity.TOP | Gravity.END);
        lp.topMargin = topMargin;
        lp.setMarginEnd(endMargin);
        softKeyView.addView(overlay, lp);
        return overlay;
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
