package org.anmican.launcher.components.vulkan

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkVulkanDriverTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun apk(assetPath: String?, stored: Boolean = true): File = temporary.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            if (assetPath != null) {
                val bytes = "fake driver".toByteArray()
                val entry = ZipEntry("assets/$assetPath")
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                } else {
                    entry.method = ZipEntry.DEFLATED
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            } else {
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.closeEntry()
            }
        }
    }

    @Test fun findsUncompressedDriverAcrossSplitApksWithoutSha256() {
        val base = apk(null)
        val split = apk("libvulkan_freedreno.so", stored = true)
        assertNull(ApkVulkanDriver.findLinkerPath(listOf(base), "libvulkan_freedreno.so"))
        val resolved = ApkVulkanDriver.findLinkerPath(listOf(base, split), "libvulkan_freedreno.so")
        assertEquals("${split.absolutePath}!/assets/libvulkan_freedreno.so", resolved)
    }

    @Test fun rejectsCompressedDriverEntry() {
        val compressed = apk("libvulkan_freedreno.so", stored = false)
        assertThrows(IllegalStateException::class.java) {
            ApkVulkanDriver.findLinkerPath(listOf(compressed), "libvulkan_freedreno.so")
        }
    }
}
