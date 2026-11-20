package dev.jason.gboardpatches.patches.gboard.registry

import dev.jason.gboardpatches.patches.gboard.features.customaiwriter.CUSTOM_AI_WRITER_ICON_FILES
import dev.jason.gboardpatches.patches.gboard.features.customaiwriter.gboardCustomAiWriterFeatureMarkerPatch
import dev.jason.gboardpatches.patches.gboard.features.customaiwriter.gboardCustomAiWriterLifecyclePatch
import dev.jason.gboardpatches.patches.gboard.features.customaiwriter.gboardCustomAiWriterResourcePatch
import dev.jason.gboardpatches.patches.gboard.shared.accesspoint.gboardAccessPointContributions1803Patch
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardTargetAdmission
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardCustomAiWriterPatchContractTest {
    @Test
    fun standalonePatchHasNoOtherPublicPatchDependency() {
        val patch = GboardPublishedPatchCatalog.morpheRegistrations.single {
            it.name == "Custom AI Writing Tools"
        }
        assertSame(gboardCustomAiWriterPatch, patch)
        assertTrue(patch.default)
        assertTrue(patch.dependencies.contains(gboardCustomAiWriterLifecyclePatch))
        assertTrue(patch.dependencies.contains(gboardCustomAiWriterFeatureMarkerPatch))
        assertTrue(patch.dependencies.contains(gboardCustomAiWriterResourcePatch))
        assertTrue(patch.dependencies.contains(gboardAccessPointContributions1803Patch))
        val publicNames = GboardPublishedPatchCatalog.morpheRegistrations.mapNotNull { it.name }
        assertTrue(patch.dependencies.none { it.name in publicNames })
        assertEquals(
            setOf("custom_ai_writer.runtime"),
            GboardTargetAdmission.admittedContributionIdsByFeature["custom_ai_writer"],
        )
    }

    @Test
    fun abiDoesNotExposeObfuscatedTypes() {
        assertEquals(
            "(Ljava/lang/Object;)V",
            RuntimeAbiCatalog.abi(RuntimeCallId.CUSTOM_AI_WRITER_START).descriptor,
        )
        assertEquals(
            "()V",
            RuntimeAbiCatalog.abi(RuntimeCallId.CUSTOM_AI_WRITER_END).descriptor,
        )
    }

    @Test
    fun allThirtySevenVectorDrawablesArePackaged() {
        assertEquals(37, CUSTOM_AI_WRITER_ICON_FILES.size)
        val loader = javaClass.classLoader
        for (fileName in CUSTOM_AI_WRITER_ICON_FILES) {
            val stream = loader.getResourceAsStream("custom-ai-writer-res/drawable/$fileName")
            assertNotNull("Missing packaged icon drawable: $fileName", stream)
            stream?.close()
        }
    }
}
