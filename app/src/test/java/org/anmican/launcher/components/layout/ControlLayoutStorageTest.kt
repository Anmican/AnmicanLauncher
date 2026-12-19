package org.anmican.launcher.components.layout

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.anmican.launcher.StringResourceTest
import org.anmican.overlay.io.DEFAULT_CONTROL_LAYOUT_ASSET_DIR
import org.anmican.overlay.io.DirectoryControlPackSource
import org.anmican.overlay.model.AclAction
import org.anmican.overlay.model.AclLayoutSerializer
import org.anmican.overlay.model.ResolvedAclWidget
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ControlLayoutStorageTest : StringResourceTest() {
    @get:Rule
    val tempDir = TemporaryFolder()

    private fun builtInPackSource(): DirectoryControlPackSource {
        val assetDir = listOf(
            File("../lib-overlay/src/main/assets/$DEFAULT_CONTROL_LAYOUT_ASSET_DIR"),
            File("lib-overlay/src/main/assets/$DEFAULT_CONTROL_LAYOUT_ASSET_DIR"),
        ).first { it.isDirectory }
        return DirectoryControlPackSource(assetDir)
    }

    private fun builtInLayoutBytes(): ByteArray =
        builtInPackSource().open("layout.json")!!.use { it.readBytes() }

    private fun builtInSvgBytes(path: String): ByteArray =
        builtInPackSource().open(path)!!.use { it.readBytes() }

    private fun createStorage(rootDir: File = tempDir.newFolder()): ControlLayoutStorage =
        ControlLayoutStorage(rootDir, builtInPackSource())

    @Test fun emptyDirectoryReturnsBuiltInFromAssetSourceAndExportsExactZip() {
        val builtInSource = builtInPackSource()
        val expectedLayout = AclLayoutSerializer.decode(builtInLayoutBytes().toString(Charsets.UTF_8))
        val storage = createStorage()
        val items = storage.listAll(Locale.SIMPLIFIED_CHINESE)
        assertEquals(1, items.size)
        assertTrue(items[0].builtIn)
        assertEquals(BUILTIN_LAYOUT_ID, items[0].id)
        assertEquals(3, items[0].resourceFileCount)

        val resolved = storage.loadResolved(null)
        assertTrue(resolved.builtIn)
        assertEquals(BUILTIN_LAYOUT_ID, resolved.id)
        assertEquals(expectedLayout, resolved.layout)
        assertEquals(builtInSource.listFiles(), resolved.source.listFiles())

        val spec = storage.inspectExport(BUILTIN_LAYOUT_ID)
        assertEquals(ExportFormat.ZIP, spec.format)

        val out = ByteArrayOutputStream()
        storage.exportTo(BUILTIN_LAYOUT_ID, out)
        val entries = unzipBytes(out.toByteArray())
        assertEquals(
            setOf("layout.json", "assets/attack.svg", "assets/jump.svg", "assets/sneak.svg"),
            entries.keys,
        )
        assertArrayEquals(builtInLayoutBytes(), entries["layout.json"])
        assertArrayEquals(builtInSvgBytes("assets/attack.svg"), entries["assets/attack.svg"])
        assertArrayEquals(builtInSvgBytes("assets/jump.svg"), entries["assets/jump.svg"])
        assertArrayEquals(builtInSvgBytes("assets/sneak.svg"), entries["assets/sneak.svg"])
    }

    @Test fun importsSingleAclJsonVerbatimAndExportsSameExactBytes() {
        val dir = tempDir.newFolder()
        val storage = createStorage(dir)
        val raw = """
            {
              "formatVersion": 1,
              "info": {
                "name": { "en": "Raw ACL", "zh-CN": "原始布局" },
                "author": "Player",
                "description": "Keep exact bytes",
                "version": "1.0"
              },
              "widgets": [
                {
                  "type": "button",
                  "layout": { "space": "game", "x": 0.9, "y": 0.8, "width": 50, "height": 50 },
                  "appearance": { "text": "Jump" },
                  "action": { "key": "SPACE" }
                }
              ]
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
        assertEquals(imported.id, resolved.id)
        assertEquals(File(dir, "原始布局"), (resolved.source as DirectoryControlPackSource).rootDir)
        val button = resolved.layout.resolveWidgets().single() as ResolvedAclWidget.Button
        assertEquals(AclAction.Input("SPACE"), button.action)

        val exportSpec = storage.inspectExport(imported.id)
        assertEquals(ExportFormat.JSON, exportSpec.format)
        assertEquals("原始布局.json", exportSpec.suggestedFileName)

        val exportedOut = ByteArrayOutputStream()
        storage.exportTo(imported.id, exportedOut)
        assertArrayEquals(rawBytes, exportedOut.toByteArray())
    }

    @Test fun importsWrappedAclZipPackagePreservesAllFilesAndExportsZip() {
        val dir = tempDir.newFolder()
        val storage = createStorage(dir)
        val layoutBytes = builtInLayoutBytes()
        val svgBytes = builtInSvgBytes("assets/jump.svg")

        val zipBytes = createZip(
            mapOf(
                "MyPack/layout.json" to layoutBytes,
                "MyPack/assets/jump.svg" to svgBytes,
            ),
        )

        val imported = storage.importPackage(zipBytes, locale = Locale.ENGLISH)
        assertTrue(imported.valid)
        assertEquals("Bedrock Minimal", imported.id)
        assertEquals(1, imported.resourceFileCount)

        val resolved = storage.loadResolved(imported.id)
        val importedDir = (resolved.source as DirectoryControlPackSource).rootDir
        assertEquals(File(dir, "Bedrock Minimal"), importedDir)
        assertArrayEquals(svgBytes, File(importedDir, "assets/jump.svg").readBytes())

        val spec = storage.inspectExport(imported.id)
        assertEquals(ExportFormat.ZIP, spec.format)
        assertEquals("Bedrock Minimal.zip", spec.suggestedFileName)

        val exportedOut = ByteArrayOutputStream()
        storage.exportTo(imported.id, exportedOut)
        val exportedEntries = unzipBytes(exportedOut.toByteArray())
        assertEquals(setOf("layout.json", "assets/jump.svg"), exportedEntries.keys)
        assertArrayEquals(layoutBytes, exportedEntries["layout.json"])
        assertArrayEquals(svgBytes, exportedEntries["assets/jump.svg"])
    }

    @Test fun rejectsZipSlipMissingJsonAndLegacyV12Layout() {
        val storage = createStorage()

        val slipZip = createZip(
            mapOf(
                "layout.json" to builtInLayoutBytes(),
                "../evil.svg" to byteArrayOf(1, 2, 3),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage(slipZip)
        }

        val noJsonZip = createZip(mapOf("assets/jump.svg" to "<svg/>".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage(noJsonZip)
        }

        assertThrows(IllegalArgumentException::class.java) {
            storage.importPackage("""{"info":{"name":{"default":"Old"}},"layers":[],"editorVersion":12}""".toByteArray())
        }
    }

    @Test fun renamesDirectoryWithoutModifyingJsonAndDeletesCleanly() {
        val dir = tempDir.newFolder()
        val storage = createStorage(dir)
        val originalRaw = builtInLayoutBytes()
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
        val storage = createStorage(dir)
        val expectedLayout = AclLayoutSerializer.decode(builtInLayoutBytes().toString(Charsets.UTF_8))

        val all = storage.listAll()
        assertEquals(2, all.size)
        val broken = all.first { it.id == "broken-pack" }
        assertFalse(broken.valid)
        assertNotNull(broken.errorMessage)

        val fallback = storage.loadResolved("broken-pack")
        assertTrue(fallback.builtIn)
        assertEquals(BUILTIN_LAYOUT_ID, fallback.id)
        assertEquals(expectedLayout, fallback.layout)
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
