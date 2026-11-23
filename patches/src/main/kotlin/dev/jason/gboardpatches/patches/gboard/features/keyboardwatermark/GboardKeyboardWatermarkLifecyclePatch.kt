package dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardKeyboardWatermarkLifecyclePatch = bytecodePatch(
    description = "在 Gboard IME lifecycle 接入 Keyboard Watermark overlay runtime。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        findMutableMethodOrThrow(GboardVersionBindings.frostedShown)
            .applyEntryLifecycleDelegate(RuntimeCallId.KEYBOARD_WATERMARK_RUNTIME_ON_WINDOW_SHOWN)
        findMutableMethodOrThrow(GboardVersionBindings.editingApOnstartinputview)
            .applyVoidExitLifecycleDelegate(
                RuntimeCallId.KEYBOARD_WATERMARK_RUNTIME_ON_START_INPUT_VIEW,
                "p0 .. p0",
            )
        findMutableMethodOrThrow(GboardVersionBindings.editingApOnfinishinputview)
            .applyEntryLifecycleDelegate(RuntimeCallId.KEYBOARD_WATERMARK_RUNTIME_ON_FINISH_INPUT_VIEW)
        findMutableMethodOrThrow(GboardVersionBindings.frostedHidden)
            .applyVoidExitLifecycleDelegate(
                RuntimeCallId.KEYBOARD_WATERMARK_RUNTIME_ON_WINDOW_HIDDEN,
                "p0 .. p0",
            )
    }
}

private fun MutableMethod.applyEntryLifecycleDelegate(call: RuntimeCallId) {
    val reference = RuntimeAbiCatalog.abi(call).reference
    val instructions = implementation?.instructions ?: error("Missing implementation in $definingClass->$name")
    val existing = instructions.count { it.isMethodReference(reference) }
    if (existing > 0) {
        check(existing == 1) { "Duplicate watermark lifecycle delegate in $definingClass->$name" }
        return
    }
    addInstructions(0, RuntimeCallEmitter.invoke(call, "p0 .. p0"))
}
