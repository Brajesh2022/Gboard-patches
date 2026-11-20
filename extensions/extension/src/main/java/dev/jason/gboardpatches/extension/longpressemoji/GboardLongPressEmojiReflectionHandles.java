package dev.jason.gboardpatches.extension.longpressemoji;

import android.content.Context;
import android.util.TypedValue;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Verified Gboard 18.5.4 reflection bridge for SoftKeyView, SoftKeyDef, ActionDef, and
 * PointerTracker — reuses the exact obfuscated contract verified by LongPressQuickActions and
 * TopRowSwipe without introducing any new Gboard bindings.
 */
final class GboardLongPressEmojiReflectionHandles {
    static final int PRIMARY_LABEL_VIEW_ID = 0x7f0b05f5;
    static final int PLAIN_TEXT_KEYCODE = -0x2719;
    private static final int TEXT_POPUP_LAYOUT_ATTR_ID = 0x7f04027f;
    private static final int SINGLE_POPUP_LAYOUT_ATTR_ID = 0x7f040271;

    private static final String SOFT_KEY_VIEW_CLASS =
            "com.google.android.libraries.inputmethod.widgets.SoftKeyView";
    private static final String SOFT_KEY_DEF_CLASS =
            "com.google.android.libraries.inputmethod.metadata.SoftKeyDef";
    private static final String ACTION_DEF_CLASS =
            "com.google.android.libraries.inputmethod.metadata.ActionDef";
    private static final String ACTION_TYPE_CLASS = "qae";
    private static final String ACTION_ENTRY_CLASS = "qbc";
    private static final String ACTION_BUILDER_CLASS = "qaf";
    private static final String METADATA_BUILDER_CLASS = "qcv";
    private static final String INTENTION_CLASS = "qbb";
    private static final String POINTER_TRACKER_CLASS = "qin";

    private final Field softKeyMetadataField;
    private final Method exactActionLookupMethod;
    private final Field actionEntriesField;
    private final Field popupLayoutField;
    private final Field popupLabelsField;
    private final Field popupIconsField;
    private final Field entryKeycodeField;
    private final Field entryPayloadField;
    private final Constructor<?> entryConstructor;
    private final Class<?> actionEntryClass;

    private final Constructor<?> actionBuilderConstructor;
    private final Field actionBuilderTypeField;
    private final Field actionBuilderIconsField;
    private final Field actionBuilderPopupLayoutField;
    private final Method setActionEntriesMethod;
    private final Method setPopupLabelsMethod;
    private final Method copyActionMethod;
    private final Method buildActionMethod;

    private final Constructor<?> metadataBuilderConstructor;
    private final Method copyMetadataMethod;
    private final Method putActionMethod;
    private final Method buildMetadataMethod;

    private final Method scheduleLongPressMethod;

    private final Object pressActionType;
    private final Object longPressActionType;
    private final Object commitIntention;

    private volatile Object observedTextLongPressTemplate;
    private volatile int observedPopupLayoutResId;

