package dev.jason.gboardpatches.extension.commactrl;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.core.input.GboardEditorActions;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;

/**
 * Runtime controller for Comma Ctrl Key:
 * <ul>
 *   <li>Replaces comma's long-press popup options with a single {@code CTRL} action.</li>
 *   <li>Long-pressing comma arms one-shot {@code CTRL} mode and transforms the comma keycap into
 *       an active Material You {@code CTRL} pill.</li>
 *   <li>Pressing any letter/digit/symbol/editing key executes {@code Ctrl + <Key>} and immediately
 *       restores the comma key back to {@code ,}.</li>
 *   <li>Tapping the active {@code CTRL} key or closing the keyboard cancels {@code CTRL} mode.</li>
 * </ul>
 */
@SuppressWarnings("unused")
public final class GboardCommaCtrlRuntime {
    private static final String TAG = "GboardPatches";
    private static final String LOG_PREFIX = "[gboard-comma-ctrl] ";

    public static final int CTRL_TOGGLE_KEYCODE = -0x27f1;
    public static final String CTRL_TOGGLE_MARKER = "__bboard_comma_ctrl_toggle__";

    static final String CTRL_BADGE_TAG = "bboard:comma-ctrl-active-badge";
    static final String CTRL_HINT_TAG = "bboard:comma-ctrl-corner-hint";

    private static final String ACCESS_POINTS_BAR_ITEM_SOFT_KEY_VIEW =
            "com.google.android.libraries.inputmethod.accesspoint.widget"
                    + ".AccessPointsBarItemSoftKeyView";
    private static final String HEADER_ID_PREFIX = "key_pos_header_";

    private static final Map<ClassLoader, WeakReference<GboardCommaCtrlReflectionHandles>>
            HANDLES_BY_CLASS_LOADER = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, WeakReference<Object>> ORIGINAL_BY_PATCHED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Object> PATCHED_BY_ORIGINAL =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ViewGroup, Boolean> BOUND_COMMA_VIEWS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final AtomicBoolean CTRL_ARMED = new AtomicBoolean(false);
    private static final AtomicInteger ERROR_LOG_COUNT = new AtomicInteger(0);

    private GboardCommaCtrlRuntime() {
    }

    public static boolean isCtrlArmed() {
        return CTRL_ARMED.get();
    }

    /** SoftKey bind before_stock hook (#360). */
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
            GboardCommaCtrlReflectionHandles handles = reflectionHandles(classLoader);
            Object original = unwrapOriginal(metadata);
            handles.observeTextLongPressTemplate(original);

            if (isExcludedSoftKeyView(softKeyView)) {
                return metadata;
            }
            Context context = softKeyView.getContext();
            if (!isFeatureInstalled(context)) {
                return original;
            }
            GboardCommaCtrlSettings.Snapshot snapshot = GboardCommaCtrlSettings.snapshot(context);
            if (!snapshot.enabled) {
                return original;
            }
            if (!handles.isCommaMetadata(original)) {
                return original;
            }

