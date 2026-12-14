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
        assertFalse(storage.file("broken").parentFile!!.exists())
        assertArrayEquals(bytes, storage.file("existing").readBytes())
        assertFalse(storage.file("existing").parentFile!!.resolve(".importing").exists())
    }

    @Test fun activeDriverCannotBeDeletedUntilReleased() {
        val storage = VulkanDriverStorage(temporary.root)
        val file = storage.file("driver-1")
        file.parentFile!!.mkdirs()
        file.writeText("driver")
        storage.acquireUse("driver-1").use {
            assertThrows(IllegalStateException::class.java) { storage.remove("driver-1") }
            assertTrue(file.isFile)
        }
        storage.remove("driver-1")
        assertFalse(file.parentFile!!.exists())
    }

    @Test fun otherDriverCanBeRemovedWhileOneIsInUse() {
        val storage = VulkanDriverStorage(temporary.root)
        val other = storage.file("driver-2")
        other.parentFile!!.mkdirs()
        other.writeText("driver")
        storage.acquireUse("driver-1").use { storage.remove("driver-2") }
        assertFalse(other.exists())
    }

    @Test fun invalidIdsCannotEscapeDriverDirectory() {
        val storage = VulkanDriverStorage(temporary.root)
        listOf("", "..", "../outside", "a/b", "a\\b", "C:\\outside").forEach { id ->
            assertThrows(IllegalArgumentException::class.java) { storage.file(id) }
            assertThrows(IllegalArgumentException::class.java) { storage.remove(id) }
        }
    }

    @Test fun discoveryFindsOnlyCompleteDriverFilesInManagedDirectories() {
        val storage = VulkanDriverStorage(temporary.root)
        assertTrue(storage.discoverIds().isEmpty())

        val existing = storage.file("manual-driver")
        existing.parentFile!!.mkdirs()
        existing.writeText("driver")
        val pending = storage.file("unfinished")
        pending.parentFile!!.mkdirs()
        pending.writeText("driver")
        pending.parentFile!!.resolve(".importing").createNewFile()
        storage.file("empty").parentFile!!.mkdirs()
        temporary.root.resolve("vulkan/unmanaged.so").writeText("driver")

        assertEquals(listOf("manual-driver"), storage.discoverIds())
        assertTrue(existing.delete())
        assertTrue(storage.discoverIds().isEmpty())
    }
}
