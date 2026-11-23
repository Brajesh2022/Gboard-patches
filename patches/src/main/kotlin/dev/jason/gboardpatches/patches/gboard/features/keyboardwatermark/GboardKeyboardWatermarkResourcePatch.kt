package dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal const val KEYBOARD_WATERMARK_SPIDEY_RESOURCE =
    "keyboard-watermark/bboard_watermark_spidey.png"
internal const val KEYBOARD_WATERMARK_SPIDEY_ASSET_PATH =
    "assets/bboard_watermark_spidey.png"

internal val gboardKeyboardWatermarkResourcePatch = resourcePatch(
    description = "將內建 Spidey 浮水印圖片資產打包至 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    execute {
        val loader = object {}.javaClass.classLoader
        val bytes = loader.getResourceAsStream(KEYBOARD_WATERMARK_SPIDEY_RESOURCE)?.use { stream ->
            stream.readBytes()
        } ?: error("Keyboard watermark resource \"$KEYBOARD_WATERMARK_SPIDEY_RESOURCE\" not found")
        val targetFile = this[KEYBOARD_WATERMARK_SPIDEY_ASSET_PATH, false]
        targetFile.parentFile?.mkdirs()
        targetFile.outputStream().use { output -> output.write(bytes) }
    }
}
