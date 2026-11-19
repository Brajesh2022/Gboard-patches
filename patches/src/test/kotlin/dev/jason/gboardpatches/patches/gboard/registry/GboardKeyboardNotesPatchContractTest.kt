package dev.jason.gboardpatches.patches.gboard.registry

import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.KEYBOARD_NOTES_EDITOR_ACTIVITY_CLASS
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.KEYBOARD_NOTES_ICON_FILE
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.applyGboardKeyboardNotesManifest
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.gboardKeyboardNotesFeatureMarkerPatch
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.gboardKeyboardNotesLifecyclePatch
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.gboardKeyboardNotesManifestPatch
import dev.jason.gboardpatches.patches.gboard.features.keyboardnotes.gboardKeyboardNotesResourcePatch
import dev.jason.gboardpatches.patches.gboard.shared.ANDROID_NS
import dev.jason.gboardpatches.patches.gboard.shared.accesspoint.gboardAccessPointContributions1803Patch
import dev.jason.gboardpatches.patches.gboard.shared.childElements
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardTargetAdmission
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource

class GboardKeyboardNotesPatchContractTest {
    @Test
    fun standalonePatchHasNoOtherPublicPatchDependency() {
        val patch = GboardPublishedPatchCatalog.morpheRegistrations.single {
            it.name == "Keyboard Notes"
        }
        assertSame(gboardKeyboardNotesPatch, patch)
        assertTrue(patch.default)
        assertTrue(patch.dependencies.contains(gboardKeyboardNotesLifecyclePatch))
        assertTrue(patch.dependencies.contains(gboardKeyboardNotesFeatureMarkerPatch))
        assertTrue(patch.dependencies.contains(gboardKeyboardNotesResourcePatch))
        assertTrue(patch.dependencies.contains(gboardKeyboardNotesManifestPatch))
        assertTrue(patch.dependencies.contains(gboardAccessPointContributions1803Patch))
        val publicNames = GboardPublishedPatchCatalog.morpheRegistrations.mapNotNull { it.name }
        assertTrue(patch.dependencies.none { it.name in publicNames })
        assertEquals(
            setOf("keyboard_notes.runtime"),
            GboardTargetAdmission.admittedContributionIdsByFeature["keyboard_notes"],
        )
    }

    @Test
    fun abiDoesNotExposeObfuscatedTypes() {
        assertEquals(
            "(Ljava/lang/Object;)V",
            RuntimeAbiCatalog.abi(RuntimeCallId.KEYBOARD_NOTES_START).descriptor,
        )
        assertEquals(
            "()V",
            RuntimeAbiCatalog.abi(RuntimeCallId.KEYBOARD_NOTES_END).descriptor,
        )
        assertEquals(
            "(Landroid/view/inputmethod/InputConnection;)Landroid/view/inputmethod/InputConnection;",
            RuntimeAbiCatalog.abi(RuntimeCallId.KEYBOARD_NOTES_WRAP_INPUT_CONNECTION).descriptor,
        )
        assertEquals(
            "(Landroid/view/inputmethod/EditorInfo;)Landroid/view/inputmethod/EditorInfo;",
            RuntimeAbiCatalog.abi(RuntimeCallId.KEYBOARD_NOTES_WRAP_EDITOR_INFO).descriptor,
        )
    }

    @Test
    fun vectorDrawableIsPackaged() {
        val stream = javaClass.classLoader
            .getResourceAsStream("keyboard-notes-res/drawable/$KEYBOARD_NOTES_ICON_FILE")
        assertNotNull("Missing packaged icon drawable: $KEYBOARD_NOTES_ICON_FILE", stream)
        stream?.close()
    }

    @Test
    fun manifestPatchDeclaresTranslucentExcludedEditorActivity() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(
            InputSource(
                StringReader(
                    """
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                        package="com.google.android.inputmethod.latin">
                        <application />
                    </manifest>
                    """.trimIndent(),
                ),
            ),
        )

        applyGboardKeyboardNotesManifest(document)

        val application = document.documentElement.childElements("application").single()
        val activity = application.childElements("activity").single {
            it.getAttributeNS(ANDROID_NS, "name") == KEYBOARD_NOTES_EDITOR_ACTIVITY_CLASS
        }
        assertEquals("false", activity.getAttributeNS(ANDROID_NS, "exported"))
        assertEquals("true", activity.getAttributeNS(ANDROID_NS, "excludeFromRecents"))
        assertEquals("", activity.getAttributeNS(ANDROID_NS, "taskAffinity"))
        assertEquals("singleTask", activity.getAttributeNS(ANDROID_NS, "launchMode"))
        assertEquals(
            "@android:style/Theme.Translucent.NoTitleBar",
            activity.getAttributeNS(ANDROID_NS, "theme"),
        )
        assertEquals(
            "stateAlwaysVisible|adjustResize",
            activity.getAttributeNS(ANDROID_NS, "windowSoftInputMode"),
        )
    }
}