    GboardLongPressEmojiReflectionHandles(ClassLoader classLoader) throws Throwable {
        Class<?> softKeyViewClass = resolve(classLoader, SOFT_KEY_VIEW_CLASS);
        Class<?> softKeyDefClass = resolve(classLoader, SOFT_KEY_DEF_CLASS);
        Class<?> actionDefClass = resolve(classLoader, ACTION_DEF_CLASS);
        Class<?> actionTypeClass = resolve(classLoader, ACTION_TYPE_CLASS);
        actionEntryClass = resolve(classLoader, ACTION_ENTRY_CLASS);
        Class<?> actionBuilderClass = resolve(classLoader, ACTION_BUILDER_CLASS);
        Class<?> metadataBuilderClass = resolve(classLoader, METADATA_BUILDER_CLASS);
        Class<?> intentionClass = resolve(classLoader, INTENTION_CLASS);
        Class<?> pointerTrackerClass = resolve(classLoader, POINTER_TRACKER_CLASS);

        softKeyMetadataField = softKeyViewClass.getDeclaredField("e");
        exactActionLookupMethod = softKeyDefClass.getDeclaredMethod("g", actionTypeClass);

        actionEntriesField = actionDefClass.getDeclaredField("f");
        popupLayoutField = actionDefClass.getDeclaredField("i");
        popupLabelsField = actionDefClass.getDeclaredField("p");
        popupIconsField = actionDefClass.getDeclaredField("q");

        entryKeycodeField = actionEntryClass.getDeclaredField("c");
        entryPayloadField = actionEntryClass.getDeclaredField("e");
        entryConstructor = actionEntryClass.getDeclaredConstructor(
                int.class, intentionClass, Object.class, int.class);

        actionBuilderConstructor = actionBuilderClass.getDeclaredConstructor();
        actionBuilderTypeField = actionBuilderClass.getDeclaredField("a");
        actionBuilderIconsField = actionBuilderClass.getDeclaredField("d");
        actionBuilderPopupLayoutField = actionBuilderClass.getDeclaredField("g");
        setActionEntriesMethod = actionBuilderClass.getDeclaredMethod("n",
                Array.newInstance(actionEntryClass, 0).getClass());
        setPopupLabelsMethod = actionBuilderClass.getDeclaredMethod("t", String[].class);
        copyActionMethod = actionBuilderClass.getDeclaredMethod("i", actionDefClass);
        buildActionMethod = actionBuilderClass.getDeclaredMethod("c");

        metadataBuilderConstructor = metadataBuilderClass.getDeclaredConstructor();
        copyMetadataMethod = metadataBuilderClass.getDeclaredMethod("k", softKeyDefClass);
        putActionMethod = metadataBuilderClass.getDeclaredMethod("t", actionDefClass);
        buildMetadataMethod = metadataBuilderClass.getDeclaredMethod("b");

        scheduleLongPressMethod = pointerTrackerClass.getDeclaredMethod("y");

        setAccessible(
                softKeyMetadataField,
                exactActionLookupMethod,
                actionEntriesField,
                popupLayoutField,
                popupLabelsField,
                popupIconsField,
                entryKeycodeField,
                entryPayloadField,
                entryConstructor,
                actionBuilderConstructor,
                actionBuilderTypeField,
                actionBuilderIconsField,
                actionBuilderPopupLayoutField,
                setActionEntriesMethod,
                setPopupLabelsMethod,
                copyActionMethod,
                buildActionMethod,
                metadataBuilderConstructor,
                copyMetadataMethod,
                putActionMethod,
                buildMetadataMethod,
                scheduleLongPressMethod);

        pressActionType = enumValue(actionTypeClass, "PRESS");
        longPressActionType = enumValue(actionTypeClass, "LONG_PRESS");
        commitIntention = enumValue(intentionClass, "COMMIT");
    }

    Object extractSoftKeyMetadata(Object softKeyView) throws IllegalAccessException {
        return softKeyView == null ? null : softKeyMetadataField.get(softKeyView);
    }

    String extractPressText(Object metadata) throws Throwable {
        Object pressAction = findExactAction(metadata, pressActionType);
        Object[] entries = extractEntries(pressAction);
        if (entries.length == 0 || entries[0] == null) {
            return null;
        }
        Object payload = entryPayloadField.get(entries[0]);
        return payload instanceof CharSequence ? payload.toString() : null;
    }

    String extractFirstLongPressPayload(Object metadata) throws Throwable {
        Object longPressAction = findExactAction(metadata, longPressActionType);
        Object[] entries = extractEntries(longPressAction);
        if (entries.length == 0 || entries[0] == null) {
            return null;
        }
        Object payload = entryPayloadField.get(entries[0]);
        return payload instanceof CharSequence ? payload.toString() : null;
    }

    /**
     * Captures a genuine stock text LONG_PRESS ActionDef (e.g., from q/w/e/a/s) so keys without
     * stock accents (d, f, g, h, j, k, v, b, m) clone Gboard's real text popup layout & flags.
     */
    void observeTextLongPressTemplate(Object metadata) throws Throwable {
        if (observedTextLongPressTemplate != null || metadata == null) {
            return;
        }
        Object longPress = findExactAction(metadata, longPressActionType);
        if (longPress == null) {
            return;
        }
        int popupLayout = popupLayoutField.getInt(longPress);
        if (popupLayout == 0) {
            return;
        }
        if (observedPopupLayoutResId == 0) {
            observedPopupLayoutResId = popupLayout;
        }
        Object[] entries = extractEntries(longPress);
        if (entries.length == 0 || entries[0] == null) {
            return;
        }
        Object firstPayload = entryPayloadField.get(entries[0]);
        int[] icons = popupIcons(longPress);
        boolean firstIsIcon = icons.length > 0 && icons[0] != 0;
        if (firstPayload instanceof CharSequence && !firstPayload.toString().isBlank()
                && !firstIsIcon) {
            observedTextLongPressTemplate = longPress;
            observedPopupLayoutResId = popupLayout;
        }
    }

