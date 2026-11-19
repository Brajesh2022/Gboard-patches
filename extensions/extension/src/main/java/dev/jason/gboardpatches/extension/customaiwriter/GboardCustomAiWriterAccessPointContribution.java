package dev.jason.gboardpatches.extension.customaiwriter;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Contributes the collective AI Writer Access Point plus any per-prompt draggable buttons
 * into Gboard's Access Points menu (users drag whichever ones they want onto the top bar).
 */
public final class GboardCustomAiWriterAccessPointContribution {
    public static final GboardCustomAiWriterAccessPointContribution INSTANCE =
            new GboardCustomAiWriterAccessPointContribution();
    public static final String COLLECTIVE_TOKEN = "gboard_patches_custom_ai_menu";
    public static final String VOCABULARY_TOKEN = "gboard_patches_ai_vocabulary";

    private static volatile Handles handles;

    private GboardCustomAiWriterAccessPointContribution() {
    }

    public Object extendOrderCatalog(Context context, Object original) {
        try {
            if (!(original instanceof Collection<?> stock) || context == null) {
                return original;
            }
            GboardCustomAiWriterSettings.Snapshot settings =
                    GboardCustomAiWriterSettings.snapshot(context);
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
            if (settings.showCollectiveButton && !result.contains(COLLECTIVE_TOKEN)) {
                result.add(COLLECTIVE_TOKEN);
            }
            if (settings.showVocabularyButton && !result.contains(VOCABULARY_TOKEN)) {
                result.add(VOCABULARY_TOKEN);
            }
            for (CustomAiPrompt prompt : settings.toolbarMenuPrompts()) {
                String token = prompt.accessPointToken();
                if (!result.contains(token)) {
                    result.add(token);
                }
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
        GboardCustomAiWriterSettings.Snapshot settings =
                GboardCustomAiWriterSettings.snapshot(context);
        if (!settings.enabled) {
            return;
        }
        prepare(controller.getClass().getClassLoader());
        Handles binding = handles;
        if (settings.showCollectiveButton) {
            int sparkleId = CustomAiIconCatalog.resolveDrawableId(
                    context, CustomAiIconCatalog.ICON_SPARKLE);
            if (sparkleId != 0) {
                binding.register(
                        controller,
                        COLLECTIVE_TOKEN,
                        sparkleId,
                        "AI Writer",
                        GboardCustomAiWriterRuntime::onCollectiveButtonClicked);
            }
        }
        if (settings.showVocabularyButton) {
            int vocabId = CustomAiIconCatalog.resolveDrawableId(
                    context, CustomAiIconCatalog.ICON_VOCABULARY);
            if (vocabId != 0) {
                binding.register(
                        controller,
                        VOCABULARY_TOKEN,
                        vocabId,
                        "Vocabulary",
                        GboardCustomAiWriterRuntime::onVocabularyButtonClicked);
            }
        }
        for (CustomAiPrompt prompt : settings.toolbarMenuPrompts()) {
            int iconId = CustomAiIconCatalog.resolveDrawableId(context, prompt.iconKey);
            if (iconId == 0) {
                continue;
            }
            final String promptId = prompt.id;
            binding.register(
                    controller,
                    prompt.accessPointToken(),
                    iconId,
                    prompt.name,
                    () -> GboardCustomAiWriterRuntime.onPromptButtonClicked(promptId));
        }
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
