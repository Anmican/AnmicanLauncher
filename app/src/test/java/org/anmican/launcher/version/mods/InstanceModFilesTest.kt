/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.StringResourceTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstanceModFilesTest : StringResourceTest() {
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

    @Test
    fun enablesOneVersionPerModIdAndDisablesPeersOnImport() {
        val instance = temporary.newFolder("modid").toPath()
        val files = InstanceModFiles(instance)
        val v1 = jar(
            temporary.root.toPath().resolve("sodium-1.jar"),
            "fabric.mod.json" to """{"id":"sodium","name":"Sodium","version":"0.6.0"}""",
        )
        val v2 = jar(
            temporary.root.toPath().resolve("sodium-2.jar"),
            "fabric.mod.json" to """{"id":"sodium","name":"Sodium","version":"0.6.5"}""",
        )
        files.importJar("sodium-0.6.0.jar") { Files.newInputStream(v1) }
        files.importJar("sodium-0.6.5.jar") { Files.newInputStream(v2) }

        val afterImport = files.listInstalled()
        assertEquals(1, afterImport.count { it.enabled })
        assertEquals("sodium-0.6.5.jar", afterImport.single { it.enabled }.jarName)
        assertEquals("sodium-0.6.0.jar.disabled", afterImport.single { !it.enabled }.filename)

        val groups = groupInstalledMods(afterImport)
        assertEquals(1, groups.size)
        assertEquals("sodium", groups.single().modId)
        assertFalse(groups.single().hasConflict)

        val oldVersion = afterImport.single { !it.enabled }.file
        files.enableExclusively(oldVersion, afterImport.map { it.file })
        val afterSwitch = files.listInstalled()
        assertEquals("sodium-0.6.0.jar", afterSwitch.single { it.enabled }.jarName)
        assertEquals("sodium-0.6.5.jar.disabled", afterSwitch.single { !it.enabled }.filename)

        files.disableAll(afterSwitch.map { it.file })
        assertTrue(files.list().none { it.enabled })
    }

    @Test
    fun parsesFabricAndNeoforgeMetadataAndDetectsGroupConflicts() {
        val fabric = parseFabricMetadata(
            """{"id":"iris","name":"Iris Shaders","version":"1.8.0","description":"Shaders mod","icon":{"64":"icon64.png","128":"icon128.png"}}"""
        )
        assertEquals("iris", fabric.modId)
        assertEquals("Iris Shaders", fabric.name)
        assertEquals("1.8.0", fabric.version)
        assertEquals("Shaders mod", fabric.description)
        assertEquals("icon128.png", fabric.iconPath)

        val toml = """
            modLoader="javafml"
            [[mods]]
            modId="jei"
            version="${'$'}{file.jarVersion}"
            displayName="Just Enough Items"
            logoFile="logo.png"
            description='''
            Item viewer mod.
            '''
        """.trimIndent()
        val neoforge = parseModsTomlMetadata(toml, manifestVersion = "19.21.0")
        assertEquals("jei", neoforge.modId)
        assertEquals("Just Enough Items", neoforge.name)
        assertEquals("19.21.0", neoforge.version)
        assertEquals("Item viewer mod.", neoforge.description)
        assertEquals("logo.png", neoforge.iconPath)

        val conflicting = groupInstalledMods(
            listOf(
                InstalledMod(LocalMod("a-1.jar"), LocalModMetadata(modId = "a", name = "Mod A", version = "1.0")),
                InstalledMod(LocalMod("a-2.jar"), LocalModMetadata(modId = "a", name = "Mod A", version = "2.0")),
            )
        )
        assertEquals(1, conflicting.size)
        assertTrue(conflicting.single().hasConflict)
    }

    @Test
    fun fileStateChangesAreIdempotentAndIgnoreStalePeers() {
        val instance = temporary.newFolder("idempotent").toPath()
        val files = InstanceModFiles(instance)
        val v1 = jar(
            temporary.root.toPath().resolve("mod-v1.jar"),
            "fabric.mod.json" to """{"id":"demo","name":"Demo","version":"1.0"}""",
        )
        files.importJar("demo-1.0.jar") { Files.newInputStream(v1) }
        val enabled = LocalMod("demo-1.0.jar")
        val disabled = LocalMod("demo-1.0.jar.disabled")

        files.setEnabled(enabled, false)
        // Stale caller repeating the same disable should be a no-op, not "file missing".
        files.setEnabled(enabled, false)
        assertEquals(listOf(disabled), files.list())

        val stalePeer = LocalMod("missing-peer.jar")
        files.enableExclusively(disabled, listOf(stalePeer, disabled))
        assertEquals(listOf(enabled), files.list())

        files.disableAll(listOf(enabled, stalePeer))
        assertEquals(listOf(disabled), files.list())

        files.remove(disabled)
        files.remove(disabled)
        assertTrue(files.list().isEmpty())
    }

    private fun jar(path: Path, vararg entries: Pair<String, String>): Path {
        val contents = if (entries.isEmpty()) arrayOf("fabric.mod.json" to "{}") else entries
        ZipOutputStream(Files.newOutputStream(path)).use { zip ->
            for ((name, body) in contents) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.encodeToByteArray())
            }
        }
        return path
    }
}