    Object prependLongPressEmoji(Context context, Object metadata, String emoji) throws Throwable {
        if (metadata == null || emoji == null || emoji.isEmpty()) {
            return null;
        }
        Object existingAction = findExactAction(metadata, longPressActionType);
        Object[] existingEntries = extractEntries(existingAction);

        // Idempotency guard: if index 0 already commits this emoji, keep metadata as-is.
        if (existingEntries.length > 0 && existingEntries[0] != null) {
            Object existingFirstPayload = entryPayloadField.get(existingEntries[0]);
            if (existingFirstPayload instanceof CharSequence
                    && emoji.equals(existingFirstPayload.toString())) {
                return metadata;
            }
        }

        Object actionBuilder = actionBuilderConstructor.newInstance();
        Object emojiEntry = entryConstructor.newInstance(
                PLAIN_TEXT_KEYCODE, commitIntention, emoji, Integer.MAX_VALUE);

        if (existingAction != null && existingEntries.length > 0) {
            copyActionMethod.invoke(actionBuilder, existingAction);

            int newCount = existingEntries.length + 1;
            Object updatedEntries = Array.newInstance(actionEntryClass, newCount);
            Array.set(updatedEntries, 0, emojiEntry);
            System.arraycopy(existingEntries, 0, updatedEntries, 1, existingEntries.length);
            setActionEntriesMethod.invoke(actionBuilder, updatedEntries);

            String[] existingLabels = popupLabels(existingAction);
            String[] updatedLabels = buildPrependedLabels(emoji, existingLabels, existingEntries);
            setPopupLabelsMethod.invoke(actionBuilder, (Object) updatedLabels);

            int[] existingIcons = popupIcons(existingAction);
            if (existingIcons.length > 0) {
                int[] updatedIcons = buildPrependedIcons(existingIcons, existingEntries.length);
                actionBuilderIconsField.set(actionBuilder, updatedIcons);
            }
        } else {
            Object template = observedTextLongPressTemplate;
            if (template != null) {
                copyActionMethod.invoke(actionBuilder, template);
                actionBuilderTypeField.set(actionBuilder, longPressActionType);
            } else {
                int resolvedPopupLayout = resolvePopupLayoutResId(context);
                if (resolvedPopupLayout == 0) {
                    return null;
                }
                actionBuilderTypeField.set(actionBuilder, longPressActionType);
                actionBuilderPopupLayoutField.setInt(actionBuilder, resolvedPopupLayout);
            }

            Object singleEntry = Array.newInstance(actionEntryClass, 1);
            Array.set(singleEntry, 0, emojiEntry);
            setActionEntriesMethod.invoke(actionBuilder, singleEntry);
            setPopupLabelsMethod.invoke(actionBuilder, (Object) new String[]{emoji});
            actionBuilderIconsField.set(actionBuilder, new int[]{0});
        }

        Object patchedAction = buildActionMethod.invoke(actionBuilder);
        if (patchedAction == null) {
            return null;
        }
        Object metadataBuilder = metadataBuilderConstructor.newInstance();
        copyMetadataMethod.invoke(metadataBuilder, metadata);
        putActionMethod.invoke(metadataBuilder, patchedAction);
        return buildMetadataMethod.invoke(metadataBuilder);
    }

    private int resolvePopupLayoutResId(Context context) {
        int observed = observedPopupLayoutResId;
        if (observed != 0) {
            return observed;
        }
        int resolved = resolveThemeAttrResourceId(context, TEXT_POPUP_LAYOUT_ATTR_ID);
        if (resolved != 0) {
            return resolved;
        }
        return resolveThemeAttrResourceId(context, SINGLE_POPUP_LAYOUT_ATTR_ID);
    }

