package dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal const val KEYBOARD_WATERMARK_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.keyboard_watermark"

internal val gboardKeyboardWatermarkFeatureMarkerPatch = resourcePatch(
    description = "標記 Keyboard Watermark feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize { applyFeatureMarker(KEYBOARD_WATERMARK_FEATURE_MARKER) }
}
