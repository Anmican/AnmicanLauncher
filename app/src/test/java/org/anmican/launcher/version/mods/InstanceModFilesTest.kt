/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstanceModFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun managesExistingFilesOnlyInTheSelectedInstance() {
        val instance = temporary.newFolder("first").toPath()
        val other = temporary.newFolder("second").toPath()
        for (dir in listOf(instance, other)) {
            Files.createDirectory(dir.resolve("mods"))
            jar(dir.resolve("mods/example.jar"))
        }
        Files.createDirectory(instance.resolve("mods/folder.jar"))
        Files.writeString(instance.resolve("mods/readme.txt"), "notes")
        val files = InstanceModFiles(instance)

        val original = files.list().single()
        files.setEnabled(original, false)
        val disabled = files.list().single()
        assertFalse(disabled.enabled)
        assertEquals("example.jar", disabled.jarName)
        files.setEnabled(disabled, true)
        files.remove(files.list().single())

        assertTrue(files.list().isEmpty())
        assertTrue(Files.exists(other.resolve("mods/example.jar")))
    }

    @Test
    fun refusesToReplaceDisabledModOrPublishInvalidJar() {
        val instance = temporary.newFolder().toPath()
        val files = InstanceModFiles(instance)
        val input = jar(temporary.root.toPath().resolve("source.jar"))
        files.importJar("installed.jar") { Files.newInputStream(input) }
        files.setEnabled(files.list().single(), false)
        val invalid = Files.writeString(instance.resolve("invalid.txt"), "not an archive")

        assertFailsWith<IllegalStateException> {
            files.importJar("INSTALLED.jar") { Files.newInputStream(input) }
        }
        assertFailsWith<java.util.zip.ZipException> {
            files.publish("broken.jar", invalid)
        }
        assertFailsWith<IllegalArgumentException> {
            files.importJar("../outside.jar") { Files.newInputStream(input) }
        }
        assertEquals(listOf(LocalMod("installed.jar.disabled")), files.list())
    }

    private fun jar(path: java.nio.file.Path): java.nio.file.Path {
        ZipOutputStream(Files.newOutputStream(path)).use {
            it.putNextEntry(ZipEntry("fabric.mod.json"))
            it.write("{}".encodeToByteArray())
        }
        return path
    }
}
