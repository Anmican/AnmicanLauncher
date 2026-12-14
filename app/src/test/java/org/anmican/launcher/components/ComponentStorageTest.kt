package org.anmican.launcher.components

import java.nio.file.Files
import kotlin.test.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.launcher.jre.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComponentStorageTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun interruptedFinalDirectoryCanBeRecovered() {
        val root = temporary.root.toPath()
        val home = Files.createDirectory(root.resolve("runtime"))
        Files.createFile(home.resolve(".importing"))
        Files.writeString(home.resolve("partial"), "interrupted")
        ComponentStorage(home).createDirectory { directory ->
            assertEquals(home, directory)
            assertFalse(Files.exists(directory.resolve("partial")))
            Files.writeString(directory.resolve("complete"), "ok")
        }
        assertFalse(Files.exists(home.resolve(".importing")))
        assertEquals("ok", Files.readString(home.resolve("complete")))
    }
    @Test fun failedImportRemovesOnlyItsOwnDirectory() {
        val root = temporary.root.toPath()
        val existing = Files.createDirectory(root.resolve("existing"))
        Files.writeString(existing.resolve("data"), "keep")
        val home = root.resolve("failed")
        assertFailsWith<IllegalStateException> {
            ComponentStorage(home).createDirectory { Files.writeString(it.resolve("partial"), "partial"); error("failed") }
        }
        assertFalse(Files.exists(home))
        assertEquals("keep", Files.readString(existing.resolve("data")))
        assertFailsWith<IllegalStateException> { ComponentStorage(existing).createDirectory { error("must not run") } }
        assertEquals("keep", Files.readString(existing.resolve("data")))
    }
}
