package dev.jason.gboardpatches.patches.gboard.features.bboardbranding

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardBboardBrandingFeatureMarkerPatch = resourcePatch(
    description = "標記 Bboard Branding feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    finalize {
        applyFeatureMarker(BBOARD_BRANDING_FEATURE_MARKER)
    }
}

internal const val BBOARD_BRANDING_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.bboard_branding"
