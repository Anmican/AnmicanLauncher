package org.anmican.launcher.version

import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.version.loader.Fabric
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VersionDeletionTest : org.anmican.launcher.StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `deleting an incomplete instance removes its data and preserves shared files and other instances`() {
        val root = temporary.root.toPath()
        val instance = InstanceManager(root).createEmpty("Fabric 测试").directory
        Files.createDirectories(instance.resolve("saves/world"))
        Files.write(instance.resolve("saves/world/level.dat"), byteArrayOf(1))
        Files.write(instance.resolve("Fabric 测试.jar.part"), byteArrayOf(2))
        val other = InstanceManager(root).createEmpty("原版").directory
        Files.write(other.resolve("options.txt"), byteArrayOf(3))
        val library = root.resolve("libraries/shared.jar")
        val asset = root.resolve("assets/indexes/34.json")
        Files.createDirectories(library.parent)
        Files.createDirectories(asset.parent)
        Files.write(library, byteArrayOf(4))
        Files.write(asset, byteArrayOf(5))

        val manager = InstanceManager(root)
        val target = manager.get("Fabric 测试")
        kotlinx.coroutines.runBlocking {
            manager.delete(target)
            assertFailsWith<IllegalStateException> { manager.delete(target) }
        }

        assertFalse(Files.exists(instance))
        assertEquals(listOf<Byte>(3), Files.readAllBytes(other.resolve("options.txt")).toList())
        assertEquals(listOf<Byte>(4), Files.readAllBytes(library).toList())
        assertEquals(listOf<Byte>(5), Files.readAllBytes(asset).toList())
    }

    @Test fun `deletion rejects paths outside the instance directory`() {
        val root = temporary.root.toPath()
        for (name in listOf("..", ".", "../libraries", "a/b", "a\\b", "")) {
            assertFailsWith<IllegalArgumentException> { InstanceManager(root).instanceDir(name) }
        }
        assertTrue(Files.isDirectory(root))
    }

}
