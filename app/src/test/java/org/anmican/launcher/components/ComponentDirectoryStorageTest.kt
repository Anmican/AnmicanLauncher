package org.anmican.launcher.components

import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.storage.ComponentDirectoryStorage


import org.anmican.launcher.components.jre.JreStorage

import org.anmican.launcher.jre.*

import java.nio.file.Files
import kotlin.test.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComponentDirectoryStorageTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun interruptedFinalDirectoryIsHiddenAndCanBeRecovered() {
        val root = temporary.root.toPath()
        val home = Files.createDirectory(root.resolve("runtime"))
        Files.createFile(home.resolve(".importing"))
        Files.writeString(home.resolve("partial"), "interrupted")
        assertTrue(JreStorage(root).installedIds().isEmpty())
        ComponentDirectoryStorage(home).create { directory ->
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
            ComponentDirectoryStorage(home).create { Files.writeString(it.resolve("partial"), "partial"); error("failed") }
        }
        assertFalse(Files.exists(home))
        assertEquals("keep", Files.readString(existing.resolve("data")))
        assertFailsWith<IllegalStateException> { ComponentDirectoryStorage(existing).create { error("must not run") } }
        assertEquals("keep", Files.readString(existing.resolve("data")))
    }
}
