package dev.jason.gboardpatches.patches.gboard.features.bboardbranding

import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.PublicXmlManager
import dev.jason.gboardpatches.patches.gboard.features.packagerename.APP_DISPLAY_NAME_RESOURCE_PATH
import dev.jason.gboardpatches.patches.gboard.shared.ANDROID_NS
import dev.jason.gboardpatches.patches.gboard.shared.childElements
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Attr
import org.w3c.dom.Document
import org.w3c.dom.Element

internal const val BBOARD_APP_DISPLAY_NAME = "Bboard"
internal const val BBOARD_APP_DISPLAY_NAME_RESOURCE = "bboard_app_display_name"
internal const val BBOARD_APP_DISPLAY_NAME_RESOURCE_REF = "@string/$BBOARD_APP_DISPLAY_NAME_RESOURCE"
internal const val BBOARD_LAUNCHER_ICON_RESOURCE = "ic_bboard_launcher"
internal const val BBOARD_LAUNCHER_ICON_REF = "@mipmap/$BBOARD_LAUNCHER_ICON_RESOURCE"
internal const val BBOARD_BACKGROUND_DRAWABLE = "ic_bboard_background"
internal const val BBOARD_FOREGROUND_DRAWABLE = "ic_bboard_foreground"
internal const val BBOARD_MONOCHROME_DRAWABLE = "ic_bboard_monochrome"
internal const val BBOARD_DEFAULT_SETTINGS_ASSET_PATH = "assets/bboard_default_settings.json"

private const val BBOARD_RESOURCE_ROOT = "bboard"
private const val PACKAGE_RENAME_DISPLAY_NAME_RESOURCE = "gboard_patches_app_display_name"
private const val PACKAGE_RENAME_DISPLAY_NAME_RESOURCE_REF = "@string/$PACKAGE_RENAME_DISPLAY_NAME_RESOURCE"
private const val PACKAGE_RENAME_DEFAULT_ENCODED_NAME = "\"GboardWu\""

internal val BBOARD_ICON_RESOURCE_FILES: List<Pair<String, String>> = listOf(
    "$BBOARD_RESOURCE_ROOT/drawable/$BBOARD_BACKGROUND_DRAWABLE.xml" to
        "res/drawable/$BBOARD_BACKGROUND_DRAWABLE.xml",
    "$BBOARD_RESOURCE_ROOT/drawable/$BBOARD_MONOCHROME_DRAWABLE.xml" to
        "res/drawable/$BBOARD_MONOCHROME_DRAWABLE.xml",
    "$BBOARD_RESOURCE_ROOT/drawable-mdpi/$BBOARD_FOREGROUND_DRAWABLE.png" to
        "res/drawable-mdpi/$BBOARD_FOREGROUND_DRAWABLE.png",
    "$BBOARD_RESOURCE_ROOT/drawable-hdpi/$BBOARD_FOREGROUND_DRAWABLE.png" to
        "res/drawable-hdpi/$BBOARD_FOREGROUND_DRAWABLE.png",
    "$BBOARD_RESOURCE_ROOT/drawable-xhdpi/$BBOARD_FOREGROUND_DRAWABLE.png" to
        "res/drawable-xhdpi/$BBOARD_FOREGROUND_DRAWABLE.png",
    "$BBOARD_RESOURCE_ROOT/drawable-xxhdpi/$BBOARD_FOREGROUND_DRAWABLE.png" to
        "res/drawable-xxhdpi/$BBOARD_FOREGROUND_DRAWABLE.png",
    "$BBOARD_RESOURCE_ROOT/drawable-xxxhdpi/$BBOARD_FOREGROUND_DRAWABLE.png" to
        "res/drawable-xxxhdpi/$BBOARD_FOREGROUND_DRAWABLE.png",
    "$BBOARD_RESOURCE_ROOT/mipmap-anydpi-v26/$BBOARD_LAUNCHER_ICON_RESOURCE.xml" to
        "res/mipmap-anydpi-v26/$BBOARD_LAUNCHER_ICON_RESOURCE.xml",
    "$BBOARD_RESOURCE_ROOT/mipmap-mdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png" to
        "res/mipmap-mdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png",
    "$BBOARD_RESOURCE_ROOT/mipmap-hdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png" to
        "res/mipmap-hdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png",
    "$BBOARD_RESOURCE_ROOT/mipmap-xhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png" to
        "res/mipmap-xhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png",
    "$BBOARD_RESOURCE_ROOT/mipmap-xxhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png" to
        "res/mipmap-xxhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png",
    "$BBOARD_RESOURCE_ROOT/mipmap-xxxhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png" to
        "res/mipmap-xxxhdpi/$BBOARD_LAUNCHER_ICON_RESOURCE.png",
)

internal const val BBOARD_DEFAULT_SETTINGS_RESOURCE = "$BBOARD_RESOURCE_ROOT/bboard_default_settings.json"

internal val gboardBboardBrandingResourcePatch = resourcePatch(
    description = "套用 Bboard App 名稱、啟動圖示與預設設定檔資產。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    execute {
        copyBboardIconAndPresetAssets()
    }

    finalize {
        applyBboardBrandingResources()
    }
}

context(context: ResourcePatchContext)
private fun copyBboardIconAndPresetAssets() = with(context) {
    val loader = object {}.javaClass.classLoader
    for ((resourcePath, targetPath) in BBOARD_ICON_RESOURCE_FILES) {
        copyBundledFile(loader, resourcePath, targetPath)
    }
    copyBundledFile(loader, BBOARD_DEFAULT_SETTINGS_RESOURCE, BBOARD_DEFAULT_SETTINGS_ASSET_PATH)
}

