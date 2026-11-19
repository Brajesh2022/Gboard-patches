package dev.jason.gboardpatches.patches.gboard.features.keyboardnotes

import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val KEYBOARD_NOTES_RESOURCE_ROOT = "keyboard-notes-res/drawable"

internal const val KEYBOARD_NOTES_ICON_FILE = "ic_gboard_notes.xml"

internal val gboardKeyboardNotesResourcePatch = resourcePatch(
    description = "加入 Keyboard Notes 所需的單色向量圖示資源。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    execute {
        copyKeyboardNotesDrawable()
    }
}

context(context: ResourcePatchContext)
private fun copyKeyboardNotesDrawable() = with(context) {
    val resourcePath = "$KEYBOARD_NOTES_RESOURCE_ROOT/$KEYBOARD_NOTES_ICON_FILE"
    val bytes = object {}.javaClass.classLoader.getResourceAsStream(resourcePath)?.use { stream ->
        stream.readBytes()
    } ?: error("Keyboard Notes drawable resource \"$resourcePath\" not found")
    val targetFile = this["res/drawable/$KEYBOARD_NOTES_ICON_FILE", false]
    targetFile.parentFile?.mkdirs()
    targetFile.outputStream().use { output -> output.write(bytes) }
}
