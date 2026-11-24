package dev.jason.gboardpatches.extension.commactrl;

import android.content.Context;
import android.util.TypedValue;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Verified Gboard 18.5.4 reflection bridge for Comma Ctrl Key:
 * reuses the exact SoftKeyView / SoftKeyDef / ActionDef / Event contract verified by
 * LongPressQuickActions and LongPressEmoji without adding any new Gboard bindings.
 */
final class GboardCommaCtrlReflectionHandles {
    static final int PRIMARY_LABEL_VIEW_ID = 0x7f0b05f5;
    static final String CTRL_POPUP_LABEL = "CTRL";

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
    private static final String EVENT_CLASS = "ohe";

    private final Field softKeyMetadataField;
    private final Method exactActionLookupMethod;
    private final Field actionEntriesField;
    private final Field popupLayoutField;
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

    private final Field eventActionTypeField;
    private final Field eventEntriesField;
    private final Field eventMetadataField;

    private final Object pressActionType;
    private final Object longPressActionType;

    private volatile Object observedSingleTextLongPressTemplate;
    private volatile Object observedMultiTextLongPressTemplate;
    private volatile int observedTextPopupLayoutResId;

    GboardCommaCtrlReflectionHandles(ClassLoader classLoader) throws Throwable {
        Class<?> softKeyViewClass = resolve(classLoader, SOFT_KEY_VIEW_CLASS);
        Class<?> softKeyDefClass = resolve(classLoader, SOFT_KEY_DEF_CLASS);
        Class<?> actionDefClass = resolve(classLoader, ACTION_DEF_CLASS);
        Class<?> actionTypeClass = resolve(classLoader, ACTION_TYPE_CLASS);
        actionEntryClass = resolve(classLoader, ACTION_ENTRY_CLASS);
        Class<?> actionBuilderClass = resolve(classLoader, ACTION_BUILDER_CLASS);
        Class<?> metadataBuilderClass = resolve(classLoader, METADATA_BUILDER_CLASS);
        Class<?> intentionClass = resolve(classLoader, INTENTION_CLASS);
        Class<?> eventClass = resolve(classLoader, EVENT_CLASS);

        softKeyMetadataField = softKeyViewClass.getDeclaredField("e");
        exactActionLookupMethod = softKeyDefClass.getDeclaredMethod("g", actionTypeClass);

        actionEntriesField = actionDefClass.getDeclaredField("f");
        popupLayoutField = actionDefClass.getDeclaredField("i");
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

        eventActionTypeField = eventClass.getDeclaredField("a");
        eventEntriesField = eventClass.getDeclaredField("b");
        eventMetadataField = eventClass.getDeclaredField("c");

        setAccessible(
                softKeyMetadataField,
                exactActionLookupMethod,
                actionEntriesField,
                popupLayoutField,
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
                eventActionTypeField,
                eventEntriesField,
                eventMetadataField);

        pressActionType = enumValue(actionTypeClass, "PRESS");
        longPressActionType = enumValue(actionTypeClass, "LONG_PRESS");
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

    int extractPressCode(Object metadata) throws Throwable {
        Object pressAction = findExactAction(metadata, pressActionType);
        Object[] entries = extractEntries(pressAction);
        if (entries.length == 0 || entries[0] == null) {
            return 0;
        }
        return entryKeycodeField.getInt(entries[0]);
    }

    boolean isCommaMetadata(Object metadata) throws Throwable {
        if (metadata == null) {
            return false;
        }
        String pressText = extractPressText(metadata);
        if (",".equals(pressText)) {
            return true;
        }
        return pressText == null && extractPressCode(metadata) == ',';
    }

    boolean hasCtrlLongPressAction(Object metadata, int ctrlKeycode, String ctrlMarker)
            throws Throwable {
        Object longPress = findExactAction(metadata, longPressActionType);
        Object[] entries = extractEntries(longPress);
        if (entries.length != 1 || entries[0] == null) {
            return false;
        }
        int code = entryKeycodeField.getInt(entries[0]);
        Object payload = entryPayloadField.get(entries[0]);
        return code == ctrlKeycode && ctrlMarker.equals(payload);
    }

    void observeTextLongPressTemplate(Object metadata) throws Throwable {
        if (observedSingleTextLongPressTemplate != null || metadata == null) {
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
        Object[] entries = extractEntries(longPress);
        if (entries.length == 0 || entries[0] == null) {
            return;
        }
        Object firstPayload = entryPayloadField.get(entries[0]);
        int[] icons = popupIcons(longPress);
        boolean firstIsIcon = icons.length > 0 && icons[0] != 0;
        if (firstPayload instanceof CharSequence && !firstPayload.toString().isBlank()
                && !firstIsIcon) {
            if (entries.length == 1) {
                observedSingleTextLongPressTemplate = longPress;
                observedTextPopupLayoutResId = popupLayout;
            } else if (observedMultiTextLongPressTemplate == null) {
                observedMultiTextLongPressTemplate = longPress;
                if (observedTextPopupLayoutResId == 0) {
                    observedTextPopupLayoutResId = popupLayout;
                }
            }
        }
    }

    /**
     * Replaces all existing LONG_PRESS items on the comma key (emoji, settings, one-handed)
     * with a single clean {@code CTRL} text popup item.
     */
    Object replaceLongPressWithCtrl(
            Context context, Object metadata, int ctrlKeycode, String ctrlMarker)
            throws Throwable {
        if (metadata == null) {
            return null;
        }
        if (hasCtrlLongPressAction(metadata, ctrlKeycode, ctrlMarker)) {
            return metadata;
        }

        Object actionBuilder = actionBuilderConstructor.newInstance();
        Object existingLongPress = findExactAction(metadata, longPressActionType);
        Object template = observedSingleTextLongPressTemplate != null
                ? observedSingleTextLongPressTemplate
                : observedMultiTextLongPressTemplate;

        if (template != null) {
            copyActionMethod.invoke(actionBuilder, template);
            actionBuilderTypeField.set(actionBuilder, longPressActionType);
        } else if (existingLongPress != null) {
            copyActionMethod.invoke(actionBuilder, existingLongPress);
            actionBuilderTypeField.set(actionBuilder, longPressActionType);
            int textPopupLayout = resolveTextPopupLayoutResId(context);
            if (textPopupLayout != 0) {
                actionBuilderPopupLayoutField.setInt(actionBuilder, textPopupLayout);
            }
        } else {
            int resolvedLayout = resolveTextPopupLayoutResId(context);
            if (resolvedLayout == 0) {
                return null;
            }
            actionBuilderTypeField.set(actionBuilder, longPressActionType);
            actionBuilderPopupLayoutField.setInt(actionBuilder, resolvedLayout);
        }

        Object entries = Array.newInstance(actionEntryClass, 1);
        Array.set(entries, 0, entryConstructor.newInstance(
                ctrlKeycode, null, ctrlMarker, Integer.MAX_VALUE));
        setActionEntriesMethod.invoke(actionBuilder, entries);
        setPopupLabelsMethod.invoke(actionBuilder, (Object) new String[] {CTRL_POPUP_LABEL});
        actionBuilderIconsField.set(actionBuilder, new int[] {0});

        Object patchedAction = buildActionMethod.invoke(actionBuilder);
        if (patchedAction == null) {
            return null;
        }
        Object metadataBuilder = metadataBuilderConstructor.newInstance();
        copyMetadataMethod.invoke(metadataBuilder, metadata);
        putActionMethod.invoke(metadataBuilder, patchedAction);
        return buildMetadataMethod.invoke(metadataBuilder);
    }

    String extractEventActionTypeName(Object event) throws IllegalAccessException {
        Object actionType = event == null ? null : eventActionTypeField.get(event);
        return actionType instanceof Enum<?> ? ((Enum<?>) actionType).name() : null;
    }

    Object extractEventMetadata(Object event) throws IllegalAccessException {
        return event == null ? null : eventMetadataField.get(event);
    }

    int extractSelectedEventCode(Object event) throws IllegalAccessException {
        Object value = event == null ? null : eventEntriesField.get(event);
        if (!(value instanceof Object[] entries) || entries.length == 0 || entries[0] == null) {
            return 0;
        }
        return entryKeycodeField.getInt(entries[0]);
    }

    Object extractSelectedEventPayload(Object event) throws IllegalAccessException {
        Object value = event == null ? null : eventEntriesField.get(event);
        if (!(value instanceof Object[] entries) || entries.length == 0 || entries[0] == null) {
            return null;
        }
        return entryPayloadField.get(entries[0]);
    }

    private int resolveTextPopupLayoutResId(Context context) {
        if (observedTextPopupLayoutResId != 0) {
            return observedTextPopupLayoutResId;
        }
        int textAttr = resolveThemeAttrResourceId(context, TEXT_POPUP_LAYOUT_ATTR_ID);
        if (textAttr != 0) {
            return textAttr;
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

    private Object findExactAction(Object metadata, Object actionType) throws Throwable {
        if (metadata == null || actionType == null) {
            return null;
        }
        return exactActionLookupMethod.invoke(metadata, actionType);
    }

    private Object[] extractEntries(Object action) throws IllegalAccessException {
        Object value = action == null ? null : actionEntriesField.get(action);
        return value instanceof List<?> entries ? entries.toArray() : new Object[0];
    }

    private int[] popupIcons(Object action) throws IllegalAccessException {
        Object value = action == null ? null : popupIconsField.get(action);
        return value instanceof int[] icons ? icons : new int[0];
    }

    private static Class<?> resolve(ClassLoader classLoader, String name)
            throws ClassNotFoundException {
        return Class.forName(name, false, classLoader);
    }

    private static Object enumValue(Class<?> enumClass, String constantName) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants != null) {
            for (Object constant : constants) {
                if (constant instanceof Enum<?> e && constantName.equals(e.name())) {
                    return constant;
                }
            }
        }
        throw new IllegalStateException("Missing enum " + enumClass.getName() + "." + constantName);
    }

    private static void setAccessible(java.lang.reflect.AccessibleObject... members) {
        for (java.lang.reflect.AccessibleObject member : members) {
            member.setAccessible(true);
        }
    }
}