    private static int resolveThemeAttrResourceId(Context context, int attrId) {
        if (context == null || context.getTheme() == null) {
            return 0;
        }
        TypedValue typedValue = new TypedValue();
        boolean resolved = context.getTheme().resolveAttribute(attrId, typedValue, true);
        return resolved && typedValue.resourceId != 0 && typedValue.resourceId != attrId
                ? typedValue.resourceId
                : 0;
    }

    void scheduleLongPress(Object pointerTracker) throws Throwable {
        if (pointerTracker != null) {
            scheduleLongPressMethod.invoke(pointerTracker);
        }
    }

    static String[] prependLabelsForTest(String emoji, String[] existingLabels,
            String[] existingPayloads) {
        int existingCount = existingPayloads == null ? 0 : existingPayloads.length;
        String[] result = new String[existingCount + 1];
        result[0] = emoji;
        for (int i = 0; i < existingCount; i++) {
            String label = null;
            if (existingLabels != null) {
                if (i < existingLabels.length) {
                    label = existingLabels[i];
                } else if (existingLabels.length == 1 && existingCount > 1) {
                    label = existingLabels[0];
                }
            }
            if ((label == null || label.isEmpty()) && existingPayloads != null
                    && i < existingPayloads.length) {
                label = existingPayloads[i];
            }
            result[i + 1] = label;
        }
        return result;
    }

    static int[] buildPrependedIcons(int[] existingIcons, int existingCount) {
        int[] result = new int[existingCount + 1];
        result[0] = 0;
        if (existingIcons != null && existingIcons.length == 1 && existingCount > 1) {
            for (int i = 0; i < existingCount; i++) {
                result[i + 1] = existingIcons[0];
            }
        } else if (existingIcons != null) {
            int copyLen = Math.min(existingIcons.length, existingCount);
            System.arraycopy(existingIcons, 0, result, 1, copyLen);
        }
        return result;
    }

    private String[] buildPrependedLabels(String emoji, String[] existingLabels,
            Object[] existingEntries) throws IllegalAccessException {
        String[] payloads = new String[existingEntries.length];
        for (int i = 0; i < existingEntries.length; i++) {
            Object entry = existingEntries[i];
            if (entry != null) {
                Object payload = entryPayloadField.get(entry);
                if (payload instanceof CharSequence) {
                    payloads[i] = payload.toString();
                }
            }
        }
        return prependLabelsForTest(emoji, existingLabels, payloads);
    }

    private Object findExactAction(Object metadata, Object actionType) throws Throwable {
        if (metadata == null || actionType == null) {
            return null;
        }
        return exactActionLookupMethod.invoke(metadata, actionType);
    }

    private Object[] extractEntries(Object action) throws IllegalAccessException {
        Object value = action == null ? null : actionEntriesField.get(action);
        if (value instanceof List<?> entries) {
            return entries.toArray();
        }
        if (value instanceof Object[] array) {
            return array;
        }
        return new Object[0];
    }

    private String[] popupLabels(Object action) throws IllegalAccessException {
        Object value = action == null ? null : popupLabelsField.get(action);
        if (value instanceof List<?> labels) {
            String[] result = new String[labels.size()];
            for (int i = 0; i < labels.size(); i++) {
                Object item = labels.get(i);
                result[i] = item instanceof CharSequence ? item.toString() : null;
            }
            return result;
        }
        if (value instanceof String[] array) {
            return array;
        }
        return new String[0];
    }

    private int[] popupIcons(Object action) throws IllegalAccessException {
        Object value = action == null ? null : popupIconsField.get(action);
        return value instanceof int[] icons ? icons : new int[0];
    }

    private static Class<?> resolve(ClassLoader classLoader, String name)
            throws ClassNotFoundException {
        return Class.forName(name, false, classLoader);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object enumValue(Class<?> enumClass, String name) {
        return Enum.valueOf((Class<? extends Enum>) enumClass.asSubclass(Enum.class), name);
    }

    private static void setAccessible(Object... members) {
        for (Object member : members) {
            if (member instanceof Method method) {
                method.setAccessible(true);
            } else if (member instanceof Field field) {
                field.setAccessible(true);
            } else if (member instanceof Constructor<?> constructor) {
                constructor.setAccessible(true);
            }
        }
    }
}
