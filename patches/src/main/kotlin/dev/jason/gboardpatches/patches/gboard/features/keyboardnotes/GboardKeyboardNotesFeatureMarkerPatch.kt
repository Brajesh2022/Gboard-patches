package dev.jason.gboardpatches.patches.gboard.features.keyboardnotes

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal const val KEYBOARD_NOTES_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.keyboard_notes"

internal val gboardKeyboardNotesFeatureMarkerPatch = resourcePatch(
    description = "標記 Keyboard Notes feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize { applyFeatureMarker(KEYBOARD_NOTES_FEATURE_MARKER) }
}
