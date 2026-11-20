package dev.jason.gboardpatches.patches.gboard.features.bboardbranding

import app.morphe.patcher.resource.PublicXmlManager
import com.google.gson.JsonParser
import dev.jason.gboardpatches.patches.gboard.features.packagerename.applyGboardApplicationDisplayName
import dev.jason.gboardpatches.patches.gboard.shared.ANDROID_NS
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import org.w3c.dom.Element

class GboardBboardBrandingTransformTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `branding updates label icons and persists all public IDs idempotently`() {
        val manifest = parseXml(SAMPLE_MANIFEST)
        val strings = parseXml(SAMPLE_STRINGS)
        val publicFile = createPublicXml()

        PublicXmlManager(publicFile).use { publicIds ->
            applyBboardBrandingManifestAndStrings(manifest, strings, publicIds)
            applyBboardBrandingManifestAndStrings(manifest, strings, publicIds)
        }

        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals(BBOARD_APP_DISPLAY_NAME_RESOURCE_REF, application.android("label"))
        assertEquals(BBOARD_LAUNCHER_ICON_REF, application.android("icon"))
        assertEquals(BBOARD_LAUNCHER_ICON_REF, application.android("roundIcon"))

        val bboardStrings = (0 until strings.documentElement.childNodes.length)
            .mapNotNull { strings.documentElement.childNodes.item(it) as? Element }
            .filter { it.tagName == "string" && it.getAttribute("name") == BBOARD_APP_DISPLAY_NAME_RESOURCE }
        assertEquals(1, bboardStrings.size)
        assertEquals("\"Bboard\"", bboardStrings.single().textContent)

