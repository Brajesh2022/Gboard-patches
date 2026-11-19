package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Contributes the Keyboard Notes Access Point into Gboard's 4-dot toolbar menu
 * so users can drag it onto the top toolbar.
 */
public final class GboardKeyboardNotesAccessPointContribution {
    public static final GboardKeyboardNotesAccessPointContribution INSTANCE =
            new GboardKeyboardNotesAccessPointContribution();
    public static final String ACCESS_POINT_TOKEN = "gboard_patches_keyboard_notes";
    public static final String ICON_DRAWABLE_NAME = "ic_gboard_notes";

    private static volatile Handles handles;

    private GboardKeyboardNotesAccessPointContribution() {
    }

    public Object extendOrderCatalog(Context context, Object original) {
        try {
            if (!(original instanceof Collection<?> stock) || context == null) {
                return original;
            }
            GboardKeyboardNotesSettings.Snapshot settings =
                    GboardKeyboardNotesSettings.snapshot(context);
            if (!settings.enabled) {
                return original;
            }
            prepare(context.getClassLoader());
            List<String> result = new ArrayList<String>();
            for (Object value : stock) {
                if (value instanceof String token && !result.contains(token)) {
                    result.add(token);
                }
            }
            if (!result.contains(ACCESS_POINT_TOKEN)) {
                result.add(ACCESS_POINT_TOKEN);
            }
            Class<?> catalog = Class.forName("wpa", false, original.getClass().getClassLoader());
            Method copy = catalog.getDeclaredMethod("n", Collection.class);
            copy.setAccessible(true);
            return copy.invoke(null, result);
        } catch (Throwable ignored) {
            return original;
        }
    }

    public void register(Object controller, Context context) throws Throwable {
        if (controller == null || context == null) {
            return;
        }
        GboardKeyboardNotesSettings.Snapshot settings =
                GboardKeyboardNotesSettings.snapshot(context);
        if (!settings.enabled) {
            return;
        }
        prepare(controller.getClass().getClassLoader());
        int iconId = context.getResources().getIdentifier(
                ICON_DRAWABLE_NAME, "drawable", context.getPackageName());
        if (iconId == 0) {
            return;
        }
        handles.register(
                controller,
                ACCESS_POINT_TOKEN,
                iconId,
                "Notes",
                GboardKeyboardNotesRuntime::onAccessPointClicked);
    }

    private static synchronized void prepare(ClassLoader loader)
            throws ReflectiveOperationException {
        if (handles == null || handles.loader != loader) {
            handles = new Handles(loader);
        }
    }

    private static final class Handles {
        final ClassLoader loader;
        final Method factory;
        final Method token;
        final Method icon;
        final Method runnable;
        final Method build;
        final Method register;
        final Field title;

        Handles(ClassLoader loader) throws ReflectiveOperationException {
            this.loader = loader;
            Class<?> descriptor = Class.forName("mtr", false, loader);
            Class<?> builder = Class.forName("mtm", false, loader);
            Class<?> controller = Class.forName("mwv", false, loader);
            factory = method(descriptor, "c", builder, true);
            token = method(builder, "l", void.class, false, String.class);
            icon = method(builder, "i", void.class, false, int.class);
            runnable = method(builder, "q", void.class, false, Runnable.class);
            build = method(builder, "a", descriptor, false);
            register = method(controller, "g", void.class, false, descriptor, boolean.class);
            title = field(builder, "d");
        }

        void register(Object controller, String accessPointToken, int iconId,
                String label, Runnable callback) throws ReflectiveOperationException {
            Object builder = factory.invoke(null);
            token.invoke(builder, accessPointToken);
            icon.invoke(builder, iconId);
            title.set(builder, label);
            runnable.invoke(builder, callback);
            register.invoke(controller, build.invoke(builder), false);
        }

        private static Field field(Class<?> owner, String name)
                throws ReflectiveOperationException {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) {
                throw new NoSuchFieldException(name);
            }
            field.setAccessible(true);
            return field;
        }

        private static Method method(Class<?> owner, String name, Class<?> result,
                boolean isStatic, Class<?>... args) throws ReflectiveOperationException {
            Method method = owner.getDeclaredMethod(name, args);
            if (method.getReturnType() != result
                    || Modifier.isStatic(method.getModifiers()) != isStatic) {
                throw new NoSuchMethodException(name);
            }
            method.setAccessible(true);
            return method;
        }
    }
}
