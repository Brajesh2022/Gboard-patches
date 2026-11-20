package dev.jason.gboardpatches.patches.gboard.features.longpressemoji

import dev.jason.gboardpatches.patches.gboard.registry.gboardLongPressEmojiKeysPatch
import dev.jason.gboardpatches.patches.gboard.shared.GboardPointerOwnerFeature
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardLongPressEmojiPatchContractTest {
    @Test
    fun softKeyFeatureOrdersAfterQuickActionsAndBeforeEnglishQwerty() {
        val feature = GboardSoftKeyFamilyFeature.LONG_PRESS_EMOJI_KEYS
        assertEquals(350, feature.beforeOrder)
        assertEquals(500, feature.afterOrder)
        assertTrue(feature.beforeOrder!! > GboardSoftKeyFamilyFeature.LONG_PRESS_QUICK_ACTIONS.beforeOrder!!)
        assertTrue(feature.beforeOrder!! < GboardSoftKeyFamilyFeature.ENGLISH_QWERTY.beforeOrder!!)
        assertEquals(
            listOf(RuntimeCallId.LONG_PRESS_EMOJI_KEYS_RUNTIME_PATCH_INCOMING_SOFT_KEY_METADATA),
            feature.beforeRuntimeCalls,
        )
        assertEquals(
            listOf(RuntimeCallId.LONG_PRESS_EMOJI_KEYS_RUNTIME_AFTER_SOFT_KEY_BOUND),
            feature.afterRuntimeCalls,
        )
    }

    @Test
    fun publicPatchDependsOnMarkerSoftKeyAndPointerContributions() {
        assertEquals("Long-Press Emoji Keys", gboardLongPressEmojiKeysPatch.name)
        assertTrue(gboardLongPressEmojiKeysPatch.default)
        assertTrue(gboardLongPressEmojiFeatureMarkerPatch in gboardLongPressEmojiKeysPatch.dependencies)
        assertTrue(gboardLongPressEmojiSoftKeyPatch in gboardLongPressEmojiKeysPatch.dependencies)
        assertTrue(gboardLongPressEmojiPointerOwnerPatch in gboardLongPressEmojiKeysPatch.dependencies)
        assertTrue(GboardPointerOwnerFeature.LONG_PRESS_EMOJI_KEYS in GboardPointerOwnerFeature.entries)
        assertEquals(
            "dev.jason.gboardpatches.feature.long_press_emoji_keys",
            LONG_PRESS_EMOJI_KEYS_FEATURE_MARKER,
        )
    }
}