        PublicXmlManager(publicFile).use { persisted ->
            assertTrue(persisted.idExists("string", BBOARD_APP_DISPLAY_NAME_RESOURCE))
            assertTrue(persisted.idExists("drawable", BBOARD_BACKGROUND_DRAWABLE))
            assertTrue(persisted.idExists("drawable", BBOARD_FOREGROUND_DRAWABLE))
            assertTrue(persisted.idExists("drawable", BBOARD_MONOCHROME_DRAWABLE))
            assertTrue(persisted.idExists("mipmap", BBOARD_LAUNCHER_ICON_RESOURCE))
        }
    }

    @Test
    fun `package rename default then bboard branding resolves to Bboard`() {
        val manifest = parseXml(SAMPLE_MANIFEST)
        val strings = parseXml(SAMPLE_STRINGS)
        val publicFile = createPublicXml()

        PublicXmlManager(publicFile).use { publicIds ->
            applyGboardApplicationDisplayName(manifest, "GboardWu", strings, emptyList(), publicIds)
            applyBboardBrandingManifestAndStrings(manifest, strings, publicIds)
        }

        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals(BBOARD_APP_DISPLAY_NAME_RESOURCE_REF, application.android("label"))
    }

    @Test
    fun `bboard branding then package rename default preserves Bboard without orphan public ID`() {
        val manifest = parseXml(SAMPLE_MANIFEST)
        val strings = parseXml(SAMPLE_STRINGS)
        val publicFile = createPublicXml()

        PublicXmlManager(publicFile).use { publicIds ->
            applyBboardBrandingManifestAndStrings(manifest, strings, publicIds)
            applyGboardApplicationDisplayName(manifest, "GboardWu", strings, emptyList(), publicIds)
        }

        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals(BBOARD_APP_DISPLAY_NAME_RESOURCE_REF, application.android("label"))
        PublicXmlManager(publicFile).use { persisted ->
            assertTrue(persisted.idExists("string", BBOARD_APP_DISPLAY_NAME_RESOURCE))
            assertFalse(persisted.idExists("string", "gboard_patches_app_display_name"))
        }
    }

    @Test
    fun `explicit non-default package rename option wins in both orders`() {
        val manifestA = parseXml(SAMPLE_MANIFEST)
        val stringsA = parseXml(SAMPLE_STRINGS)
        PublicXmlManager(createPublicXml("public-a.xml")).use { publicIds ->
            applyGboardApplicationDisplayName(manifestA, "CustomBoard", stringsA, emptyList(), publicIds)
            applyBboardBrandingManifestAndStrings(manifestA, stringsA, publicIds)
        }
        val appA = manifestA.getElementsByTagName("application").item(0) as Element
        assertEquals("@string/gboard_patches_app_display_name", appA.android("label"))

        val manifestB = parseXml(SAMPLE_MANIFEST)
        val stringsB = parseXml(SAMPLE_STRINGS)
        PublicXmlManager(createPublicXml("public-b.xml")).use { publicIds ->
            applyBboardBrandingManifestAndStrings(manifestB, stringsB, publicIds)
            applyGboardApplicationDisplayName(manifestB, "CustomBoard", stringsB, emptyList(), publicIds)
        }
        val appB = manifestB.getElementsByTagName("application").item(0) as Element
        assertEquals("@string/gboard_patches_app_display_name", appB.android("label"))
    }

    @Test
    fun `bundled icon resources and sanitized default settings preset exist and exclude secrets`() {
        val loader = checkNotNull(javaClass.classLoader)
        for ((resourcePath, _) in BBOARD_ICON_RESOURCE_FILES) {
            val bytes = loader.getResourceAsStream(resourcePath)?.use { it.readBytes() }
            assertNotNull("Missing bundled icon asset: $resourcePath", bytes)
            assertTrue("Empty bundled icon asset: $resourcePath", bytes!!.isNotEmpty())
        }

        val presetBytes = loader.getResourceAsStream(BBOARD_DEFAULT_SETTINGS_RESOURCE)?.use { it.readBytes() }
        assertNotNull("Missing bundled preset: $BBOARD_DEFAULT_SETTINGS_RESOURCE", presetBytes)
        val jsonText = presetBytes!!.toString(StandardCharsets.UTF_8)

        val forbiddenFragments = listOf(
            "gboard-patches.lan-ftp",
            "gboard-patches.web-clipboard",
            "gboard-patches.keyboard-notes",
            "gboard-patches.custom-symbol-recents",
            "pref_web_clipboard_loopback_ingress_token",
            "pref_web_clipboard_pairing_code",
            "pref_lan_ftp_password",
            "pref_lan_ftp_root_tree_uri",
            "notes_json",
        )
        for (fragment in forbiddenFragments) {
            assertFalse("Preset must not include sensitive fragment: $fragment", jsonText.contains(fragment))
        }

        val root = JsonParser.parseString(jsonText).asJsonObject
        assertEquals("gboard.patches.backup", root["format"].asString)
        assertEquals(2, root["schemaVersion"].asInt)
        val modules = root.getAsJsonObject("sections")
            .getAsJsonObject("gboardPatches")
            .getAsJsonArray("modules")
        assertEquals(14, modules.size())
    }

    private fun createPublicXml(fileName: String = "public.xml") =
        temporaryFolder.newFile(fileName).apply {
            writeText(
                """
                <resources package="com.google.android.inputmethod.latin" id="0x7f">
                    <public type="string" name="ime_name" id="0x7f140000"/>
                    <public type="drawable" name="existing_icon" id="0x7f080003"/>
                    <public type="mipmap" name="ic_app" id="0x7f110000"/>
                </resources>
                """.trimIndent(),
            )
        }

    private fun parseXml(xml: String): Document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))

    private fun Element.android(name: String): String =
        getAttributeNS(ANDROID_NS, name).ifBlank { getAttribute("android:$name") }

    private companion object {
        const val SAMPLE_MANIFEST =
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.google.android.inputmethod.latin">
                <application android:label="@string/ime_name" android:icon="@mipmap/ic_app" android:roundIcon="@mipmap/ic_app_round" />
            </manifest>"""

        const val SAMPLE_STRINGS =
            """<resources><string name="ime_name">Gboard</string></resources>"""
    }
}
