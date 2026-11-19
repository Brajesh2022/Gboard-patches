package dev.jason.gboardpatches.patches.gboard.features.keyboardnotes

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.shared.childElements
import dev.jason.gboardpatches.patches.gboard.shared.ensureManifestComponent
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesSettingsPatch
import dev.jason.gboardpatches.patches.gboard.shared.setManifestAndroidAttribute
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD
import org.w3c.dom.Document

internal val gboardKeyboardNotesManifestPatch = resourcePatch(
    description = "宣告 Keyboard Notes 半透明底部編輯頁 Activity。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesSettingsPatch)

    finalize {
        document("AndroidManifest.xml").use(::applyGboardKeyboardNotesManifest)
    }
}

internal fun applyGboardKeyboardNotesManifest(document: Document) {
    val manifest = document.documentElement
    val application = manifest.childElements("application").singleOrNull()
        ?: error("Expected exactly one application element in AndroidManifest.xml")

    ensureManifestComponent(
        document,
        application,
        "activity",
        KEYBOARD_NOTES_EDITOR_ACTIVITY_CLASS,
    ).apply {
        setManifestAndroidAttribute("exported", "false")
        setManifestAndroidAttribute("excludeFromRecents", "true")
        setManifestAndroidAttribute("taskAffinity", "")
        setManifestAndroidAttribute("launchMode", "singleTask")
        setManifestAndroidAttribute("theme", "@android:style/Theme.Translucent.NoTitleBar")
        setManifestAndroidAttribute("windowSoftInputMode", "stateAlwaysVisible|adjustResize")
        setManifestAndroidAttribute(
            "configChanges",
            "orientation|screenSize|screenLayout|keyboardHidden|uiMode",
        )
    }
}

internal const val KEYBOARD_NOTES_EDITOR_ACTIVITY_CLASS =
    "dev.jason.gboardpatches.extension.keyboardnotes.GboardNotesEditorActivity"
