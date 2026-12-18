package org.anmican.launcher.components.vulkan

import org.anmican.launcher.StringResourceTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VulkanDriverStorageTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun failedImportRollsBackAndExistingDriverIsNotOverwritten() {
        val storage = VulkanDriverStorage(temporary.root)
        val bytes = ByteArray(64).apply {
            byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(this)
            this[16] = 3; this[18] = 0xb7.toByte()
        }
        storage.importStream(bytes.inputStream(), "existing")
        assertThrows(IllegalStateException::class.java) {
            storage.importStream(bytes.inputStream(), "existing")
        }
        assertThrows(IllegalArgumentException::class.java) {
            storage.importStream(byteArrayOf(1, 2).inputStream(), "broken")
        }
        assertFalse(storage.file("broken").exists())
        assertEquals(temporary.root.resolve("vulkan/existing.so"), storage.file("existing"))
        assertArrayEquals(bytes, storage.file("existing").readBytes())
        assertFalse(storage.file("existing").parentFile!!.resolve(".importing").exists())
    }

    @Test fun legacyDriverStillLoadsAndCanBeRemoved() {
        val storage = VulkanDriverStorage(temporary.root)
        val directory = temporary.newFolder("vulkan", "legacy")
        val file = directory.resolve("driver.so").apply { writeText("old") }
        assertEquals(file, storage.file("legacy"))
        storage.remove("legacy")
        assertFalse(directory.exists())
    }

    @Test fun invalidIdsCannotEscapeDriverDirectory() {
        val storage = VulkanDriverStorage(temporary.root)
        listOf("", "..", "../outside", "a/b", "a\\b", "C:\\outside").forEach { id ->
            assertThrows(IllegalArgumentException::class.java) { storage.file(id) }
            assertThrows(IllegalArgumentException::class.java) { storage.remove(id) }
        }
    }
}