            synchronized (PATCHED_BY_ORIGINAL) {
                Object cached = PATCHED_BY_ORIGINAL.get(original);
                if (cached != null) {
                    return cached;
                }
                Object patched = handles.replaceLongPressWithCtrl(
                        context, original, CTRL_TOGGLE_KEYCODE, CTRL_TOGGLE_MARKER);
                if (patched == null) {
                    return original;
                }
                if (patched != original) {
                    ORIGINAL_BY_PATCHED.put(patched, new WeakReference<>(original));
                }
                PATCHED_BY_ORIGINAL.put(original, patched);
                return patched;
            }
        } catch (Throwable throwable) {
            logError("patchIncomingSoftKeyMetadata failed", throwable);
            return incoming;
        }
    }

    /** SoftKey bind after_stock hook (#510). */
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
            GboardCommaCtrlReflectionHandles handles = reflectionHandles(classLoader);
            Object metadata = handles.extractSoftKeyMetadata(softKeyView);
            Context context = softKeyView.getContext();
            GboardCommaCtrlSettings.Snapshot snapshot = GboardCommaCtrlSettings.snapshot(context);

            boolean isPatchedComma = snapshot.enabled
                    && isFeatureInstalled(context)
                    && metadata != null
                    && handles.isCommaMetadata(metadata)
                    && handles.hasCtrlLongPressAction(
                    metadata, CTRL_TOGGLE_KEYCODE, CTRL_TOGGLE_MARKER);

            if (!isPatchedComma) {
                synchronized (BOUND_COMMA_VIEWS) {
                    BOUND_COMMA_VIEWS.remove(softKeyView);
                }
                clearVisuals(softKeyView);
                return;
            }

            synchronized (BOUND_COMMA_VIEWS) {
                BOUND_COMMA_VIEWS.put(softKeyView, Boolean.TRUE);
            }
            applyCommaVisualState(softKeyView, CTRL_ARMED.get(), snapshot.showHint);
        } catch (Throwable throwable) {
            logError("afterSoftKeyBound failed", throwable);
        }
    }

    /** Lifecycle hook: auto-disarms CTRL when the keyboard hides or finishes input. */
    public static void onWindowHidden(Object ignoredReceiver) {
        if (CTRL_ARMED.getAndSet(false)) {
            refreshAllBoundCommaViews(null);
        }
    }

    static void onSettingsChanged() {
        CTRL_ARMED.set(false);
        refreshAllBoundCommaViews(null);
    }

    /**
     * Delegated from {@code GboardLongPressQuickActionsRuntime.maybeHandleInputEvent}.
     * Returns {@code true} when an event is consumed by Comma Ctrl mode.
     */
    public static boolean maybeHandleInputEvent(InputMethodService service, Object event) {
        if (service == null || event == null) {
            return false;
        }
        try {
            if (!isFeatureInstalled(service)) {
                return false;
            }
            GboardCommaCtrlReflectionHandles handles =
                    reflectionHandles(service.getClass().getClassLoader());
            String actionType = handles.extractEventActionTypeName(event);
            int selectedCode = handles.extractSelectedEventCode(event);
            Object selectedPayload = handles.extractSelectedEventPayload(event);
            Object metadata = handles.extractEventMetadata(event);

            boolean isCtrlToggleEvent = selectedCode == CTRL_TOGGLE_KEYCODE
                    || CTRL_TOGGLE_MARKER.equals(selectedPayload);
            GboardCommaCtrlSettings.Snapshot snapshot = GboardCommaCtrlSettings.snapshot(service);

            if (isCtrlToggleEvent) {
                if (!snapshot.enabled) {
                    disarm(service);
                    return true;
                }
                if ("LONG_PRESS".equals(actionType) || "PRESS".equals(actionType)) {
                    boolean nowArmed = !CTRL_ARMED.get();
                    CTRL_ARMED.set(nowArmed);
                    if (nowArmed && snapshot.hapticFeedback) {
                        triggerHapticOnBoundComma();
                    }
                    refreshAllBoundCommaViews(snapshot);
                }
                return true;
            }

            if (!CTRL_ARMED.get()) {
                return false;
            }
            if (!snapshot.enabled) {
                disarm(service);
                return false;
            }

            // Let touch DOWN/UP pass through so Gboard touch state stays clean; act on PRESS.
            if ("DOWN".equals(actionType) || "UP".equals(actionType)) {
                return false;
            }
            if (!"PRESS".equals(actionType)) {
                // Any non-PRESS gesture (e.g., long-pressing another key) cancels armed CTRL.
                disarm(service);
                return false;
            }

            String payloadText = selectedPayload instanceof CharSequence
                    ? selectedPayload.toString() : null;
            String pressText = metadata == null ? null : handles.extractPressText(metadata);

            // Tapping the active CTRL (comma) key itself cancels CTRL mode cleanly.
            if (",".equals(payloadText) || ",".equals(pressText) || selectedCode == ',') {
                disarm(service);
                return true;
            }

            int androidKeyCode = resolveAndroidKeyCode(selectedCode, payloadText, pressText);
            if (androidKeyCode == 0) {
                // Keep CTRL armed across layout switches like Shift / ?123 so user can press
                // Ctrl + 1 or Ctrl + /, while letting non-text navigation keys pass cleanly.
                return false;
            }

            // Disarm immediately so comma snaps back to ',' before executing the chord.
            disarm(service);
            dispatchCtrlCombo(service, androidKeyCode);
            return true;
        } catch (Throwable throwable) {
            disarm(service);
            logError("maybeHandleInputEvent failed", throwable);
            return false;
        }
    }

    /** Maps a Gboard PRESS event's keycode/payload to a standard Android KeyEvent keycode. */
    static int resolveAndroidKeyCode(int selectedCode, String payloadText, String pressText) {
        String text = (payloadText != null && !payloadText.isEmpty()) ? payloadText : pressText;
        if (text != null && text.length() == 1) {
            int mapped = charToAndroidKeyCode(text.charAt(0));
            if (mapped != 0) {
                return mapped;
            }
        }
        switch (selectedCode) {
            case KeyEvent.KEYCODE_DEL:
            case KeyEvent.KEYCODE_FORWARD_DEL:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_TAB:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MOVE_HOME:
            case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                return selectedCode;
            default:
                break;
        }
        if (selectedCode >= 32 && selectedCode <= 126) {
            return charToAndroidKeyCode((char) selectedCode);
        }
        return 0;
    }

    static int charToAndroidKeyCode(char ch) {
        if (ch >= 'a' && ch <= 'z') {
            return KeyEvent.KEYCODE_A + (ch - 'a');
        }
        if (ch >= 'A' && ch <= 'Z') {
            return KeyEvent.KEYCODE_A + (ch - 'A');
        }
        if (ch >= '0' && ch <= '9') {
            return KeyEvent.KEYCODE_0 + (ch - '0');
        }
        switch (ch) {
            case ' ':
                return KeyEvent.KEYCODE_SPACE;
            case '\t':
                return KeyEvent.KEYCODE_TAB;
            case '\n':
                return KeyEvent.KEYCODE_ENTER;
            case '-':
                return KeyEvent.KEYCODE_MINUS;
            case '=':
                return KeyEvent.KEYCODE_EQUALS;
            case '[':
                return KeyEvent.KEYCODE_LEFT_BRACKET;
            case ']':
                return KeyEvent.KEYCODE_RIGHT_BRACKET;
            case '\\':
                return KeyEvent.KEYCODE_BACKSLASH;
            case ';':
                return KeyEvent.KEYCODE_SEMICOLON;
            case '\'':
                return KeyEvent.KEYCODE_APOSTROPHE;
            case '/':
                return KeyEvent.KEYCODE_SLASH;
            case '.':
                return KeyEvent.KEYCODE_PERIOD;
            case '`':
                return KeyEvent.KEYCODE_GRAVE;
            default:
                return 0;
        }
    }

    /**
     * Executes {@code Ctrl + keyCode} on the active editor:
     * <ul>
     *   <li>Raw / terminal editors ({@link InputType#TYPE_NULL}, e.g., Termux) always receive a
     *       genuine hardware Ctrl key chord.</li>
     *   <li>Normal Android editors use {@link GboardEditorActions} for A/C/X/V (with hardware
     *       chord fallback for WebViews/browsers) and hardware Ctrl chord for Z (Undo), Y (Redo),
     *       and every other key.</li>
     * </ul>
     */
    static boolean dispatchCtrlCombo(InputMethodService service, int keyCode) {
        if (service == null || keyCode == 0) {
            return false;
        }
        InputConnection connection = service.getCurrentInputConnection();
        if (connection == null) {
            return false;
        }
        EditorInfo info = service.getCurrentInputEditorInfo();
        boolean isRawTerminal = info != null
                && (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL;

        if (!isRawTerminal) {
            try {
                connection.finishComposingText();
            } catch (Throwable ignored) {
                // Best-effort flush before shortcut dispatch.
            }
            int contextAction = contextMenuActionForKeyCode(keyCode);
            if (contextAction != 0) {
                boolean handled = GboardEditorActions.perform(
                        service, contextAction, false,
                        () -> service.getCurrentInputConnection() == connection);
                if (handled) {
                    return true;
                }
            }
        }
        return sendControlChord(connection, keyCode, SystemClock.uptimeMillis());
    }

    static int contextMenuActionForKeyCode(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_A:
                return android.R.id.selectAll;
            case KeyEvent.KEYCODE_C:
                return android.R.id.copy;
            case KeyEvent.KEYCODE_X:
                return android.R.id.cut;
            case KeyEvent.KEYCODE_V:
                return android.R.id.paste;
            default:
                return 0;
        }
    }

    static boolean sendControlChord(InputConnection connection, int keyCode, long now) {
        if (connection == null || keyCode == 0) {
            return false;
        }
        int ctrlMeta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
        boolean ctrlDown = false;
        boolean keyDown = false;
        boolean keyUp = false;
        boolean ctrlUp = false;
        try {
            ctrlDown = true;
            boolean ok = connection.sendKeyEvent(new KeyEvent(
                    now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, 0));
            keyDown = true;
            ok &= connection.sendKeyEvent(new KeyEvent(
                    now, now, KeyEvent.ACTION_DOWN, keyCode, 0, ctrlMeta));
            ok &= connection.sendKeyEvent(new KeyEvent(
                    now, now, KeyEvent.ACTION_UP, keyCode, 0, ctrlMeta));
            keyUp = true;
            ok &= connection.sendKeyEvent(new KeyEvent(
                    now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0));
            ctrlUp = true;
            return ok;
        } finally {
            if (keyDown && !keyUp) {
                sendKeyBestEffort(connection, new KeyEvent(
                        now, now, KeyEvent.ACTION_UP, keyCode, 0, ctrlMeta));
            }
            if (ctrlDown && !ctrlUp) {
                sendKeyBestEffort(connection, new KeyEvent(
                        now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0));
            }
        }
    }

    private static void sendKeyBestEffort(InputConnection connection, KeyEvent event) {
        try {
            connection.sendKeyEvent(event);
        } catch (Throwable ignored) {
            // Modifier cleanup must never crash the IME.
        }
    }

    private static void disarm(Context context) {
        CTRL_ARMED.set(false);
        GboardCommaCtrlSettings.Snapshot snap = context == null
                ? null : GboardCommaCtrlSettings.snapshot(context);
        refreshAllBoundCommaViews(snap);
    }

    private static void refreshAllBoundCommaViews(GboardCommaCtrlSettings.Snapshot snapshot) {
        Runnable task = () -> {
            List<ViewGroup> views;
            synchronized (BOUND_COMMA_VIEWS) {
                views = new ArrayList<>(BOUND_COMMA_VIEWS.keySet());
            }
            boolean armed = CTRL_ARMED.get();
            for (ViewGroup view : views) {
                if (view == null) {
                    continue;
                }
                GboardCommaCtrlSettings.Snapshot effective = snapshot != null
                        ? snapshot : GboardCommaCtrlSettings.snapshot(view.getContext());
                if (!effective.enabled) {
                    clearVisuals(view);
                } else {
                    applyCommaVisualState(view, armed, effective.showHint);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            new Handler(Looper.getMainLooper()).post(task);
        }
    }

    private static void triggerHapticOnBoundComma() {
        List<ViewGroup> views;
        synchronized (BOUND_COMMA_VIEWS) {
            views = new ArrayList<>(BOUND_COMMA_VIEWS.keySet());
        }
        for (ViewGroup view : views) {
            if (view != null && view.isShown()) {
                try {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                } catch (Throwable ignored) {
                    // Haptics are optional.
                }
                return;
            }
        }
    }

    static void applyCommaVisualState(ViewGroup softKeyView, boolean armed, boolean showHint) {
        if (softKeyView == null) {
            return;
        }
        Context context = softKeyView.getContext();
        int sampledTextColor = samplePrimaryTextColor(softKeyView);
        boolean darkSurface = isDarkSurface(context, sampledTextColor);

        // Hide stock secondary hints/icons (like ellipsis/settings mini-icons) on patched comma,
        // and fade primary ',' label out while CTRL is armed.
        for (int i = 0; i < softKeyView.getChildCount(); i++) {
            View child = softKeyView.getChildAt(i);
            Object tag = child.getTag();
            if (CTRL_BADGE_TAG.equals(tag) || CTRL_HINT_TAG.equals(tag)) {
                continue;
            }
            if (child.getId() == GboardCommaCtrlReflectionHandles.PRIMARY_LABEL_VIEW_ID) {
                child.setAlpha(armed ? 0f : 1f);
            } else if (child instanceof TextView || child instanceof ImageView) {
                // Keep keycap backgrounds (plain Views) untouched; hide stock secondary icons/dots.
                String strTag = tag instanceof String ? (String) tag : "";
                if (!strTag.contains("keytop") && !strTag.contains("background")) {
                    child.setAlpha(0f);
                }
            }
        }

        TextView badge = ensureCtrlBadgeView(softKeyView);
        TextView hint = ensureCtrlHintView(softKeyView);

        if (armed) {
            int accentBg = resolveMaterialAccentColor(context, darkSurface);
            int accentInk = darkSurface ? 0xFF062E6F : Color.WHITE;
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(accentBg);
            pill.setCornerRadius(dp(context, 8f));
            badge.setBackground(pill);
            badge.setTextColor(accentInk);
            badge.setVisibility(View.VISIBLE);
            badge.bringToFront();
            hint.setVisibility(View.GONE);
        } else {
            badge.setVisibility(View.GONE);
            if (showHint) {
                int hintColor = sampledTextColor != 0
                        ? withAlpha(sampledTextColor, 155)
                        : (darkSurface ? 0x99E8EAED : 0x993C4043);
                hint.setTextColor(hintColor);
                hint.setVisibility(View.VISIBLE);
            } else {
                hint.setVisibility(View.GONE);
            }
        }
        softKeyView.invalidate();
    }

    static void clearVisuals(ViewGroup softKeyView) {
        if (softKeyView == null) {
            return;
        }
        for (int i = 0; i < softKeyView.getChildCount(); i++) {
            View child = softKeyView.getChildAt(i);
            Object tag = child.getTag();
            if (CTRL_BADGE_TAG.equals(tag) || CTRL_HINT_TAG.equals(tag)) {
                child.setVisibility(View.GONE);
            } else if (child instanceof TextView || child instanceof ImageView) {
                child.setAlpha(1f);
            }
        }
    }

    private static TextView ensureCtrlBadgeView(ViewGroup softKeyView) {
        View existing = findChildByTag(softKeyView, CTRL_BADGE_TAG);
        if (existing instanceof TextView tv) {
            return tv;
        }
        Context context = softKeyView.getContext();
        TextView badge = new TextView(context);
        badge.setTag(CTRL_BADGE_TAG);
        badge.setText(GboardCommaCtrlReflectionHandles.CTRL_POPUP_LABEL);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        badge.setLetterSpacing(0.04f);
        badge.setSingleLine(true);
        badge.setClickable(false);
        badge.setLongClickable(false);
        badge.setFocusable(false);
        badge.setFocusableInTouchMode(false);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        int marginH = Math.round(dp(context, 3f));
        int marginV = Math.round(dp(context, 5f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        lp.setMargins(marginH, marginV, marginH, marginV);
        softKeyView.addView(badge, lp);
        return badge;
    }

    private static TextView ensureCtrlHintView(ViewGroup softKeyView) {
        View existing = findChildByTag(softKeyView, CTRL_HINT_TAG);
        if (existing instanceof TextView tv) {
            return tv;
        }
        Context context = softKeyView.getContext();
        TextView hint = new TextView(context);
        hint.setTag(CTRL_HINT_TAG);
        hint.setText("Ctrl");
        hint.setTypeface(Typeface.DEFAULT_BOLD);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f);
        hint.setSingleLine(true);
        hint.setClickable(false);
        hint.setLongClickable(false);
        hint.setFocusable(false);
        hint.setFocusableInTouchMode(false);
        hint.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        lp.topMargin = Math.round(dp(context, 3f));
        lp.setMarginEnd(Math.round(dp(context, 4f)));
        softKeyView.addView(hint, lp);
        return hint;
    }

    private static View findChildByTag(ViewGroup parent, String tag) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (tag.equals(child.getTag())) {
                return child;
            }
        }
        return null;
    }

    private static int samplePrimaryTextColor(ViewGroup softKeyView) {
        View primary = softKeyView.findViewById(
                GboardCommaCtrlReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        if (primary instanceof TextView tv) {
            return tv.getCurrentTextColor();
        }
        return 0;
    }

    private static boolean isDarkSurface(Context context, int sampledKeyTextColor) {
        if (sampledKeyTextColor != 0) {
            float lum = (0.299f * Color.red(sampledKeyTextColor)
                    + 0.587f * Color.green(sampledKeyTextColor)
                    + 0.114f * Color.blue(sampledKeyTextColor)) / 255f;
            return lum >= 0.50f;
        }
        return context != null
                && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int resolveMaterialAccentColor(Context context, boolean darkSurface) {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return context.getColor(darkSurface
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Throwable ignored) {
                // Fall back to Material 3 baseline accent.
            }
        }
        return darkSurface ? 0xFFA8C7FA : 0xFF1B6EF3;
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    private static float dp(Context context, float dp) {
        if (context == null || context.getResources() == null) {
            return dp;
        }
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
    }

    private static boolean isFeatureInstalled(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_COMMA_CTRL_KEY);
    }

    private static boolean isExcludedSoftKeyView(View view) {
        if (view == null) {
            return true;
        }
        if (ACCESS_POINTS_BAR_ITEM_SOFT_KEY_VIEW.equals(view.getClass().getName())) {
            return true;
        }
        int id = view.getId();
        if (id != View.NO_ID && view.getResources() != null) {
            try {
                String entryName = view.getResources().getResourceEntryName(id);
                if (entryName != null && entryName.startsWith(HEADER_ID_PREFIX)) {
                    return true;
                }
            } catch (Throwable ignored) {
                // Non-resource ID.
            }
        }
        return false;
    }

    private static Object unwrapOriginal(Object metadata) {
        WeakReference<Object> ref = ORIGINAL_BY_PATCHED.get(metadata);
        Object original = ref == null ? null : ref.get();
        return original != null ? original : metadata;
    }

    private static GboardCommaCtrlReflectionHandles reflectionHandles(ClassLoader classLoader)
            throws Throwable {
        synchronized (HANDLES_BY_CLASS_LOADER) {
            WeakReference<GboardCommaCtrlReflectionHandles> ref =
                    HANDLES_BY_CLASS_LOADER.get(classLoader);
            GboardCommaCtrlReflectionHandles cached = ref == null ? null : ref.get();
            if (cached != null) {
                return cached;
            }
            GboardCommaCtrlReflectionHandles created =
                    new GboardCommaCtrlReflectionHandles(classLoader);
            HANDLES_BY_CLASS_LOADER.put(classLoader, new WeakReference<>(created));
            return created;
        }
    }

    /** Test hook to reset armed state cleanly between Robolectric tests. */
    static void resetStateForTest() {
        CTRL_ARMED.set(false);
        synchronized (BOUND_COMMA_VIEWS) {
            BOUND_COMMA_VIEWS.clear();
        }
    }

    static void setArmedForTest(boolean armed) {
        CTRL_ARMED.set(armed);
    }

    private static void logError(String message, Throwable throwable) {
        if (ERROR_LOG_COUNT.incrementAndGet() <= 20) {
            try {
                Log.w(TAG, LOG_PREFIX + message, throwable);
            } catch (Throwable ignored) {
                // Unit tests may run without Android logging.
            }
        }
    }
}
