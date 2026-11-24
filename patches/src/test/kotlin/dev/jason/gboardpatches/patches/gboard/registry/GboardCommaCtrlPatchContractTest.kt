package dev.jason.gboardpatches.patches.gboard.registry

import com.google.gson.JsonParser
import dev.jason.gboardpatches.patches.gboard.features.commactrl.COMMA_CTRL_KEY_FEATURE_MARKER
import dev.jason.gboardpatches.patches.gboard.features.commactrl.gboardCommaCtrlKeyFeatureMarkerPatch
import dev.jason.gboardpatches.patches.gboard.features.commactrl.gboardCommaCtrlKeyLifecyclePatch
import dev.jason.gboardpatches.patches.gboard.features.commactrl.gboardCommaCtrlKeySoftKeyPatch
import dev.jason.gboardpatches.patches.gboard.features.longpressquickactions.gboardLongPressQuickActionsInputEventPatch
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardTargetAdmission
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesSettingsPatch
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardCommaCtrlPatchContractTest {
    @Test
    fun `public patch is registered admitted and wired in softkey composer`() {
        val patch = GboardPublishedPatchCatalog.morpheRegistrations.single {
            it.name == "Comma Ctrl Key"
        }
        assertSame(gboardCommaCtrlKeyPatch, patch)
        assertTrue(patch.default)
        assertEquals(
            setOf(
                gboardPatchesSettingsPatch,
                gboardCommaCtrlKeyFeatureMarkerPatch,
                gboardCommaCtrlKeySoftKeyPatch,
                gboardLongPressQuickActionsInputEventPatch,
                gboardCommaCtrlKeyLifecyclePatch,
            ),
            patch.dependencies,
        )
        val compatibilities = checkNotNull(patch.compatibility)
        assertEquals(1, compatibilities.size)
        assertSame(COMPATIBILITY_GBOARD, compatibilities.single())

        assertEquals(
            setOf(
                "comma_ctrl_key.soft_key",
                "comma_ctrl_key.soft_key_after",
                "comma_ctrl_key.input_event",
                "comma_ctrl_key.lifecycle",
            ),
            GboardTargetAdmission.admittedContributionIdsByFeature["comma_ctrl_key"],
        )

        val composer = GboardSoftKeyFamilyFeature.COMMA_CTRL_KEY
        assertEquals(
            listOf(RuntimeCallId.COMMA_CTRL_RUNTIME_PATCH_INCOMING_SOFT_KEY_METADATA),
            composer.beforeRuntimeCalls,
        )
        assertEquals(
            listOf(RuntimeCallId.COMMA_CTRL_RUNTIME_AFTER_SOFT_KEY_BOUND),
            composer.afterRuntimeCalls,
        )

        val catalog = JsonParser.parseString(
            Files.readString(repositoryRoot().resolve(CATALOG_PATH), StandardCharsets.UTF_8),
        ).asJsonObject
        val feature = catalog.getAsJsonArray("features").map { it.asJsonObject }.single {
            it["feature_id"].asString == "comma_ctrl_key"
        }
        assertEquals(COMMA_CTRL_KEY_FEATURE_MARKER, feature["feature_marker"].asString)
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
