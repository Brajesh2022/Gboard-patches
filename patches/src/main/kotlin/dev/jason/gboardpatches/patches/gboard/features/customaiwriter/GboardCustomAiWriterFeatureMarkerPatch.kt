package dev.jason.gboardpatches.patches.gboard.features.customaiwriter

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal const val CUSTOM_AI_WRITER_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.custom_ai_writer"

internal val gboardCustomAiWriterFeatureMarkerPatch = resourcePatch(
    description = "標記 Custom AI Writing Tools feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize { applyFeatureMarker(CUSTOM_AI_WRITER_FEATURE_MARKER) }
}
