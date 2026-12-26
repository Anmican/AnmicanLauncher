package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.R
import org.anmican.launcher.InvalidState
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.files.VersionFileKind
import org.anmican.launcher.version.files.VersionFileResolver
import org.junit.Assert.*
import org.junit.Test

class VersionJsonTest : StringResourceTest() {
    private fun fixture(root: Path, id: String = "26.3", baseVersion: String = id) {
        val digest = "a".repeat(40)
        val indexHash = org.anmican.launcher.download.Sha1.hex(
            """{"objects":{"test":{"hash":"$digest","size":3}}}""".toByteArray())
        InstanceManager(root).createEmpty(id).save("""{
          "id":"$baseVersion", "type":"release", "arguments":{}, "mainClass":"net.minecraft.client.main.Main", "assets":"test",
          "downloads":{"client":{"url":"https://example.invalid/client", "sha1":"$digest", "size":3}},
          "assetIndex":{"id":"test", "url":"https://example.invalid/index", "sha1":"$indexHash"},
          "libraries":[{"name":"test:library:1", "downloads":{"artifact":{
            "path":"test/library.jar", "url":"https://example.invalid/library", "sha1":"$digest", "size":3
          }}}]
        }""")
    }

    private fun put(root: Path, path: String, text: String) {
        val dest = root.resolve(path)
        Files.createDirectories(dest.parent)
        Files.writeString(dest, text)
    }

    private fun completeFiles(root: Path, name: String) {
        put(root, "versions/$name/$name.jar", "jar")
        put(root, "libraries/test/library.jar", "lib")
        val hash = "a".repeat(40)
        put(root, "assets/indexes/test.json", """{"objects":{"test":{"hash":"$hash","size":3}}}""")
        put(root, "assets/objects/aa/$hash", "obj")
    }

    @Test fun validJsonMarksInstanceInstalledWithoutCheckingResources() {
        val root = Files.createTempDirectory("versions")
        try {
            fixture(root)
            assertEquals(listOf("26.3"), InstanceManager(root).installed().map { it.id })
            completeFiles(root, "26.3")
            Files.delete(root.resolve("libraries/test/library.jar"))
            Files.delete(root.resolve("versions/26.3/26.3.jar"))
            assertNotNull(InstanceManager(root).installation("26.3"))
            assertTrue(InstanceManager(root).scan().versions.single().launchable)
            assertFalse(Files.exists(root.resolve("versions/26.3/installation.json")))

            put(root, "versions/26.3/26.3.json", "{}")
            assertNull(InstanceManager(root).installation("26.3"))
            assertNotNull(InstanceManager(root).scan().versions.single().configurationError)
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun gameDataIsIsolatedAndInvalidMetadataIsIgnored() {
        val root = Files.createTempDirectory("versions")
        try {
            val first = InstanceManager(root).instanceDir("26.3")
            val second = InstanceManager(root).instanceDir("26.4")
            put(first, "options.txt", "lang:zh_cn")
            put(first, "saves/world/level.dat", "world")
            assertFalse(Files.exists(second.resolve("options.txt")))
            assertFalse(Files.exists(second.resolve("saves/world/level.dat")))
            put(root, "versions/26.4/26.4.json", "{")
            assertTrue(InstanceManager(root).installed().isEmpty())
            assertNull(InstanceManager(root).installation("../escape"))
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun customNamesShareMinecraftVersionButKeepTheirOwnClientAndGameData() {
        val root = Files.createTempDirectory("custom-versions")
        try {
            for (name in listOf("原版世界", "测试 世界")) {
                fixture(root, name, "26.3")
                completeFiles(root, name)
            }
            val versions = InstanceManager(root).installed()
            assertEquals(setOf("原版世界", "测试 世界"), versions.map { it.id }.toSet())
            assertTrue(versions.all { it.minecraftVersion?.id == "26.3" })
            val plan = VersionFileResolver.plan(InstanceManager(root).get("原版世界").files())
            assertEquals(Path.of("versions/原版世界/原版世界.jar"),
                plan.byKind(VersionFileKind.CLIENT_JAR).single().destination)
            put(root, "versions/原版世界/options.txt", "lang:zh_cn")
            assertFalse(Files.exists(root.resolve("versions/测试 世界/options.txt")))
            Files.delete(root.resolve("versions/原版世界/原版世界.jar"))
            assertNotNull(InstanceManager(root).installation("原版世界"))
            assertNotNull(InstanceManager(root).installation("测试 世界"))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun existingDirectoryNamesIncludeIncompleteVersionsAndCannotBeOverwritten() {
        val root = Files.createTempDirectory("version-names")
        try {
            val folder = InstanceManager(root).createEmpty("26.3").directory
            put(folder, "options.txt", "lang:en_us")
            val snapshot = InstanceManager(root).scan()
            assertTrue(snapshot.isNameOccupied("26.3"))
            assertEquals(R.string.missing_version_json, (snapshot.versions.single().configurationError as? InvalidState)?.reason)
            assertThrows(InstanceManager.NameOccupiedException::class.java) { InstanceManager(root).createEmpty("26.3") }
            assertEquals("lang:en_us", Files.readString(folder.resolve("options.txt")))
            Files.writeString(root.resolve("versions/reserved"), "file")
            assertTrue(InstanceManager(root).scan().isNameOccupied("RESERVED"))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun renameMovesGameDataAndClientWithoutChangingBaseMetadata() {
        val root = Files.createTempDirectory("rename-version")
        try {
            fixture(root)
            completeFiles(root, "26.3")
            put(root, "versions/26.3/saves/world/level.dat", "world")
            put(root, "versions/26.3/options.txt", "lang:en_us")
            val original = Files.readAllBytes(InstanceManager(root).get("26.3").jsonPath)
            InstanceManager(root).renameFixture("26.3", "我的原版")
            assertFalse(Files.exists(root.resolve("versions/26.3")))
            assertNotNull(InstanceManager(root).installation("我的原版"))
            assertArrayEquals(original, Files.readAllBytes(InstanceManager(root).get("我的原版").jsonPath))
            assertEquals("26.3", InstanceManager(root).get("我的原版").requireVersion().id)
            assertEquals("world", Files.readString(root.resolve("versions/我的原版/saves/world/level.dat")))
            assertEquals("lang:en_us", Files.readString(root.resolve("versions/我的原版/options.txt")))
            InstanceManager(root).createEmpty("占用名称").directory
            assertThrows(InstanceManager.NameOccupiedException::class.java) { InstanceManager(root).renameFixture("我的原版", "占用名称") }
            assertNotNull(InstanceManager(root).installation("我的原版"))
        } finally { root.toFile().deleteRecursively() }
    }

}
