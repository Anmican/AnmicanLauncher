package org.anmican.launcher.version

import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.testPlan
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.loader.Fabric
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.loader.VersionJsonMerge
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class FabricLoaderTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()
    private fun resource(name: String) = javaClass.getResource("/version/$name")!!.readText()
    private fun json(text: String) = MinecraftJson.parseToJsonElement(text).jsonObject

    @Test fun `real profile merges all lists Fabric first and preserves unknown fields and inheritance`() {
        val base = json(resource("26.3.json"))
        val profile = json(resource("fabric_profile.json"))
        val merged = VersionJsonMerge.merge(base, profile)
        assertEquals(profile["id"], merged["id"])
        assertEquals(profile["inheritsFrom"], merged["inheritsFrom"])
        assertEquals(profile["time"], merged["time"])
        assertFalse(merged.containsKey("clientVersion"))
        assertEquals(base["downloads"], merged["downloads"])
        assertEquals(JsonArray(profile["libraries"]!!.jsonArray + base["libraries"]!!.jsonArray), merged["libraries"])
        val arguments = merged["arguments"]!!.jsonObject
        assertEquals(JsonArray(profile["arguments"]!!.jsonObject["jvm"]!!.jsonArray +
            base["arguments"]!!.jsonObject["jvm"]!!.jsonArray), arguments["jvm"])
        assertEquals(base["arguments"]!!.jsonObject["hooks"], arguments["hooks"])
        assertEquals(profile["libraries"]!!.jsonArray.first().jsonObject["sha512"],
            merged["libraries"]!!.jsonArray.first().jsonObject["sha512"])
        val instance = InstanceManager(temporary.root.toPath()).create("我的 Fabric")
        instance.save(merged.toString())
        val version = instance.requireVersion()
        assertEquals("26.3", version.minecraftVersion)
        assertEquals("0.20.1", Fabric.version(version))
        assertTrue(version.arguments!!.jvm!!.any { "-DFabricMcEmu= net.minecraft.client.main.Main " in it.values })
        assertNull(version.libraries!!.first().downloads) // Stored formats are untouched.
        val asm = version.libraries.first().artifact()
        assertEquals("org/ow2/asm/asm/9.10.1/asm-9.10.1.jar", asm.path)
        assertEquals("https://maven.fabricmc.net/" + asm.path, asm.url)
        assertEquals(126151L, asm.size)
        assertEquals("ada2141c0cc52ee8f5c48cd5fa4ce0e794f22236", asm.sha1)
        val loader = version.libraries.first { it.name!!.startsWith("net.fabricmc:fabric-loader:") }.artifact()
        assertNull(loader.sha1)
        val launch = testPlan(ResolvedGameVersion.forInstance(instance, temporary.root.toPath()))
        assertEquals(profile["mainClass"]!!.jsonPrimitive.content, launch.mainClass)
        assertTrue(launch.classpath.first().endsWith("asm-9.10.1.jar"))
        assertTrue(launch.classpath.last().endsWith("我的 Fabric.jar"))
        assertEquals(instance.directory.toString(), launch.workingDir)
        assertFalse(Files.exists(instance.directory.resolve(".anmican-fabric")))
        InstanceManager(instance.root).rename(instance.instanceId, "改名")
        assertEquals(merged, json(Files.readString(InstanceManager(instance.root).get("改名").jsonPath)))
    }

    @Test fun `generic merge preserves duplicates null values nested arrays and unknown objects`() {
        val base = json("""{"list":[1,2],"nested":{"list":[3],"keep":true},"value":1,"keep":9,"replace":{}}""")
        val overlay = json("""{"list":[1],"nested":{"list":[4],"new":true},"value":null,"replace":[]}""")
        assertEquals(json("""{"list":[1,1,2],"nested":{"list":[4,3],"keep":true,"new":true},"value":null,"keep":9,"replace":[]}"""),
            VersionJsonMerge.merge(base, overlay))
    }

    @Test fun `loader libraries replace Maven coordinates while retaining classifiers and extensions`() {
        val base = json("""{"libraries":[{"name":"org.example:lib:1"},{"name":"org.example:lib:1:client"},{"name":"org.example:lib:1@zip"}]}""")
        val overlay = json("""{"libraries":[{"name":"org.example:lib:2@jar"},{"name":"org.example:lib:3"}]}""")
        val merged = VersionJsonMerge.merge(base, overlay)
        assertEquals(
            listOf("org.example:lib:2@jar", "org.example:lib:1:client", "org.example:lib:1@zip"),
            merged.getValue("libraries").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content },
        )
    }

    @Test fun `conflicting loader files and wrong inheritance are rejected`() {
        val manager = InstanceManager(temporary.root.toPath())
        val directory = manager.create("分离配置").directory
        Files.writeString(directory.resolve("vanilla.json"), base())
        val fabric = directory.resolve(Fabric.configFileName)
        Files.writeString(fabric, profile().replace("26.3", "26.4"))
        assertEquals("加载器配置与原版版本不匹配", manager.scan().versions.single().configurationError)
        Files.writeString(directory.resolve("neoforge.json"), "{}")
        assertEquals("实例目录包含多个加载器配置", manager.scan().versions.single().configurationError)
    }

    private val jar = "jar".toByteArray()
    private val digest get() = Sha1.hex(jar)
    private val asset = "asset".toByteArray()
    private val assetHash get() = Sha1.hex(asset)
    private val index get() = """{"objects":{"test":{"hash":"$assetHash","size":5}}}"""
    private fun base() = """{
        "id":"26.3","type":"release","mainClass":"net.minecraft.client.main.Main",
        "downloads":{"client":{"url":"https://test.invalid/client.jar","sha1":"$digest","size":3}},
        "assetIndex":{"id":"34","url":"https://test.invalid/index.json","sha1":"${Sha1.hex(index.toByteArray())}"},
        "arguments":{"game":["--gameDir","${'$'}{game_directory}"]},
        "libraries":[{"name":"example:original:1","downloads":{"artifact":{
            "path":"example/original/1/original-1.jar","url":"https://test.invalid/original.jar","sha1":"$digest","size":3}}}]
    }"""
    private fun profile() = """{
        "id":"fabric-loader-0.20.1-26.3","inheritsFrom":"26.3",
        "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
        "arguments":{"jvm":["-DFabricMcEmu= net.minecraft.client.main.Main "],"game":["--fabric"]},
        "libraries":[{"name":"net.fabricmc:fabric-loader:0.20.1","url":"https://maven.fabricmc.net/"}]
    }"""

    @Test fun `install and launch preparation share verification repair and offline reuse`() = runBlocking {
        val requests = ConcurrentLinkedQueue<String>()
        var offline = false
        var remote = base().encodeToByteArray()
        var failClient = false
        val newJar = "rev".encodeToByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            check(!offline) { "Unexpected network request: $url" }
            requests += url
            val bytes = when {
                url.endsWith("/version.json") -> remote
                url.endsWith("/profile/json") -> (if (url.contains("/0.20.2/")) profile().replace("0.20.1", "0.20.2") else profile()).toByteArray()
                url.endsWith(".sha1") -> digest.toByteArray()
                url.endsWith("/index.json") -> index.toByteArray()
                url.endsWith("/$assetHash") -> asset
                url.endsWith("/updated.jar") -> newJar
                url.endsWith(".jar") -> jar
                else -> error("Unexpected URL: $url")
            }
            val code = if (failClient && url.endsWith("/updated.jar")) 503 else 200
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(bytes.toResponseBody()).build()
        }.build()
        val root = temporary.newFolder("files").toPath()
        val custom = temporary.newFolder("instances").toPath()
        val layout = GameDirectory.layout(root, custom.toString())
        val instances = layout.manager()
        val installer = InstanceInstaller(instances, VersionSettingsData())
        assertEquals(root.resolve("versions"), GameDirectory.layout(root, null).versions)
        assertFails { GameDirectory.layout(root, root.resolve("libraries").toString()) }
        fun operation() = DownloadSession(cacheDir = root.resolve("cache"),
            engine = DownloadEngine(client, attempts = 1))
        val summary = VersionManifest.VersionSummary("26.3", "release", "https://test.invalid/version.json",
            sha1 = Sha1.hex(base().toByteArray()))
        assertFails { installer.install(summary, "无效配置", Fabric, "0.0.0", operation()) }
        assertFalse(Files.exists(instances.get("无效配置").jsonPath))
        assertFalse(instances.scan().isNameOccupied("无效配置"))
        assertTrue(installer.install(summary, "模组世界", Fabric, "0.20.1", operation()).ok)
        val instance = instances.get("模组世界")
        assertTrue(Files.isDirectory(instance.directory.resolve("mods")))
        assertEquals("lang:zh_cn\nfullscreen:true\n", Files.readString(instance.directory.resolve("options.txt")))
        val saved = Files.readString(instance.jsonPath)
        assertEquals(base(), saved)
        assertEquals(summary.sha1, instance.vanillaSha1())
        assertEquals("client.jar", instance.clientPath.fileName.toString())
        assertEquals(profile(), Files.readString(instance.directory.resolve(Fabric.configFileName)))
        assertEquals(VersionJsonMerge.merge(json(base()), json(profile())), instance.rawJson)
        val splitPlan = testPlan(ResolvedGameVersion.forInstance(instance, temporary.root.toPath()))
        assertEquals(1, splitPlan.gameArgs.count { it == "--fabric" })
        assertTrue(splitPlan.gameArgs.indexOf("--fabric") < splitPlan.gameArgs.indexOf("--gameDir"))
        assertEquals(1, splitPlan.jvmArgs.count { it.contains("FabricMcEmu") })
        assertNotNull(instances.installation(instance.instanceId))
        assertEquals(custom.resolve(instance.instanceId), instance.directory)
        assertTrue(VersionFileResolver.classpath(instance.files()).contains(instance.clientPath.toString()))
        VersionResources.verify(instance.files())
        requests.clear()
        offline = true
        val reused = installer.repair(instance.instanceId, operation())
        assertTrue(reused.ok)
        assertEquals(0, reused.clientAndLibs.downloadedCount)
        assertTrue(requests.isEmpty())
        assertTrue(installer.installLoader(instance, Fabric, "0.20.1", operation()).ok)
        assertEquals(saved, Files.readString(instance.jsonPath))
        assertTrue(requests.isEmpty())
        offline = false
        // Same length corruption must be detected by SHA-1, not just an existence/size check.
        Files.write(root.resolve(instance.clientPath), "bad".toByteArray())
        val objectPath = root.resolve("assets/objects/${assetHash.take(2)}/$assetHash")
        Files.delete(objectPath)
        assertNotNull(instances.installation(instance.instanceId))
        val result = installer.repair(instance.instanceId, operation())
        assertTrue(result.ok)
        assertEquals(1, result.clientAndLibs.downloadedCount)
        assertContentEquals(jar, Files.readAllBytes(root.resolve(instance.clientPath)))
        assertContentEquals(asset, Files.readAllBytes(objectPath))
        assertTrue(requests.none { it.contains("profile/json") || it.endsWith("version.json") || it.endsWith(".sha1") })
        assertEquals(saved, Files.readString(instance.jsonPath))
        assertTrue(installer.install(summary, "已有原版", operation = operation()).ok)
        val vanilla = instances.get("已有原版")
        requests.clear()
        assertTrue(installer.installLoader(vanilla, Fabric, "0.20.1", operation()).ok)
        assertEquals(Fabric, instances.get(vanilla.instanceId).modLoader)
        assertTrue(installer.installLoader(instance, Fabric, "0.20.2", operation()).ok)
        val upgraded = instances.get(instance.instanceId)
        val overlayPath = upgraded.directory.resolve(Fabric.configFileName)
        val overlay = Files.readAllBytes(overlayPath)
        assertEquals(VersionJsonMerge.merge(json(base()), json(profile().replace("0.20.1", "0.20.2"))), upgraded.rawJson)
        assertEquals(2, upgraded.versionJson?.libraries?.size)
        assertEquals("0.20.2", upgraded.loaderVersion)
        assertEquals(saved, Files.readString(upgraded.jsonPath))
        assertFailsWith<IllegalArgumentException> {
            installer.installLoader(upgraded, org.anmican.launcher.version.loader.NeoForge, "ignored", operation())
        }
        assertTrue(requests.none { it.endsWith("version.json") })

        val legacy = instances.create("单文件").also { it.save(base()) }
        Files.write(legacy.directory.resolve("client.jar"), jar)
        assertEquals("client.jar", legacy.clientPath.fileName.toString())
        assertTrue(installer.repair(legacy.instanceId, operation()).ok)

        remote = base().replace("client.jar", "updated.jar").replaceFirst(digest, Sha1.hex(newJar))
            .replace("\n", "\r\n").encodeToByteArray()
        val latest = summary.copy(sha1 = Sha1.hex(remote))
        val manifest = VersionManifest(versions = listOf(latest))
        val updates = instances.findVanillaUpdates(manifest)
        assertEquals(setOf("已有原版", "模组世界"), updates.map { it.instanceId }.toSet())
        val update = updates.single { it.instanceId == instance.instanceId }
        val instanceSettings = org.anmican.launcher.settings.InstanceSettings.prepareSettingsFile(instance.directory)
        assertFalse(Files.exists(instanceSettings))
        Files.writeString(instanceSettings, """{"autoCheckVanillaUpdates":false}""")
        assertEquals(listOf("已有原版"), instances.findVanillaUpdates(manifest).map { it.instanceId })
        assertFailsWith<IllegalStateException> {
            installer.updateVanillaAndRepair(update.copy(localSha1 = "0".repeat(40)), operation())
        }
        failClient = true
        assertFalse(installer.updateVanillaAndRepair(update, operation()).ok)
        assertContentEquals(remote, Files.readAllBytes(upgraded.jsonPath))
        assertEquals("""{"autoCheckVanillaUpdates":false}""", Files.readString(instanceSettings))
        assertContentEquals(overlay, Files.readAllBytes(overlayPath))
        failClient = false
        val repaired = installer.repair(instance.instanceId, operation())
        assertTrue(repaired.ok, repaired.toString())
        assertContentEquals(newJar, Files.readAllBytes(root.resolve(upgraded.clientPath)))
        assertEquals(listOf("已有原版"), instances.findVanillaUpdates(manifest).map { it.instanceId })

        instances.rename(instance.instanceId, "vanilla")
        val renamed = instances.get("vanilla")
        assertEquals(latest.sha1, renamed.vanillaSha1())
        assertEquals("client.jar", renamed.clientPath.fileName.toString())
        assertContentEquals(overlay, Files.readAllBytes(renamed.directory.resolve(Fabric.configFileName)))
        instances.rename("vanilla", "新名称")
        val finalInstance = instances.get("新名称")
        assertEquals(latest.sha1, finalInstance.vanillaSha1())
        assertEquals("0.20.2", finalInstance.loaderVersion)

        Files.move(legacy.directory.resolve("client.jar"), legacy.directory.resolve("单文件.jar"))
        instances.rename(legacy.instanceId, "vanilla")
        val renamedLegacy = instances.get("vanilla")
        assertNull(renamedLegacy.vanillaSha1())
        assertEquals("vanilla.jar", renamedLegacy.clientPath.fileName.toString())
        assertTrue(installer.repair(renamedLegacy.instanceId, operation()).ok)
        instances.rename("vanilla", "旧版原版")

        assertTrue(installer.install(latest, "vanilla", Fabric, "0.20.2", operation()).ok)
        val newVanilla = instances.get("vanilla")
        assertEquals(latest.sha1, newVanilla.vanillaSha1())
        assertEquals("client.jar", newVanilla.clientPath.fileName.toString())
        assertEquals(Fabric, newVanilla.modLoader)
        assertFalse(Files.exists(newVanilla.directory.resolve(".split-metadata")))
    }

    @Test fun `malformed metadata cannot overwrite a saved instance`() {
        val instance = InstanceManager(temporary.root.toPath()).create("保留")
        instance.save(base())
        assertFails { instance.save("{") }
        assertFails { instance.save("{}") }
        assertEquals(base(), Files.readString(instance.jsonPath))
        assertEquals("26.3", instance.versionJson?.id)
    }

    @Test fun `instance keeps its resolved root and identity independently of metadata`() {
        val firstRoot = temporary.newFolder("first").toPath()
        val secondRoot = temporary.newFolder("second").toPath()
        val first = InstanceManager(firstRoot).create("相同名称")
        first.save(base())
        val second = InstanceManager(secondRoot).create("相同名称")
        second.save(VersionJsonMerge.merge(json(base()), json(profile())).toString())
        assertEquals(firstRoot.resolve("versions/相同名称"), first.directory)
        assertEquals("26.3", first.versionJson!!.id)
        assertEquals("fabric-loader-0.20.1-26.3", second.versionJson!!.id)
        assertEquals(first.instanceId, second.instanceId)
        assertNotEquals(first.directory, second.directory)
        assertTrue(InstanceManager(firstRoot).scan().versions.single().launchable)
        assertNull(InstanceManager(firstRoot).scan().versions.single().configurationError)
    }

    @Test fun `Fabric identity uses mainClass even with missing or misleading library coordinates`() {
        val base = VersionJson.parse(base())
        val fabric = VersionJson.parse(profile())
        assertFalse(Fabric.matches(base.copy(libraries = fabric.libraries)))
        assertNull(ModLoaders.detect(base.copy(libraries = fabric.libraries)))
        assertNull(Fabric.version(base.copy(libraries = fabric.libraries)))
        assertTrue(Fabric.matches(fabric.copy(libraries = emptyList())))
        assertEquals(Fabric, ModLoaders.detect(fabric.copy(libraries = emptyList())))
        assertNull(Fabric.version(fabric.copy(libraries = emptyList())))
    }

    @Test fun `Maven coordinates cannot escape the libraries directory`() {
        assertFailsWith<IllegalArgumentException> {
            VersionJson.Library(name = "net.fabricmc:../fabric-loader:0.20.1").artifact()
        }
    }
}
