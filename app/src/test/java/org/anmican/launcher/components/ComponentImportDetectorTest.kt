package org.anmican.launcher.components

import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.overlay.io.DirectoryControlPackSource
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ComponentImportDetectorTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private val layout = """{"formatVersion":1,"info":{"name":"Touch controls"},"widgets":[]}""".encodeToByteArray()

    @Test
    fun detectsLayoutJsonAndWrappedLayoutZip() {
        val detector = detector()
        assertEquals(listOf(ComponentImportKind.LAYOUT), detector.detect(layout.inputStream()))
        assertEquals(
            listOf(ComponentImportKind.LAYOUT),
            detector.detect(zip("wrapper/touch.json" to layout).inputStream()),
        )
        assertEquals(emptyList(), detector.detect("""{"unrelated":true}""".byteInputStream()))
    }

    @Test
    fun distinguishesNativePackagesAndPreservesBothMatchesForAnAmbiguousZip() {
        val detector = detector()
        val binary = arm64SharedLibrary()
        val path = "arm64-v8a/libjnidispatch.so"
        val manifest = """
            {"schemaVersion":1,"abi":"arm64-v8a","minAndroidApi":29,"libraries":[{
              "name":"JNA","artifact":"net.java.dev.jna:jna","path":"$path",
              "compatibleVersions":["5.19.1"],"size":${binary.size},"sha256":"${"a".repeat(64)}"
            }]}
        """.trimIndent().encodeToByteArray()
        val nativeEntries = arrayOf("manifest.json" to manifest, path to binary)

        assertEquals(listOf(ComponentImportKind.NATIVES), detector.detect(zip(*nativeEntries).inputStream()))
        assertEquals(emptyList(), detector.detect(zip("manifest.json" to manifest).inputStream()))
        assertEquals(
            listOf(ComponentImportKind.LAYOUT, ComponentImportKind.NATIVES),
            detector.detect(
                zip(*nativeEntries, "layout.json" to layout)
                    .inputStream(),
            ),
        )
        assertFalse(temporary.root.listFiles()!!.any { it.name.startsWith("component-share-") })
    }

    @Test
    fun onlyAcceptsArm64ElfSharedLibrariesAsDriverCandidates() {
        val detector = detector()
        val binary = arm64SharedLibrary()
        assertEquals(listOf(ComponentImportKind.VULKAN), detector.detect(binary.inputStream()))
        binary[18] = 0x3e
        assertEquals(emptyList(), detector.detect(binary.inputStream()))
    }

    private fun detector() = ComponentImportDetector(
        temporary.root.toPath(),
        ControlLayoutStorage(temporary.newFolder(), DirectoryControlPackSource(temporary.newFolder())),
        RuntimeNativePackages(temporary.newFolder().toPath(), 35),
    )

    private fun arm64SharedLibrary(): ByteArray = ByteArray(64).apply {
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(this)
        this[16] = 3
        this[18] = 0xb7.toByte()
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { archive ->
                for ((path, content) in entries) {
                    archive.putNextEntry(ZipEntry(path))
                    archive.write(content)
                    archive.closeEntry()
                }
            }
        }.toByteArray()
}
