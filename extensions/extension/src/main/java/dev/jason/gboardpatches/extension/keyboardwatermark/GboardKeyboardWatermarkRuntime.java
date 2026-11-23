package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Runtime overlay controller that draws the configured watermark directly on top of the active
 * Gboard keyboard surface (including over keycaps and labels) via {@link View#getOverlay()}.
 *
 * <p>Using {@code ViewOverlay} avoids adding child views to Gboard's ViewGroups, never intercepts
 * touches, automatically clips to rounded keyboard outlines, and stays compatible with Frosted
 * Glass, Rounded Keyboard, Split/Floating modes, and Long-Press Emoji Hints.
 */
public final class GboardKeyboardWatermarkRuntime {
    private static final String KEYBOARD_ROOT_OUTLINE_TAG = ".keyboard-base-area.keyboard-outline";
    private static final String KEYBOARD_ROOT_FLOATING_TAG = ".keyboard-base-area";
    private static final String KEYBOARD_BODY_TAG_MARKER = ".keyboard-body-area";
    private static final String CANDIDATE_TAG_MARKER = ".for-candidate-key";
    private static final String SOFT_KEYBOARD_VIEW_SIMPLE_NAME = "SoftKeyboardView";

    private static final long DELAYED_RESYNC_MS = 80L;
    private static final long THEME_RESAMPLE_INTERVAL_MS = 1000L;
    private static final int MAX_TEXT_SAMPLE_NODES = 96;

    private static final Map<Window, WindowState> STATES = new WeakHashMap<>();
    private static volatile WeakReference<InputMethodService> activeService =
            new WeakReference<>(null);

    private GboardKeyboardWatermarkRuntime() {
    }

    public static void onWindowShown(Object receiver) {
        handleActiveLifecycle(receiver);
    }

    public static void onStartInputView(Object receiver) {
        handleActiveLifecycle(receiver);
    }

    public static void onFinishInputView(Object receiver) {
        try {
            if (!(receiver instanceof InputMethodService service)) {
                return;
            }
            Window window = windowOf(service);
            if (window == null) {
                return;
            }
            if (!GboardPatchesSettings.isUserUnlocked(service)) {
                return;
            }
            GboardKeyboardWatermarkSettings.Snapshot snapshot =
                    GboardKeyboardWatermarkSettings.snapshot(service);
            if (!snapshot.enabled) {
                detachWindow(window);
            }
        } catch (Throwable ignored) {
            // Never disrupt IME teardown.
        }
    }

    public static void onWindowHidden(Object receiver) {
        try {
            if (!(receiver instanceof InputMethodService service)) {
                return;
            }
            Window window = windowOf(service);
            if (window != null) {
                pauseObservers(window);
            }
        } catch (Throwable ignored) {
            // Never disrupt IME hiding.
        }
    }

    public static void notifySettingsChanged() {
        try {
            InputMethodService service = activeService.get();
            if (service == null) {
                return;
            }
            Window window = windowOf(service);
            if (window == null) {
                return;
            }
            View decor = window.getDecorView();
            if (decor != null) {
                decor.post(() -> syncWindow(window, service));
            }
        } catch (Throwable ignored) {
            // Best-effort live refresh.
        }
    }

    private static void handleActiveLifecycle(Object receiver) {
        try {
            if (!(receiver instanceof InputMethodService service)) {
                return;
            }
            activeService = new WeakReference<>(service);
            if (!GboardPatchesSettings.isUserUnlocked(service)) {
                return;
            }
            Window window = windowOf(service);
            if (window == null) {
                return;
            }
            if (!isFeatureActive(service)) {
                detachWindow(window);
                return;
            }
            GboardKeyboardWatermarkSettings.Snapshot snapshot =
                    GboardKeyboardWatermarkSettings.snapshot(service);
            if (!snapshot.enabled) {
                detachWindow(window);
                return;
            }
            syncWindow(window, service);
            scheduleFollowUpSync(window, service);
        } catch (Throwable ignored) {
            // Lifecycle hooks must fail closed and never crash the IME.
        }
    }

    private static boolean isFeatureActive(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_KEYBOARD_WATERMARK);
    }

    /** Package-visible for Robolectric unit tests. */
    static void syncWindow(Window window, Context context) {
        if (window == null || context == null) {
            return;
        }
        View decor = window.getDecorView();
        if (decor == null) {
            return;
        }
        if (!GboardPatchesSettings.isUserUnlocked(context)) {
            return;
        }
        GboardKeyboardWatermarkSettings.Snapshot snapshot =
                GboardKeyboardWatermarkSettings.snapshot(context);
        if (!snapshot.enabled) {
            detachWindow(window);
            return;
        }

        WindowState state = getOrCreateState(window);
        installDecorObservers(window, decor, context, state);
        applyToViewTree(decor, context, snapshot, state);
    }

    /** Package-visible for Robolectric unit tests without a full InputMethodService. */
    static boolean applyToViewTree(
            View decor,
            Context context,
            GboardKeyboardWatermarkSettings.Snapshot snapshot,
            WindowState state) {
        if (decor == null || context == null || state == null) {
            return false;
        }
        if (snapshot == null || !snapshot.enabled) {
            detachTarget(state);
            return false;
        }
        Bitmap bitmap = GboardKeyboardWatermarkImages.resolveBitmap(context, snapshot);
        if (bitmap == null || bitmap.isRecycled()) {
            detachTarget(state);
            return false;
        }

        View target = resolveTargetView(decor, snapshot.coverageArea, state);
        if (target == null) {
            detachTarget(state);
            return false;
        }

        int width = target.getWidth();
        int height = target.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }

        View previousTarget = state.attachedTarget == null ? null : state.attachedTarget.get();
        boolean targetChanged = previousTarget != target;
        if (targetChanged) {
            detachTarget(state);
            state.attachedTarget = new WeakReference<>(target);
            target.getOverlay().add(state.drawable);
            View.OnLayoutChangeListener layoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
                int newW = r - l;
                int newH = b - t;
                if (newW > 0 && newH > 0) {
                    state.drawable.setBounds(0, 0, newW, newH);
                    state.lastWidth = newW;
                    state.lastHeight = newH;
                    v.invalidate();
                }
            };
            state.targetLayoutListener = layoutListener;
            target.addOnLayoutChangeListener(layoutListener);
        }

        long now = SystemClock.uptimeMillis();
        boolean shouldSampleTheme = targetChanged
                || state.lastThemeSampleMs == 0L
                || (now - state.lastThemeSampleMs) >= THEME_RESAMPLE_INTERVAL_MS
                || state.lastRevision != snapshot.revision;
        if (shouldSampleTheme) {
            state.darkKeyboard = isDarkKeyboardSurface(context, target);
            state.lastThemeSampleMs = now;
        }

        boolean boundsChanged = state.lastWidth != width || state.lastHeight != height;
        boolean visualsChanged = targetChanged
                || boundsChanged
                || state.lastRevision != snapshot.revision
                || state.lastBitmap != bitmap
                || state.lastDarkKeyboard != state.darkKeyboard;

        if (visualsChanged) {
            state.drawable.setBounds(0, 0, width, height);
            state.drawable.update(context, bitmap, snapshot, state.darkKeyboard);
            state.lastWidth = width;
            state.lastHeight = height;
            state.lastRevision = snapshot.revision;
            state.lastBitmap = bitmap;
            state.lastDarkKeyboard = state.darkKeyboard;
            target.invalidate();
        }
        return true;
    }

    static View resolveTargetView(View decor, String coverageArea, WindowState state) {
        if (decor == null) {
            return null;
        }
        if (GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD.equals(coverageArea)) {
            View outline = findUsableByExactTag(decor, KEYBOARD_ROOT_OUTLINE_TAG);
            if (outline != null) {
                return outline;
            }
            View floating = findUsableByExactTag(decor, KEYBOARD_ROOT_FLOATING_TAG);
            if (floating != null) {
                return floating;
            }
            View body = findLargestUsableBodyArea(decor);
            return body != null ? body : findUsableSoftKeyboardView(decor);
        }

        // Default: COVERAGE_KEYS_ONLY — floats right across the key grid, keeping toolbar crisp.
        View body = findLargestUsableBodyArea(decor);
        if (body != null) {
            return body;
        }
        View softKeyboard = findUsableSoftKeyboardView(decor);
        if (softKeyboard != null) {
            return softKeyboard;
        }
        View outline = findUsableByExactTag(decor, KEYBOARD_ROOT_OUTLINE_TAG);
        return outline != null ? outline : findUsableByExactTag(decor, KEYBOARD_ROOT_FLOATING_TAG);
    }

    private static View findUsableByExactTag(View view, String expectedTag) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return null;
        }
        Object tag = view.getTag();
        if (expectedTag.equals(tag) && isUsableContainer(view)) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findUsableByExactTag(group.getChildAt(i), expectedTag);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static View findLargestUsableBodyArea(View root) {
        View[] best = new View[1];
        long[] bestArea = new long[1];
        collectLargestBodyArea(root, best, bestArea);
        return best[0];
    }

    private static void collectLargestBodyArea(View view, View[] best, long[] bestArea) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        Object tagObj = view.getTag();
        if (tagObj instanceof String tag
                && tag.contains(KEYBOARD_BODY_TAG_MARKER)
                && !tag.contains(CANDIDATE_TAG_MARKER)
                && isUsableContainer(view)) {
            long area = (long) view.getWidth() * view.getHeight();
            if (area > bestArea[0]) {
                bestArea[0] = area;
                best[0] = view;
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                collectLargestBodyArea(group.getChildAt(i), best, bestArea);
            }
        }
    }

    private static View findUsableSoftKeyboardView(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return null;
        }
        if (SOFT_KEYBOARD_VIEW_SIMPLE_NAME.equals(view.getClass().getSimpleName())
                && isUsableContainer(view)) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findUsableSoftKeyboardView(group.getChildAt(i));
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static boolean isUsableContainer(View view) {
        return view.getVisibility() == View.VISIBLE
                && view.getWidth() > 0
                && view.getHeight() > 0;
    }

    /**
     * Infers whether the live Gboard surface is dark by sampling visible keycap label colors
     * (bright labels mean dark keys, dark labels mean light keys), falling back to system night
     * mode when no labels are present yet.
     */
    static boolean isDarkKeyboardSurface(Context context, View target) {
        int[] sampledColor = new int[1];
        int[] visited = new int[1];
        sampleKeyTextColor(target, sampledColor, visited);
        if (sampledColor[0] != 0) {
            int color = sampledColor[0];
            float lum = (0.299f * Color.red(color)
                    + 0.587f * Color.green(color)
                    + 0.114f * Color.blue(color)) / 255f;
            return lum >= 0.50f;
        }
        return context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static void sampleKeyTextColor(View view, int[] result, int[] visited) {
        if (view == null || result[0] != 0 || visited[0] >= MAX_TEXT_SAMPLE_NODES) {
            return;
        }
        if (view.getVisibility() != View.VISIBLE) {
            return;
        }
        visited[0]++;
        if (view instanceof TextView textView) {
            CharSequence text = textView.getText();
            if (text != null && text.length() > 0) {
                int color = textView.getCurrentTextColor();
                if (Color.alpha(color) >= 128) {
                    result[0] = color;
                    return;
                }
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                sampleKeyTextColor(group.getChildAt(i), result, visited);
                if (result[0] != 0 || visited[0] >= MAX_TEXT_SAMPLE_NODES) {
                    return;
                }
            }
        }
    }

    private static void installDecorObservers(
            Window window, View decor, Context context, WindowState state) {
        View observedDecor = state.observedDecor == null ? null : state.observedDecor.get();
        if (observedDecor == decor && state.decorLayoutListener != null) {
            return;
        }
        removeDecorObservers(state);
        state.observedDecor = new WeakReference<>(decor);
        WeakReference<Window> windowRef = new WeakReference<>(window);
        WeakReference<Context> contextRef = new WeakReference<>(context);

        View.OnLayoutChangeListener layoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            Window w = windowRef.get();
            Context c = contextRef.get();
            if (w != null && c != null) {
                syncWindow(w, c);
            }
        };
        ViewTreeObserver.OnGlobalLayoutListener globalListener = () -> {
            Window w = windowRef.get();
            Context c = contextRef.get();
            if (w == null || c == null) {
                return;
            }
            View attached = state.attachedTarget == null ? null : state.attachedTarget.get();
            boolean needsSync = attached == null
                    || !attached.isAttachedToWindow()
                    || attached.getVisibility() != View.VISIBLE
                    || attached.getWidth() != state.lastWidth
                    || attached.getHeight() != state.lastHeight
                    || state.lastRevision != GboardKeyboardWatermarkSettings.currentRevision();
            if (needsSync) {
                syncWindow(w, c);
            }
        };
        state.decorLayoutListener = layoutListener;
        state.globalLayoutListener = globalListener;
        decor.addOnLayoutChangeListener(layoutListener);
        ViewTreeObserver tree = decor.getViewTreeObserver();
        if (tree != null && tree.isAlive()) {
            tree.addOnGlobalLayoutListener(globalListener);
            state.observedTree = new WeakReference<>(tree);
        }
    }

    private static void scheduleFollowUpSync(Window window, Context context) {
        View decor = window.getDecorView();
        if (decor == null) {
            return;
        }
        WindowState state = getOrCreateState(window);
        cancelPendingSyncs(state);
        WeakReference<Window> windowRef = new WeakReference<>(window);
        WeakReference<Context> contextRef = new WeakReference<>(context);
        Runnable immediate = () -> {
            Window w = windowRef.get();
            Context c = contextRef.get();
            if (w != null && c != null) {
                syncWindow(w, c);
            }
        };
        Runnable delayed = () -> {
            Window w = windowRef.get();
            Context c = contextRef.get();
            if (w != null && c != null) {
                syncWindow(w, c);
            }
        };
        state.pendingHost = new WeakReference<>(decor);
        state.immediateSync = immediate;
        state.delayedSync = delayed;
        decor.post(immediate);
        decor.postDelayed(delayed, DELAYED_RESYNC_MS);
    }

    private static void pauseObservers(Window window) {
        WindowState state;
        synchronized (STATES) {
            state = STATES.get(window);
        }
        if (state == null) {
            return;
        }
        cancelPendingSyncs(state);
        removeDecorObservers(state);
    }

    static void detachWindow(Window window) {
        WindowState state;
        synchronized (STATES) {
            state = STATES.remove(window);
        }
        if (state == null) {
            return;
        }
        cancelPendingSyncs(state);
        removeDecorObservers(state);
        detachTarget(state);
    }

    private static void detachTarget(WindowState state) {
        View target = state.attachedTarget == null ? null : state.attachedTarget.get();
        if (target != null) {
            try {
                target.getOverlay().remove(state.drawable);
            } catch (Throwable ignored) {
                // Target may already be detached.
            }
            if (state.targetLayoutListener != null) {
                target.removeOnLayoutChangeListener(state.targetLayoutListener);
            }
            target.invalidate();
        }
        state.attachedTarget = null;
        state.targetLayoutListener = null;
        state.lastWidth = 0;
        state.lastHeight = 0;
        state.lastBitmap = null;
    }

    private static void removeDecorObservers(WindowState state) {
        View decor = state.observedDecor == null ? null : state.observedDecor.get();
        if (decor != null && state.decorLayoutListener != null) {
            decor.removeOnLayoutChangeListener(state.decorLayoutListener);
        }
        if (state.globalLayoutListener != null) {
            ViewTreeObserver tree = state.observedTree == null ? null : state.observedTree.get();
            if (tree != null && tree.isAlive()) {
                tree.removeOnGlobalLayoutListener(state.globalLayoutListener);
            } else if (decor != null) {
                ViewTreeObserver currentTree = decor.getViewTreeObserver();
                if (currentTree != null && currentTree.isAlive()) {
                    currentTree.removeOnGlobalLayoutListener(state.globalLayoutListener);
                }
            }
        }
        state.observedDecor = null;
        state.observedTree = null;
        state.decorLayoutListener = null;
        state.globalLayoutListener = null;
    }

    private static void cancelPendingSyncs(WindowState state) {
        View host = state.pendingHost == null ? null : state.pendingHost.get();
        if (host != null) {
            if (state.immediateSync != null) {
                host.removeCallbacks(state.immediateSync);
            }
            if (state.delayedSync != null) {
                host.removeCallbacks(state.delayedSync);
            }
        }
        state.pendingHost = null;
        state.immediateSync = null;
        state.delayedSync = null;
    }

    private static WindowState getOrCreateState(Window window) {
        synchronized (STATES) {
            WindowState state = STATES.get(window);
            if (state == null) {
                state = new WindowState();
                STATES.put(window, state);
            }
            return state;
        }
    }

    private static Window windowOf(InputMethodService service) {
        if (service == null) {
            return null;
        }
        Dialog dialog = service.getWindow();
        return dialog == null ? null : dialog.getWindow();
    }

    static final class WindowState {
        final GboardKeyboardWatermarkDrawable drawable = new GboardKeyboardWatermarkDrawable();
        WeakReference<View> attachedTarget;
        View.OnLayoutChangeListener targetLayoutListener;
        WeakReference<View> observedDecor;
        WeakReference<ViewTreeObserver> observedTree;
        View.OnLayoutChangeListener decorLayoutListener;
        ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener;
        WeakReference<View> pendingHost;
        Runnable immediateSync;
        Runnable delayedSync;
        int lastWidth;
        int lastHeight;
        int lastRevision = -1;
        Bitmap lastBitmap;
        boolean darkKeyboard = true;
        boolean lastDarkKeyboard = true;
        long lastThemeSampleMs;
    }
}
