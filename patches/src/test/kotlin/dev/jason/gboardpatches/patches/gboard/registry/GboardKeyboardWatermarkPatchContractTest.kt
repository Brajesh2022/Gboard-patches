package dev.jason.gboardpatches.patches.gboard.registry

import com.google.gson.JsonParser
import dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark.KEYBOARD_WATERMARK_FEATURE_MARKER
import dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark.KEYBOARD_WATERMARK_SPIDEY_RESOURCE
import dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark.gboardKeyboardWatermarkFeatureMarkerPatch
import dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark.gboardKeyboardWatermarkLifecyclePatch
import dev.jason.gboardpatches.patches.gboard.features.keyboardwatermark.gboardKeyboardWatermarkResourcePatch
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardTargetAdmission
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesSettingsPatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardKeyboardWatermarkPatchContractTest {
    @Test
    fun `public patch is registered admitted and bundles spidey watermark asset`() {
        val patch = GboardPublishedPatchCatalog.morpheRegistrations.single {
            it.name == "Keyboard Watermark"
        }
        assertSame(gboardKeyboardWatermarkPatch, patch)
        assertTrue(patch.default)
        assertEquals(
            setOf(
                gboardPatchesSettingsPatch,
                gboardKeyboardWatermarkFeatureMarkerPatch,
                gboardKeyboardWatermarkResourcePatch,
                gboardKeyboardWatermarkLifecyclePatch,
            ),
            patch.dependencies,
        )
        val compatibilities = checkNotNull(patch.compatibility)
        assertEquals(1, compatibilities.size)
        assertSame(COMPATIBILITY_GBOARD, compatibilities.single())
        assertEquals(
            setOf("keyboard_watermark.lifecycle"),
            GboardTargetAdmission.admittedContributionIdsByFeature["keyboard_watermark"],
        )

        val assetStream = javaClass.classLoader.getResourceAsStream(KEYBOARD_WATERMARK_SPIDEY_RESOURCE)
        assertNotNull("Bundled Spidey watermark asset must be on classpath", assetStream)
        val header = assetStream!!.use { it.readNBytes(8) }
        assertTrue("Bundled asset must be a valid PNG", header.size == 8 && header[0] == 0x89.toByte())

        val catalog = JsonParser.parseString(
            Files.readString(repositoryRoot().resolve(CATALOG_PATH), StandardCharsets.UTF_8),
        ).asJsonObject
        val feature = catalog.getAsJsonArray("features").map { it.asJsonObject }.single {
            it["feature_id"].asString == "keyboard_watermark"
        }
        assertEquals(KEYBOARD_WATERMARK_FEATURE_MARKER, feature["feature_marker"].asString)
    }

    private fun repositoryRoot(): Path {
        val workingDirectory = Path.of("").toAbsolutePath().normalize()
        return generateSequence(workingDirectory) { it.parent }
            .firstOrNull { candidate ->
                Files.isRegularFile(candidate.resolve("settings.gradle.kts"))
            } ?: error("Could not locate repository root from $workingDirectory")
    }

    private companion object {
        const val CATALOG_PATH =
            "patches/src/main/resources/gboard/gboard-port-product-catalog.json"
    }
}
