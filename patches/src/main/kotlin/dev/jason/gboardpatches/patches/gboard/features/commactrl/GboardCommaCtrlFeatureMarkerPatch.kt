package dev.jason.gboardpatches.patches.gboard.features.commactrl

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal const val COMMA_CTRL_KEY_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.comma_ctrl_key"

internal val gboardCommaCtrlKeyFeatureMarkerPatch = resourcePatch(
    description = "標記 Comma Ctrl Key feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize { applyFeatureMarker(COMMA_CTRL_KEY_FEATURE_MARKER) }
}
