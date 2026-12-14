package org.anmican.launcher.components

import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardOpenOption.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.launcher.utils.FileLease
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComponentLockTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun sharedUsersBlockDeletionUntilLastReaderCloses() {
        val home = temporary.root.toPath().resolve("java")
        val storage = ComponentStorage(home)
        storage.createDirectory { Files.writeString(it.resolve("data"), "keep") }
        val first = storage.acquireUse()
        val second = storage.acquireUse()
        try {
            assertBusy { storage.remove() }
            first.close()
            first.close() // Idempotent close must not release the second reader.
            assertBusy { storage.remove() }
            assertTrue(Files.exists(home.resolve("data")))
        } finally { first.close(); second.close() }
        storage.remove()
        assertFalse(Files.exists(home))
    }

    @Test fun exclusiveLeaseBlocksBothReadersAndWritersAndReleasesOnFailure() {
        val lock = temporary.root.toPath().resolve("lock")
        try {
            FileLease.acquire(lock, false, "busy").use {
                assertBusy { FileLease.acquire(lock, true, "busy") }
                assertBusy { FileLease.acquire(lock, false, "busy") }
                error("abort")
            }
        } catch (_: IllegalStateException) { }
        FileLease.acquire(lock, true, "busy").use { }
    }

    @Test fun leasesHoldARealOperatingSystemFileLock() {
        val lock = temporary.root.toPath().resolve("lock")
        FileLease.acquire(lock, true, "busy").use {
            FileChannel.open(lock, CREATE, READ, WRITE).use { channel ->
                try {
                    val acquired = channel.tryLock()
                    acquired?.release()
                    assertNull(acquired)
                } catch (_: OverlappingFileLockException) { /* Same JVM sees the live OS lock. */ }
            }
        }
        FileChannel.open(lock, READ, WRITE).use { channel -> channel.tryLock().use { assertNotNull(it) } }
    }

    private fun assertBusy(action: () -> Unit) {
        try { action(); fail("Expected a busy component") } catch (_: org.anmican.launcher.utils.FileLeaseBusyException) { }
    }
}
