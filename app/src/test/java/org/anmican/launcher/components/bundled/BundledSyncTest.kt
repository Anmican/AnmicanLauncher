package org.anmican.launcher.components.bundled

import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BundledSyncTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun parsesManifestJsonAndHandlesMissingSections() {
        val full = BundledManifest.parse(
            """
            {
              "jre": [{"id": "jre25", "name": "JRE 25", "asset": "jre/jre25.tar.zst", "sha256": "aaa"}],
              "natives": [{"id": "lwjgl.zip", "asset": "natives/lwjgl.zip", "sha256": "bbb"}],
              "vulkan": [{"id": "turnip", "name": "Turnip", "asset": "libvulkan_freedreno.so", "version": "ccc"}]
            }
            """.trimIndent(),
        )
        assertEquals(1, full.jre.size)
        assertEquals("jre25", full.jre.single().id)
        assertEquals("lwjgl.zip", full.natives.single().id)
        assertEquals("turnip", full.vulkan.single().id)

        val empty = BundledManifest.parse("{}")
        assertTrue(empty.jre.isEmpty())
        assertTrue(empty.natives.isEmpty())
        assertTrue(empty.vulkan.isEmpty())
    }

    @Test fun syncSkipsUnchangedEntriesUpdatesChangedAndDeletesStale() {
        val root = temporary.newFolder().toPath()
        val unpacked = mutableListOf<String>()

        // Initial sync unpacks both entries.
        val first = BundledSync.syncEntries(
            stagingRoot = root,
            expected = mapOf("a" to "sha-a1", "b" to "sha-b1"),
            isHealthy = { Files.isRegularFile(root.resolve(it).resolve("ok")) },
            unpack = { id, target ->
                unpacked += id
                Files.createDirectories(target)
                Files.writeString(target.resolve("ok"), id)
            },
        )
        assertEquals(setOf("a", "b"), first)
        assertEquals(listOf("a", "b"), unpacked)

        // Second sync with identical digests does zero unpacking.
        unpacked.clear()
        val second = BundledSync.syncEntries(
            stagingRoot = root,
            expected = mapOf("a" to "sha-a1", "b" to "sha-b1"),
            isHealthy = { Files.isRegularFile(root.resolve(it).resolve("ok")) },
            unpack = { id, _ -> unpacked += id },
        )
        assertTrue(second.isEmpty())
        assertTrue(unpacked.isEmpty())

        // Changing only "a" and removing "b" unpacks only "a" and deletes "b".
        Files.createDirectories(root.resolve(".staging-leftover"))
        val third = BundledSync.syncEntries(
            stagingRoot = root,
            expected = mapOf("a" to "sha-a2"),
            isHealthy = { Files.isRegularFile(root.resolve(it).resolve("ok")) },
            unpack = { id, target ->
                unpacked += id
                Files.createDirectories(target)
                Files.writeString(target.resolve("ok"), "v2")
            },
        )
        assertEquals(setOf("a"), third)
        assertEquals(listOf("a"), unpacked)
        assertTrue(Files.isDirectory(root.resolve("a")))
        assertEquals("v2", Files.readString(root.resolve("a/ok")))
        assertFalse(Files.exists(root.resolve("b")))
        assertFalse(Files.exists(root.resolve(".staging-leftover")))
    }

    @Test fun unhealthyEntryIsReunpackedEvenIfDigestMatches() {
        val root = temporary.newFolder().toPath()
        BundledSync.syncEntries(
            stagingRoot = root,
            expected = mapOf("a" to "sha-a1"),
            isHealthy = { Files.isRegularFile(root.resolve(it).resolve("ok")) },
            unpack = { _, target ->
                Files.createDirectories(target)
                Files.writeString(target.resolve("ok"), "ok")
            },
        )
        Files.delete(root.resolve("a/ok"))

        val repaired = BundledSync.syncEntries(
            stagingRoot = root,
            expected = mapOf("a" to "sha-a1"),
            isHealthy = { Files.isRegularFile(root.resolve(it).resolve("ok")) },
            unpack = { _, target ->
                Files.createDirectories(target)
                Files.writeString(target.resolve("ok"), "repaired")
            },
        )
        assertEquals(setOf("a"), repaired)
        assertEquals("repaired", Files.readString(root.resolve("a/ok")))
    }
}
