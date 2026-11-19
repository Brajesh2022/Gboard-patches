package dev.jason.gboardpatches.patches.gboard.features.keyboardnotes

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import dev.jason.gboardpatches.patches.gboard.features.editingaccesspoints.GboardEditingAccessPointsTargets
import dev.jason.gboardpatches.patches.gboard.shared.addHelperMethodIfMissing
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardKeyboardNotesLifecyclePatch = bytecodePatch(
    description = "接入 Keyboard Notes input session lifecycle 與 in-IME InputConnection 路由。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        GboardEditingAccessPointsTargets.validate(this)
        GboardEditingAccessPointsTargets.resetMethods.forEach { target ->
            findMutableMethodOrThrow(target).applyKeyboardNotesSessionReset()
        }
        val startViewMethod = findMutableMethodOrThrow(GboardEditingAccessPointsTargets.startView)
        startViewMethod.applyVoidExitLifecycleDelegate(
            RuntimeCallId.KEYBOARD_NOTES_START, "p0 .. p0",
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

internal fun MutableMethod.applyKeyboardNotesSessionReset() {
    val call = RuntimeCallId.KEYBOARD_NOTES_END
    val reference = RuntimeAbiCatalog.abi(call).reference
    val instructions = implementation?.instructions ?: error("Missing lifecycle implementation")
    val existing = instructions.count { it.isMethodReference(reference) }
    if (existing > 0) {
        check(existing == 1) { "Duplicate keyboard notes session reset" }
        return
    }
    addInstructions(0, RuntimeCallEmitter.invoke(call, ""))
}

internal fun MutableClass.installInputServiceReturnWrapper(
    methodName: String,
    returnType: String,
    stockHelperName: String,
    wrapperCall: RuntimeCallId,
) {
    val existing = methods.firstOrNull {
        it.name == methodName && it.parameterTypes.isEmpty() && it.returnType == returnType
    }
    val wrapperInvoke = RuntimeCallEmitter.invoke(wrapperCall, "v0")
    if (existing != null) {
        if (methods.any { it.name == stockHelperName }) {
            return
        }
        val preservedFlags = existing.accessFlags
        methods.add(
            ImmutableMethod(
                existing.definingClass,
                stockHelperName,
                existing.parameters,
                existing.returnType,
                AccessFlags.PRIVATE.value or AccessFlags.FINAL.value,
                existing.annotations,
                existing.hiddenApiRestrictions,
                existing.implementation,
            ).toMutable(),
        )
        methods.remove(existing)
        addHelperMethodIfMissing(
            name = methodName,
            parameterTypes = emptyList(),
            returnType = returnType,
            accessFlags = preservedFlags,
            registerCount = 2,
            body = """
                invoke-direct {p0}, $type->$stockHelperName()$returnType
                move-result-object v0
                $wrapperInvoke
                move-result-object v0
                return-object v0
            """.trimIndent(),
        )
    } else {
        val superType = superclass ?: "Landroid/inputmethodservice/InputMethodService;"
        addHelperMethodIfMissing(
            name = methodName,
            parameterTypes = emptyList(),
            returnType = returnType,
            accessFlags = AccessFlags.PUBLIC.value,
            registerCount = 2,
            body = """
                invoke-super {p0}, $superType->$methodName()$returnType
                move-result-object v0
                $wrapperInvoke
                move-result-object v0
                return-object v0
            """.trimIndent(),
        )
    }
}
