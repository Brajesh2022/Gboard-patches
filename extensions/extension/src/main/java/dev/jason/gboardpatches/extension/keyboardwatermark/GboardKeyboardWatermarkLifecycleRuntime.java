package dev.jason.gboardpatches.extension.keyboardwatermark;

/** Thin bytecode lifecycle adapter for Gboard IME Window hooks. */
public final class GboardKeyboardWatermarkLifecycleRuntime {
    private GboardKeyboardWatermarkLifecycleRuntime() {
    }

    public static void onWindowShown(Object receiver) {
        try {
            GboardKeyboardWatermarkRuntime.onWindowShown(receiver);
        } catch (Throwable ignored) {
            // Never disrupt showing the IME.
        }
    }

    public static void onStartInputView(Object receiver) {
        try {
            GboardKeyboardWatermarkRuntime.onStartInputView(receiver);
        } catch (Throwable ignored) {
            // Never disrupt starting the input view.
        }
    }

    public static void onFinishInputView(Object receiver) {
        try {
            GboardKeyboardWatermarkRuntime.onFinishInputView(receiver);
        } catch (Throwable ignored) {
            // Never disrupt finishing the input view.
        }
    }

    public static void onWindowHidden(Object receiver) {
        try {
            GboardKeyboardWatermarkRuntime.onWindowHidden(receiver);
        } catch (Throwable ignored) {
            // Never disrupt hiding the IME.
        }
    }
}