context(context: ResourcePatchContext)
private fun copyBundledFile(
    loader: ClassLoader,
    resourcePath: String,
    targetPath: String,
) = with(context) {
    val bytes = loader.getResourceAsStream(resourcePath)?.use { stream ->
        stream.readBytes()
    } ?: error("Bboard branding resource \"$resourcePath\" not found")
    val targetFile = this[targetPath, false]
    targetFile.parentFile?.mkdirs()
    targetFile.outputStream().use { output -> output.write(bytes) }
}

context(context: ResourcePatchContext)
private fun applyBboardBrandingResources() = with(context) {
    decode("res/values*/*.xml")
    val target = this[APP_DISPLAY_NAME_RESOURCE_PATH, false]
    check(target.isFile) {
        "Missing existing default string resources at $APP_DISPLAY_NAME_RESOURCE_PATH"
    }
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    val builder = factory.newDocumentBuilder()
    val labelResources = builder.parse(target)

    PublicXmlManager(this["res/values/public.xml"]).use { publicIds ->
        document("AndroidManifest.xml").use { manifest ->
            applyBboardBrandingManifestAndStrings(
                manifestDocument = manifest,
                labelResourceDocument = labelResources,
                publicIds = publicIds,
            )
            val writer = StringWriter()
            TransformerFactory.newInstance().newTransformer().apply {
                setOutputProperty(OutputKeys.ENCODING, "utf-8")
            }.transform(DOMSource(labelResources), StreamResult(writer))
            check(target.parentFile.isDirectory || target.parentFile.mkdirs()) {
                "Could not create default strings resource directory"
            }
            target.writeText(writer.toString(), Charsets.UTF_8)
        }
    }
}

internal fun applyBboardBrandingManifestAndStrings(
    manifestDocument: Document,
    labelResourceDocument: Document,
    publicIds: PublicXmlManager,
    displayName: String = BBOARD_APP_DISPLAY_NAME,
) {
    val applications = manifestDocument.documentElement.childElements("application").toList()
    check(applications.size == 1) {
        "Expected exactly one application element, found ${applications.size}"
    }
    val application = applications.single()
    val resources = labelResourceDocument.documentElement
    check(resources.tagName == "resources") { "Expected default resources root" }

    val existing = resources.childElements().filter {
        it.tagName != "public" && it.getAttribute("name") == BBOARD_APP_DISPLAY_NAME_RESOURCE
    }.toList()
    check(existing.size <= 1) { "Duplicate Bboard display-name resources" }

    val entry = existing.singleOrNull() ?: labelResourceDocument.createElement("string").apply {
        setAttribute("name", BBOARD_APP_DISPLAY_NAME_RESOURCE)
        setAttribute("translatable", "false")
        setAttribute("formatted", "false")
        resources.appendChild(this)
    }
    entry.textContent = encodeDisplayName(displayName)

    val labelAttr = application.androidAttribute("label")
        ?: error("Gboard application is missing android:label")
    if (!isExplicitNonDefaultPackageRenameLabel(labelAttr.value, resources)) {
        labelAttr.value = BBOARD_APP_DISPLAY_NAME_RESOURCE_REF
    }

    setOrUpdateAndroidAttribute(application, "icon", BBOARD_LAUNCHER_ICON_REF)
    setOrUpdateAndroidAttribute(application, "roundIcon", BBOARD_LAUNCHER_ICON_REF)

    publicIds.createPublicId("string", BBOARD_APP_DISPLAY_NAME_RESOURCE)
    publicIds.createPublicId("drawable", BBOARD_BACKGROUND_DRAWABLE)
    publicIds.createPublicId("drawable", BBOARD_FOREGROUND_DRAWABLE)
    publicIds.createPublicId("drawable", BBOARD_MONOCHROME_DRAWABLE)
    publicIds.createPublicId("mipmap", BBOARD_LAUNCHER_ICON_RESOURCE)
}

private fun isExplicitNonDefaultPackageRenameLabel(
    currentLabelValue: String?,
    resourcesRoot: Element,
): Boolean {
    if (currentLabelValue != PACKAGE_RENAME_DISPLAY_NAME_RESOURCE_REF) {
        return false
    }
    val packageRenameEntry = resourcesRoot.childElements().firstOrNull {
        it.tagName == "string" && it.getAttribute("name") == PACKAGE_RENAME_DISPLAY_NAME_RESOURCE
    } ?: return false
    return packageRenameEntry.textContent != PACKAGE_RENAME_DEFAULT_ENCODED_NAME
}

private fun setOrUpdateAndroidAttribute(
    element: Element,
    localName: String,
    value: String,
) {
    val existing = element.androidAttribute(localName)
    if (existing != null) {
        existing.value = value
    } else {
        element.setAttributeNS(ANDROID_NS, "android:$localName", value)
    }
}

private fun Element.androidAttribute(localName: String): Attr? =
    (0 until attributes.length).asSequence()
        .map { attributes.item(it) }
        .filterIsInstance<Attr>()
        .firstOrNull { attribute ->
            (attribute.namespaceURI == ANDROID_NS && attribute.localName == localName) ||
                attribute.nodeName == "android:$localName"
        }

private fun encodeDisplayName(value: String): String = buildString {
    append('"')
    value.forEach { character ->
        when (character) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\'' -> append("\\'")
            else -> append(character)
        }
    }
    append('"')
}
