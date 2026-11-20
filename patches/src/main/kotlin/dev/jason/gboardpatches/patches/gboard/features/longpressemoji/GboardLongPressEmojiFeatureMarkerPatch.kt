package dev.jason.gboardpatches.patches.gboard.features.longpressemoji

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardLongPressEmojiFeatureMarkerPatch = resourcePatch(
    description = "標記 Long-Press Emoji Keys feature 已被打入 target APK",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    finalize {
        applyFeatureMarker(LONG_PRESS_EMOJI_KEYS_FEATURE_MARKER)
    }
}

internal const val LONG_PRESS_EMOJI_KEYS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.long_press_emoji_keys"
