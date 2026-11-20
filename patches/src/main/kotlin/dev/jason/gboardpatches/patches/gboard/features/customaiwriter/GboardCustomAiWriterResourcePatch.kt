package dev.jason.gboardpatches.patches.gboard.features.customaiwriter

import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val CUSTOM_AI_WRITER_RESOURCE_ROOT = "custom-ai-writer-res/drawable"

internal val CUSTOM_AI_WRITER_ICON_FILES: List<String> = buildList {
    add("ic_gboard_ai_bolt.xml")
    add("ic_gboard_ai_check.xml")
    add("ic_gboard_ai_concise.xml")
    add("ic_gboard_ai_formal.xml")
    add("ic_gboard_ai_grammar.xml")
    for (letter in 'a'..'z') {
        add("ic_gboard_ai_letter_$letter.xml")
    }
    add("ic_gboard_ai_rewrite.xml")
    add("ic_gboard_ai_sparkle.xml")
    add("ic_gboard_ai_spellcheck.xml")
    add("ic_gboard_ai_tone.xml")
    add("ic_gboard_ai_translate.xml")
    add("ic_gboard_ai_vocabulary.xml")
}

internal val gboardCustomAiWriterResourcePatch = resourcePatch(
    description = "加入 Custom AI Writing Tools 所需的單色向量圖示資源。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    execute {
        copyCustomAiWriterDrawables()
    }
}

context(context: ResourcePatchContext)
private fun copyCustomAiWriterDrawables() = with(context) {
    val loader = object {}.javaClass.classLoader
    for (fileName in CUSTOM_AI_WRITER_ICON_FILES) {
        val resourcePath = "$CUSTOM_AI_WRITER_RESOURCE_ROOT/$fileName"
        val bytes = loader.getResourceAsStream(resourcePath)?.use { stream ->
            stream.readBytes()
        } ?: error("Custom AI Writer drawable resource \"$resourcePath\" not found")
        val targetFile = this["res/drawable/$fileName", false]
        targetFile.parentFile?.mkdirs()
        targetFile.outputStream().use { output -> output.write(bytes) }
    }
}
