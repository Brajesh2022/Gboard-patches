package dev.jason.gboardpatches.patches.gboard.registry

import com.google.gson.JsonParser
import dev.jason.gboardpatches.patches.gboard.features.bboardbranding.BBOARD_BRANDING_FEATURE_MARKER
import dev.jason.gboardpatches.patches.gboard.features.bboardbranding.gboardBboardBrandingFeatureMarkerPatch
import dev.jason.gboardpatches.patches.gboard.features.bboardbranding.gboardBboardBrandingResourcePatch
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesSettingsPatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardBboardBrandingPatchContractTest {
    private val repositoryRoot = repositoryRoot()

    @Test
    fun `public patch is version neutral enabled by default and wired in catalog`() {
        val patch = gboardBboardBrandingPatch

        assertEquals("Bboard Branding", patch.name)
        assertTrue(patch.default)
        assertEquals(
            setOf(
                gboardPatchesSettingsPatch,
                gboardBboardBrandingFeatureMarkerPatch,
                gboardBboardBrandingResourcePatch,
            ),
            patch.dependencies,
        )
        val compatibilities = checkNotNull(patch.compatibility)
        assertEquals(1, compatibilities.size)
        assertSame(COMPATIBILITY_GBOARD, compatibilities.single())

        val catalog = JsonParser.parseString(
            Files.readString(repositoryRoot.resolve(CATALOG_PATH), StandardCharsets.UTF_8),
        ).asJsonObject
        val feature = catalog.getAsJsonArray("features").map { it.asJsonObject }.single {
            it["feature_id"].asString == "bboard_branding"
        }
        assertEquals("Bboard Branding", feature["public_patch_name"].asString)
        assertEquals("version-neutral-extension", feature["migration_scope"].asString)
        assertTrue(feature.getAsJsonArray("target_family_ids").isEmpty)
        assertEquals(BBOARD_BRANDING_FEATURE_MARKER, feature["feature_marker"].asString)
        val contribution = feature.getAsJsonArray("contributions").single().asJsonObject
        assertEquals("resource_only", contribution["anchor_family_id"].asString)
        assertTrue(contribution.getAsJsonArray("required_bindings").isEmpty)
        assertTrue(contribution.getAsJsonArray("runtime_calls").isEmpty)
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
