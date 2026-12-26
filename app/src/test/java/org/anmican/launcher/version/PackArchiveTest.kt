/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.version.mods.ModDownload
import org.anmican.launcher.version.mods.ModrinthFileMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackArchiveTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private val sampleSha1 = "a".repeat(40)
    private val sampleSha512 = "b".repeat(128)

    @Test fun packPathValidatesRelativePaths() {
        val root = temporary.newFolder("instance").toPath().normalize()
        assertEquals(root.resolve("mods/foo.jar"), packPath(root, "mods/foo.jar"))
        assertEquals(root.resolve("options.txt"), packPath(root, "options.txt"))

        for (bad in listOf("", " ", "../evil.jar", "mods/../../evil.jar", "mods\\foo.jar", "C:/foo.jar", "/etc/passwd", "mods//foo.jar", "mods/./foo.jar")) {
            assertThrows("Expected rejection for: $bad", IllegalArgumentException::class.java) {
                packPath(root, bad)
            }
        }
    }

    @Test fun parseMrpackIndexSupportsFabricNeoForgeAndVanilla() {
        val fabric = parseMrpackIndex(
            indexJson(
                dependencies = """{"minecraft":"26.3","fabric-loader":"0.16.10"}""",
                files = """[
                    {
                        "path":"mods/req.jar",
                        "hashes":{"sha1":"$sampleSha1","sha512":"$sampleSha512"},
                        "env":{"client":"required","server":"optional"},
                        "downloads":["https://cdn.modrinth.com/data/x/req.jar"],
                        "fileSize":123
                    },
                    {
                        "path":"mods/opt.jar",
                        "hashes":{"sha1":"$sampleSha1"},
                        "env":{"client":"optional"},
                        "downloads":["https://cdn.modrinth.com/data/y/opt.jar"],
                        "fileSize":456
                    },
                    {
                        "path":"mods/srv.jar",
                        "hashes":{"sha1":"$sampleSha1"},
                        "env":{"client":"unsupported"},
                        "downloads":["https://cdn.modrinth.com/data/z/srv.jar"],
                        "fileSize":789
                    }
                ]""",
            )
        )
        assertEquals("26.3", fabric.minecraftVersion)
        assertEquals("fabric", fabric.loaderId)
        assertEquals("0.16.10", fabric.loaderVersion)
        assertEquals(3, fabric.files.size)
        assertEquals(HashAlgorithm.SHA512, fabric.files[0].preferredHash.algorithm)
        assertEquals(HashAlgorithm.SHA1, fabric.files[1].preferredHash.algorithm)
        assertTrue(fabric.files[0].shouldInclude(includeOptional = false))
        assertTrue(fabric.files[1].shouldInclude(includeOptional = true))
        assertFalse(fabric.files[1].shouldInclude(includeOptional = false))
        assertFalse(fabric.files[2].shouldInclude(includeOptional = true))

        val neoforge = parseMrpackIndex(
            indexJson(dependencies = """{"minecraft":"26.3","neoforge":"21.1.0"}""", files = "[]")
        )
        assertEquals("neoforge", neoforge.loaderId)
        assertEquals("21.1.0", neoforge.loaderVersion)

        val vanilla = parseMrpackIndex(
            indexJson(dependencies = """{"minecraft":"26.3"}""", files = "[]")
        )
        assertNull(vanilla.loaderId)
        assertNull(vanilla.loaderVersion)
    }

    @Test fun parseMrpackIndexRejectsUnsupportedLoadersAndInvalidMetadata() {
        val forgeError = assertThrows(InvalidState::class.java) {
            parseMrpackIndex(indexJson(dependencies = """{"minecraft":"26.3","forge":"47.2.0"}""", files = "[]"))
        }
        assertEquals(R.string.pack_unsupported_loader, forgeError.reason)
        assertEquals("forge", forgeError.arguments.single())

        val quiltError = assertThrows(InvalidState::class.java) {
            parseMrpackIndex(indexJson(dependencies = """{"minecraft":"26.3","quilt-loader":"0.26.0"}""", files = "[]"))
        }
        assertEquals(R.string.pack_unsupported_loader, quiltError.reason)
        assertEquals("quilt-loader", quiltError.arguments.single())

        assertThrows(InvalidState::class.java) {
            parseMrpackIndex(indexJson(formatVersion = 2, dependencies = """{"minecraft":"26.3"}""", files = "[]"))
        }
        assertThrows(InvalidState::class.java) {
            parseMrpackIndex(indexJson(game = "other", dependencies = """{"minecraft":"26.3"}""", files = "[]"))
        }
    }

    @Test fun exportMrpackRoundTripAndOfflineFallback() = runBlocking {
        val root = temporary.newFolder("export-root").toPath()
        val manager = InstanceManager(root)
        val instance = manager.createEmpty("PackTest")
        instance.save(checkNotNull(GameInstance::class.java.getResource("/version/26.3.json")).readText())

        val modsDir = instance.directory.resolve("mods").also(Files::createDirectories)
        val configDir = instance.directory.resolve("config").also(Files::createDirectories)
        val matchedBytes = "matched-mod-bytes".encodeToByteArray()
        val localBytes = "local-mod-bytes".encodeToByteArray()
        val disabledBytes = "disabled-mod-bytes".encodeToByteArray()
        Files.write(modsDir.resolve("matched.jar"), matchedBytes)
        Files.write(modsDir.resolve("local.jar"), localBytes)
        Files.write(modsDir.resolve("off.jar.disabled"), disabledBytes)
        Files.writeString(configDir.resolve("sample.toml"), "enabled = true\n")
        Files.writeString(instance.directory.resolve("options.txt"), "lang:en_us\n")
        Files.write(instance.directory.resolve("servers.dat"), byteArrayOf(1, 2, 3))

        val matchedSha1 = HashAlgorithm.SHA1.hexOf(matchedBytes)
        val matchedSha512 = HashAlgorithm.SHA512.hexOf(matchedBytes)

        val onlineOut = ByteArrayOutputStream()
        exportMrpack(instance, onlineOut, identify = { hashes ->
            assertTrue(matchedSha1 in hashes)
            mapOf(
                matchedSha1 to ModrinthFileMatch(
                    projectId = "proj-1",
                    id = "ver-1",
                    number = "1.0.0",
                    files = listOf(
                        ModDownload(
                            filename = "matched.jar",
                            url = "https://cdn.modrinth.com/data/proj-1/versions/ver-1/matched.jar",
                            size = matchedBytes.size.toLong(),
                            primary = true,
                            hashes = mapOf("sha1" to matchedSha1, "sha512" to matchedSha512),
                        )
                    ),
                )
            )
        })
        val onlineZip = readZip(onlineOut.toByteArray())
        val indexText = onlineZip["modrinth.index.json"]?.decodeToString()
        assertNotNull(indexText)
        val parsed = parseMrpackIndex(checkNotNull(indexText))
        assertEquals("PackTest", parsed.name)
        assertEquals(1, parsed.files.size)
        assertEquals("mods/matched.jar", parsed.files[0].path)
        assertEquals(matchedSha512, parsed.files[0].sha512)
        assertTrue("overrides/mods/local.jar" in onlineZip)
        assertTrue("overrides/config/sample.toml" in onlineZip)
        assertTrue("overrides/options.txt" in onlineZip)
        assertTrue("overrides/servers.dat" in onlineZip)
        assertFalse("overrides/mods/matched.jar" in onlineZip)
        assertFalse("overrides/mods/off.jar.disabled" in onlineZip)

        val offlineOut = ByteArrayOutputStream()
        exportMrpack(instance, offlineOut, identify = { error("offline") })
        val offlineZip = readZip(offlineOut.toByteArray())
        val offlineIndex = parseMrpackIndex(checkNotNull(offlineZip["modrinth.index.json"]).decodeToString())
        assertTrue(offlineIndex.files.isEmpty())
        assertTrue("overrides/mods/matched.jar" in offlineZip)
        assertTrue("overrides/mods/local.jar" in offlineZip)
        assertFalse("overrides/mods/off.jar.disabled" in offlineZip)
    }

    private fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) out[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return out
    }

    private fun indexJson(
        formatVersion: Int = 1,
        game: String = "minecraft",
        dependencies: String,
        files: String,
    ): String = """
        {
            "formatVersion": $formatVersion,
            "game": "$game",
            "versionId": "1.0.0",
            "name": "Test Pack",
            "files": $files,
            "dependencies": $dependencies
        }
    """.trimIndent()
}
