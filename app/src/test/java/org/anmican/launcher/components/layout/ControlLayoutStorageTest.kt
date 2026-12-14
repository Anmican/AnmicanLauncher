package org.anmican.launcher.components.layout

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.anmican.launcher.StringResourceTest
import org.anmican.overlay.model.ControlLayoutSerializer
import org.anmican.overlay.model.DefaultOverlayLayout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ControlLayoutStorageTest : StringResourceTest() {
    @get:Rule
    val tempDir = TemporaryFolder()

    @Test fun emptyDirectoryReturnsBuiltInWithSvgIconsAndExportsBuiltInZip() {
        val storage = ControlLayoutStorage(tempDir.newFolder())
        val items = storage.listAll(Locale.SIMPLIFIED_CHINESE)
        assertEquals(1, items.size)
        assertTrue(items[0].builtIn)
        assertEquals(BUILTIN_LAYOUT_ID, items[0].id)
        assertEquals(2, items[0].resourceFileCount)

        val resolved = storage.loadResolved(null)
        assertTrue(resolved.builtIn)
        assertNull(resolved.directory)
        assertEquals(DefaultOverlayLayout.create(), resolved.layout)

        val spec = storage.inspectExport(BUILTIN_LAYOUT_ID)
        assertEquals(ExportFormat.ZIP, spec.format)

        val out = ByteArrayOutputStream()
        storage.exportTo(BUILTIN_LAYOUT_ID, out)
        val entries = unzipBytes(out.toByteArray())
        assertTrue(entries.containsKey("layout.json"))
        assertTrue(entries.containsKey("icons/jump.svg"))
        assertTrue(entries.containsKey("icons/sneak.svg"))
    }

    @Test fun importsSingleJsonVerbatimAndExportsSameExactBytes() {
        val dir = tempDir.newFolder()
        val storage = ControlLayoutStorage(dir)
        val raw = """
            {
              "info": {
                "name": { "default": "Raw Zalith", "matchQueue": [{ "language_tag": "zh", "value": "原始布局" }] },
                "author": { "default": "Player", "matchQueue": [] },
                "description": { "default": "Keep exact bytes", "matchQueue": [] },
                "versionCode": 1,
                "versionName": "1.0"
              },
              "layers": [
                {
                  "name": "main",
                  "uuid": "l1",
                  "hide": false,
                  "visibilityType": "in_game",
                  "normalButtons": [
                    {
                      "text": { "default": "Jump", "matchQueue": [] },
                      "uuid": "b1",
                      "position": { "x": 9000, "y": 8000 },
                      "buttonSize": { "type": "dp", "widthDp": 50.0, "heightDp": 50.0 },
                      "visibilityType": "always",
                      "clickEvents": [{ "type": "key", "key": "GLFW_KEY_SPACE" }],
                      "isSwipple": false,
                      "isPenetrable": false,
                      "isToggleable": false
                    }
                  ],
                  "textBoxes": [],
                  "joystickButtons": []
                }
              ],
              "styles": [],
              "joystickStyles": [],
              "editorVersion": 12
            }
        """.trimIndent()
        val rawBytes = raw.toByteArray(Charsets.UTF_8)

        val imported = storage.importPackage(rawBytes, locale = Locale.SIMPLIFIED_CHINESE)
        assertFalse(imported.builtIn)
        assertTrue(imported.valid)
        assertEquals("原始布局", imported.id)
        assertEquals("原始布局", imported.displayName)
        assertEquals(0, imported.resourceFileCount)

        val resolved = storage.loadResolved(imported.id)
        assertFalse(resolved.builtIn)
        assertEquals(File(dir, "原始布局"), resolved.directory)
        assertEquals("GLFW_KEY_SPACE", resolved.layout.layers.single().normalButtons.single().clickEvents.single().key)

        val exportSpec = storage.inspectExport(imported.id)
        assertEquals(ExportFormat.JSON, exportSpec.format)
        assertEquals("原始布局.json", exportSpec.suggestedFileName)

        val exportedOut = ByteArrayOutputStream()
        storage.exportTo(imported.id, exportedOut)
        assertArrayEquals(rawBytes, exportedOut.toByteArray())
    }

    @Test fun importsWrappedZipPackagePreservesAllFilesAndExportsZip() {
        val dir = tempDir.newFolder()
        val storage = ControlLayoutStorage(dir)
        val layoutBytes = ControlLayoutSerializer.encode(DefaultOverlayLayout.create()).toByteArray(Charsets.UTF_8)
        val pngStub = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val svgStub = DefaultOverlayLayout.DEFAULT_SVG_ICONS.getValue(DefaultOverlayLayout.ICON_JUMP_PATH).toByteArray(Charsets.UTF_8)

        val zipBytes = createZip(
            mapOf(
                "MyPack/layout.json" to layoutBytes,
                "MyPack/icons/jump.svg" to svgStub,
                "MyPack/icons/badge.png" to pngStub,
            ),
        )

        val imported = storage.importPackage(zipBytes, locale = Locale.ENGLISH)
        assertTrue(imported.valid)
        assertEquals("Bedrock Minimal", imported.id)
        assertEquals(2, imported.resourceFileCount)

        val resolved = storage.loadResolved(imported.id)
        assertEquals(File(dir, "Bedrock Minimal"), resolved.directory)
        assertArrayEquals(pngStub, File(resolved.directory, "icons/badge.png").readBytes())

        val spec = storage.inspectExport(imported.id)
        assertEquals(ExportFormat.ZIP, spec.format)
        assertEquals("Bedrock Minimal.zip", spec.suggestedFileName)

        val exportedOut = ByteArrayOutputStream()
        storage.exportTo(imported.id, exportedOut)
        val exportedEntries = unzipBytes(exportedOut.toByteArray())
        assertEquals(setOf("layout.json", "icons/jump.svg", "icons/badge.png"), exportedEntries.keys)
        assertArrayEquals(layoutBytes, exportedEntries["layout.json"])
        assertArrayEquals(pngStub, exportedEntries["icons/badge.png"])
    }

    @Test fun rejectsZipSlipMissingJsonAndUnsupportedVersion() {
        val storage = ControlLayoutStorage(tempDir.newFolder())

        val slipZip = createZip(
            mapOf(
                "layout.json" to ControlLayoutSerializer.encode(DefaultOverlayLayout.create()).toByteArray(),
                "../evil.png" to byteArrayOf(1, 2, 3),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage(slipZip)
        }

        val noJsonZip = createZip(mapOf("icons/jump.svg" to "<svg/>".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage(noJsonZip)
        }

        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage("""{"info":{"name":{"default":"Old"}},"layers":[],"editorVersion":11}""".toByteArray())
        }
    }

    @Test fun renamesDirectoryWithoutModifyingJsonAndDeletesCleanly() {
        val dir = tempDir.newFolder()
        val storage = ControlLayoutStorage(dir)
        val originalRaw = ControlLayoutSerializer.encode(DefaultOverlayLayout.create()).toByteArray(Charsets.UTF_8)
        val imported = storage.importPackage(originalRaw, locale = Locale.ENGLISH)

        val renamed = storage.rename(imported.id, "自定义展示名")
        assertEquals("自定义展示名", renamed.id)
        assertEquals("自定义展示名", renamed.displayName)
        assertArrayEquals(originalRaw, File(dir, "自定义展示名/layout.json").readBytes())

        assertThrows(IllegalArgumentException::class.java) {
            storage.rename(BUILTIN_LAYOUT_ID, "Other")
        }
        assertFalse(storage.delete(BUILTIN_LAYOUT_ID))

        assertTrue(storage.delete(renamed.id))
        assertEquals(1, storage.listAll().size)
    }

    @Test fun marksInvalidDirectoryAndFallsBackSafelyOnLoad() {
        val dir = tempDir.newFolder()
        val brokenDir = File(dir, "broken-pack").apply { mkdirs() }
        File(brokenDir, "layout.json").writeText("{bad json", Charsets.UTF_8)
        val storage = ControlLayoutStorage(dir)

        val all = storage.listAll()
        assertEquals(2, all.size)
        val broken = all.first { it.id == "broken-pack" }
        assertFalse(broken.valid)
        assertNotNull(broken.errorMessage)

        val fallback = storage.loadResolved("broken-pack")
        assertTrue(fallback.builtIn)
        assertNull(fallback.directory)
        assertEquals(DefaultOverlayLayout.create(), fallback.layout)
    }

    private fun createZip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((path, content) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun unzipBytes(zipBytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
            }
        }
        return map
    }
}
