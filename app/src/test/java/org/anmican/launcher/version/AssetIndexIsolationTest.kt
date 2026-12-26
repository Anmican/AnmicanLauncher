package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.testPlan
import org.anmican.launcher.version.files.ResourceCategory
import org.anmican.launcher.version.files.ResourceProblemKind
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.files.summaryTitle
import org.anmican.launcher.version.loader.VersionJsonMerge
import org.anmican.launcher.version.metadata.VersionJson
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AssetIndexIsolationTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    private val oldIndex = """{"objects":{}}"""
    private val newIndex = """{"objects":{} }"""

    private fun versionText(index: String, legacyAssets: String = "different-legacy-name"): String = """
        {
          "id": "26.3",
          "type": "release",
          "mainClass": "net.minecraft.client.main.Main",
          "javaVersion": { "majorVersion": 25 },
          "assets": "$legacyAssets",
          "assetIndex": {
            "id": "34",
            "sha1": "${Sha1.hex(index.toByteArray())}",
            "size": ${index.toByteArray().size},
            "url": "https://example.invalid/34.json"
          },
          "downloads": {
            "client": {
              "sha1": "${Sha1.hex("jar".toByteArray())}",
              "size": 3,
              "url": "https://example.invalid/client.jar"
            }
          },
          "libraries": [],
          "arguments": {
            "game": ["--assetIndex", "${'$'}{assets_index_name}"]
          }
        }
    """.trimIndent()

    private fun save(root: Path, name: String, text: String, index: String): VersionJson {
        InstanceManager(root).createEmpty(name).directory
        val instance = InstanceManager(root).get(name)
        instance.save(text)
        VersionFileResolver.plan(instance.files(), includeAssets = true).targets.forEach {
            val file = root.resolve(it.destination)
            Files.createDirectories(file.parent)
            Files.write(file, (if (file.fileName.toString().endsWith(".json")) index else "jar").toByteArray())
        }
        return instance.requireVersion()
    }

    @Test fun `vanilla and Fabric with different revisions of the same index remain ready`() {
        val root = temporary.root.toPath()
        val vanilla = save(root, "vanilla", versionText(oldIndex), oldIndex)
        val modded = save(root, "fabric", versionText(newIndex), newIndex)
        val fabric = InstanceManager(root).get("fabric")
        val base = fabric.readVersionJson()
        val overlay = VersionJson.parseRaw("""{"inheritsFrom":"26.3",
            "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient"}""")
        fabric.save(VersionJsonMerge.merge(base, overlay))
        assertNotEquals(vanilla.assetIndexName(), modded.assetIndexName())
        for (name in listOf("vanilla", "fabric")) {
            assertNotNull(InstanceManager(root).installation(name))
            val loaded = assertNotNull(InstanceManager(root).get(name).requireVersion())
            val launch = testPlan(ResolvedGameVersion.forInstance(InstanceManager(root).get(name), root.resolve("natives")))
            assertEquals(listOf("--assetIndex", loaded.assetIndex!!.sha1, "--width", "2176", "--height", "1080", "--graphicsBackend", "vulkan"), launch.gameArgs)
        }
        // Repairing/replacing one index cannot change the other instance's readiness.
        Files.write(root.resolve("assets/indexes/${modded.assetIndexName()}.json"), newIndex.toByteArray())
        assertNotNull(InstanceManager(root).installation("vanilla"))
        assertEquals(vanilla.assetIndexName(), VersionJson.parse(versionText(oldIndex, legacyAssets = "other")).assetIndexName())
    }

    @Test fun `corrupted asset index is verified separately from installed metadata`() {
        val root = temporary.root.toPath()
        val version = save(root, "vanilla", versionText(oldIndex), oldIndex)
        assertNotNull(InstanceManager(root).installation("vanilla"))
        Files.write(root.resolve("assets/indexes/${version.assetIndexName()}.json"), oldIndex.replace("objects", "wrongxx").toByteArray())
        assertNotNull(InstanceManager(root).installation("vanilla"))
        assertNull(VersionResources.readAssetIndex(root, version.assetIndexName()!!, version.assetIndex!!.sha1))
    }

    @Test fun `launch verification reports missing or corrupted assets without repairing them`() = runBlocking {
        val root = temporary.root.toPath()
        val asset = "data".toByteArray()
        val hash = Sha1.hex(asset)
        val index = """{"objects":{"example":{"hash":"$hash","size":${asset.size}}}}"""
        save(root, "vanilla", versionText(index), index)
        val instance = InstanceManager(root).get("vanilla")
        val path = root.resolve("assets/objects/${hash.take(2)}/$hash")

        val missing = assertFailsWith<ResourceVerificationException> { VersionResources.verify(instance.files()) }
        assertContains(missing.message.orEmpty(), path.fileName.toString())
        assertEquals(ResourceCategory.ASSETS, missing.issues.single().category)
        assertEquals(ResourceProblemKind.MISSING, missing.issues.single().kind)
        assertEquals("example", missing.issues.single().displayName)
        assertEquals(appString(R.string.resource_issue_title, appString(R.string.game_assets), appString(R.string.missing)), missing.issues.summaryTitle())
        assertFalse(Files.exists(path))

        Files.createDirectories(path.parent)
        Files.write(path, "oops".toByteArray())
        val damaged = assertFailsWith<ResourceVerificationException> { VersionResources.verify(instance.files()) }
        assertEquals(appString(R.string.sha1_mismatch), damaged.issues.single().reason)
        assertEquals(ResourceProblemKind.CORRUPTED, damaged.issues.single().kind)
        assertEquals(appString(R.string.resource_issue_title, appString(R.string.game_assets), appString(R.string.damaged)), damaged.issues.summaryTitle())
        assertEquals("oops", Files.readString(path))

        Files.write(path, asset)
        VersionResources.verify(instance.files())
        assertFalse(Files.exists(instance.directory.resolve("options.txt")))
    }

    @Test fun `launch verification collects all missing and corrupted issues with logical names`() = runBlocking {
        val root = temporary.root.toPath()
        val firstAsset = "first".toByteArray()
        val secondAsset = "second".toByteArray()
        val firstHash = Sha1.hex(firstAsset)
        val secondHash = Sha1.hex(secondAsset)
        val index = """{"objects":{"minecraft/lang/zh_cn.json":{"hash":"$firstHash","size":${firstAsset.size}},"minecraft/sounds/a.ogg":{"hash":"$firstHash","size":${firstAsset.size}},"minecraft/textures/block/stone.png":{"hash":"$secondHash","size":${secondAsset.size}}}}"""
        save(root, "vanilla", versionText(index), index)
        val instance = InstanceManager(root).get("vanilla")

        // Corrupt the second asset while the shared first asset remains missing.
        val secondPath = root.resolve("assets/objects/${secondHash.take(2)}/$secondHash")
        Files.createDirectories(secondPath.parent)
        Files.write(secondPath, "bad".toByteArray())

        val assetError = assertFailsWith<ResourceVerificationException> { VersionResources.verify(instance.files()) }
        assertEquals(2, assetError.issues.size)
        assertEquals(appString(R.string.resource_issue_title, appString(R.string.game_assets), appString(R.string.missing_or_damaged)), assetError.issues.summaryTitle())
        assertEquals(
            setOf(appString(R.string.and_others_total, "minecraft/lang/zh_cn.json", 2), "minecraft/textures/block/stone.png"),
            assetError.issues.map { it.displayName }.toSet(),
        )

        // Delete client jar too so issues span multiple categories.
        Files.delete(instance.files().clientPath.let { root.resolve(it) })
        Files.write(secondPath, secondAsset)
        val mixedError = assertFailsWith<ResourceVerificationException> { VersionResources.verify(instance.files()) }
        assertEquals(appString(R.string.resource_issue_title, appString(R.string.game_files), appString(R.string.missing)), mixedError.issues.summaryTitle())
        assertEquals(setOf(ResourceCategory.CLIENT, ResourceCategory.ASSETS), mixedError.issues.map { it.category }.toSet())
    }
}
