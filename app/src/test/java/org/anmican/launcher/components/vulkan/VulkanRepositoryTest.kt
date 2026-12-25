package org.anmican.launcher.components.vulkan

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VulkanRepositoryTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun validElf(): ByteArray = ByteArray(128).also { bytes ->
        byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1).copyInto(bytes)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(16, 3) // ET_DYN
        buf.putShort(18, 183) // EM_AARCH64
    }

    @Test fun verifiesAndRemovesImportedDriverAndCleansOrphans() {
        val root = temporary.newFolder().toPath()
        val repo = VulkanRepository(root)
        val id = "test-driver-1"
        val digest = repo.importStream(validElf().inputStream(), id)
        val record = ImportedVulkanRecord(id = id, name = "Custom Turnip", sha256 = digest, sizeBytes = 128L)

        // Write orphan file before load()
        Files.writeString(root.resolve("orphan.so"), "stale")
        Files.createDirectories(root.resolve(".staging-old"))
        val index = """[{"id":"$id","name":"Custom Turnip","sha256":"$digest","sizeBytes":128}]"""
        Files.writeString(root.resolve("index.json"), index)

        val loaded = repo.load()
        assertEquals(listOf(record.copy(importedAt = loaded.single().importedAt)), loaded)
        assertFalse(Files.exists(root.resolve("orphan.so")))
        assertFalse(Files.exists(root.resolve(".staging-old")))
        assertNull(repo.verify(record))

        val renamed = repo.rename(id, "Turnip v2")
        assertEquals("Turnip v2", renamed.single().name)

        // Tampering fails verify
        Files.write(repo.file(id).toPath(), validElf().apply { this[100] = 9 })
        assertNotNull(repo.verify(record))

        val remaining = repo.remove(id)
        assertEquals(emptyList<ImportedVulkanRecord>(), remaining)
        assertFalse(repo.file(id).exists())
    }
}
