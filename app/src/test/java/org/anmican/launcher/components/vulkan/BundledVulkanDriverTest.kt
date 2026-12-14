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

class BundledVulkanDriverTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private val entryName = "assets/libvulkan_freedreno.so"
    private val driverBytes = "abc".toByteArray()
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun bundledDriverUsesOwningApkAndHashesItsEntry() {
        val base = apk("base.apk")
        val split = apk("split.apk", driverBytes)

        assertNull(BundledVulkanDriver.find(listOf(base)))
        val driver = checkNotNull(BundledVulkanDriver.find(listOf(base, split)))
        assertEquals(BundledVulkanDriver.DriverInfo(digest, driverBytes.size.toLong()), driver.inspect())
        assertEquals("${split.absolutePath}!/$entryName", driver.linkerPath)
    }

    @Test fun bundledDriverRejectsCompressionAndMismatchedDigest() {
        val compressed = apk("compressed.apk", driverBytes, stored = false)
        assertThrows(IllegalStateException::class.java) { BundledVulkanDriver.find(listOf(compressed)) }

        val changed = apk("changed.apk", "changed".toByteArray())
        val driver = checkNotNull(BundledVulkanDriver.find(listOf(changed)))
        assertThrows(IllegalStateException::class.java) { driver.inspect() }
    }

    private fun apk(name: String, bytes: ByteArray? = null, stored: Boolean = true): File {
        val apk = temporary.newFile(name)
        ZipOutputStream(apk.outputStream()).use { zip ->
            if (bytes != null) {
                val entry = ZipEntry(entryName)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("$entryName.sha256"))
                zip.write(digest.toByteArray())
                zip.closeEntry()
            }
        }
        return apk
    }
}
