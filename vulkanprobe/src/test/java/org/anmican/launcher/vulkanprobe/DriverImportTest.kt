package org.anmican.launcher.vulkanprobe


import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class DriverImportTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun directImportLeavesNoPartFileAndCleansFailedCopy() {
        val output = temp.root.resolve("new/driver.so")
        ProbeDriverImport.copy(elf().inputStream(), output, direct = true)
        assertTrue(output.isFile)
        assertFalse(output.resolveSibling("driver.so.part").exists())
        assertThrows(IllegalArgumentException::class.java) {
            ProbeDriverImport.copy(
                elf().inputStream(),
                output,
                direct = true
            )
        }
        assertArrayEquals(elf(), output.readBytes())
        val failed = temp.root.resolve("failed/driver.so")
        assertThrows(IllegalArgumentException::class.java) {
            ProbeDriverImport.copy(
                byteArrayOf(
                    1,
                    2
                ).inputStream(), failed, direct = true
            )
        }
        assertFalse(failed.exists())
    }

    private fun elf() = ByteArray(64).apply {
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(this)
        this[16] = 3; this[18] = 0xb7.toByte()
    }

    @Test
    fun `import preserves arm64 shared object and reports its hash`() {
        val bytes = elf()
        val output = temp.root.resolve("driver/libvulkan_candidate.so")
        val hash = ProbeDriverImport.copy(bytes.inputStream(), output)
        assertArrayEquals(bytes, output.readBytes())
        assertEquals(
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }, hash
        )
    }

    @Test
    fun `reject wrong ABI archive and truncated binary without replacing existing driver`() {
        val output = temp.newFile("driver.so").apply { writeText("existing") }
        val candidates = listOf(
            elf().apply { this[18] = 40 },
            elf().apply { this[16] = 2 },
            elf().copyOf(63),
            byteArrayOf(0x50, 0x4b),
            ByteArray(64),
        )
        candidates.forEach { bytes ->
            assertThrows(IllegalArgumentException::class.java) {
                ProbeDriverImport.copy(
                    bytes.inputStream(),
                    output
                )
            }
            assertEquals("existing", output.readText())
            assertFalse(temp.root.resolve("driver.so.part").exists())
        }
    }
}
