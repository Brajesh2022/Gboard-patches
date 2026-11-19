package dev.jason.gboardpatches.patches.gboard.features.customaiwriter

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import dev.jason.gboardpatches.patches.gboard.features.editingaccesspoints.GboardEditingAccessPointsTargets
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.installInputServiceReturnWrapper
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardCustomAiWriterLifecyclePatch = bytecodePatch(
    description = "接入 Custom AI Writing Tools input session lifecycle 與 in-IME Vocabulary 路由。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        GboardEditingAccessPointsTargets.validate(this)
        GboardEditingAccessPointsTargets.resetMethods.forEach { target ->
            findMutableMethodOrThrow(target).applyCustomAiWriterSessionReset()
        }
        val startViewMethod = findMutableMethodOrThrow(GboardEditingAccessPointsTargets.startView)
        startViewMethod.applyVoidExitLifecycleDelegate(
            RuntimeCallId.CUSTOM_AI_WRITER_START, "p0 .. p0",
        )

        val imeClass = mutableClass(startViewMethod.definingClass)
        imeClass.installInputServiceReturnWrapper(
            methodName = "getCurrentInputConnection",
            returnType = "Landroid/view/inputmethod/InputConnection;",
            stockHelperName = "morpheNotesStockInputConnection",
            wrapperCall = RuntimeCallId.KEYBOARD_NOTES_WRAP_INPUT_CONNECTION,
        )
        imeClass.installInputServiceReturnWrapper(
            methodName = "getCurrentInputEditorInfo",
            returnType = "Landroid/view/inputmethod/EditorInfo;",
            stockHelperName = "morpheNotesStockEditorInfo",
            wrapperCall = RuntimeCallId.KEYBOARD_NOTES_WRAP_EDITOR_INFO,
        )
    }
}

internal fun MutableMethod.applyCustomAiWriterSessionReset() {
    val call = RuntimeCallId.CUSTOM_AI_WRITER_END
    val reference = RuntimeAbiCatalog.abi(call).reference
    val instructions = implementation?.instructions ?: error("Missing lifecycle implementation")
    val existing = instructions.count { it.isMethodReference(reference) }
    if (existing > 0) {
        check(existing == 1) { "Duplicate custom AI writer session reset" }
        return
    }
    addInstructions(0, RuntimeCallEmitter.invoke(call, ""))
}
