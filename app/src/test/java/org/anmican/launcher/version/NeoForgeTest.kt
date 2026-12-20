package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.testPlan
import org.anmican.launcher.version.files.*
import org.anmican.launcher.version.loader.*
import org.anmican.launcher.version.metadata.*
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class NeoForgeTest : StringResourceTest() {
    @Test fun moduleMustDescribeTheExactInstaller() {
        val build = "26.3.0.119"
        val name = "neoforge-$build-installer.jar"
        val sha = "a".repeat(64)
        val text = """{"component":{"group":"net.neoforged","module":"neoforge","version":"$build"},
            "variants":[{"files":[{"name":"$name","url":"$name","size":123,"sha256":"$sha"}]}]}"""
        val (hash, size) = NeoForge.installerMetadata(build, text)
        assertEquals(sha, hash.hex)
        assertEquals(123L, size)
        assertTrue(runCatching { NeoForge.installerMetadata("26.3.0.118", text) }.isFailure)
        assertTrue(runCatching { NeoForge.installerMetadata(build, text.replace(sha, "bad")) }.isFailure)
        assertTrue(runCatching { NeoForge.installerMetadata(build, text.replace(name, "other.jar")) }.isFailure)
    }

    @Test fun catalogueFiltersExactMinecraftReleaseAndOrdersNumerically() {
        val xml = "<versions>" + listOf("26.3.0.9", "26.3.1.11", "26.3.0.10-beta", "26.30.0.1")
            .joinToString("") { "<version>$it</version>" } + "</versions>"
        assertEquals(listOf(LoaderBuild("26.3.0.10-beta", false), LoaderBuild("26.3.0.9", true)),
            NeoForge.catalogue("26.3", xml))
        assertEquals("26.3.1.11", NeoForge.catalogue("26.3.1", xml).single().version)
    }

    @Test fun gdiffCopiesAndInsertsAndRejectsInvalidOffsets() {
        val patch = byteArrayOf(-47, -1, -47, -1, 4, -7, 0, 1, 2, 1, 42, 0)
        assertArrayEquals(byteArrayOf(2, 3, 42), NeoForgePatches.gdiff(byteArrayOf(1, 2, 3), patch))
        assertThrows(IllegalArgumentException::class.java) { NeoForgePatches.gdiff(byteArrayOf(1), patch) }
    }

    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()

    @Test fun clientBundleSkipsServerEntriesAndStripsOldSignatures() {
        val root = temp.root.toPath()
        val client = root.resolve("client.jar")
        java.util.zip.ZipOutputStream(Files.newOutputStream(client)).use { zip ->
            for (name in listOf("unchanged", "META-INF/OLD.SF")) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(42)
                zip.closeEntry()
            }
        }
        val bundle = java.util.Base64.getDecoder().decode("XQAAgAD//////////wAnEYZFY9wVuvtarCh+A2Go7EzEZoZ4yaxpmpjGy3xh/ED4Fl9yBqe6DGx91+G1YM+JF////bhwAA==")
        val output = root.resolve("patched.jar")
        NeoForgePatches.apply(client, bundle.inputStream(), output) {}
        ZipFile(output.toFile()).use { zip ->
            assertNotNull(zip.getEntry("client/new"))
            assertNotNull(zip.getEntry("unchanged"))
            assertNull(zip.getEntry("server/new"))
            assertNull(zip.getEntry("META-INF/OLD.SF"))
        }
    }

    /** Optional local official artifacts, including output from InstallerTools PROCESS_MINECRAFT_JAR. */
    @Test fun officialClientMatchesEveryReferenceEntryAndRepairsOffline() = runBlocking {
        val dir = System.getenv("NEOFORGE_FIXTURES")
        assumeNotNull(dir)
        val root = Path.of(dir!!)
        val build = "26.3.0.119"
        val session = DownloadSession(root.resolve("cache"))
        val cache = session.cacheDir.resolve("neoforge/$build.jar")
        Files.createDirectories(cache.parent)
        Files.copy(root.resolve("installer.jar"), cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        val sha = session.metadataPath("https://maven.neoforged.net/releases/net/neoforged/neoforge/$build/neoforge-$build-installer.jar.sha1")
        Files.createDirectories(sha.parent)
        Files.writeString(sha, "088eb0a44f7644ad86fd65a35f30e1c9ad27723d")
        if (Files.isRegularFile(root.resolve("neo.module"))) {
            val module = session.metadataPath("https://maven.neoforged.net/releases/net/neoforged/neoforge/$build/neoforge-$build.module")
            Files.copy(root.resolve("neo.module"), module, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        val text = javaClass.getResource("/version/26.3.json")!!.readText()
        val base = VersionJson.parseRaw(text)
        val manager = InstanceManager(root)
        val directory = Files.createDirectories(manager.instanceDir("NeoTest"))
        Files.writeString(directory.resolve("vanilla.json"), text)
        Files.write(directory.resolve(NeoForge.configFileName), NeoForge.resolveProfile("26.3", build, session))
        val instance = manager.get("NeoTest")
        assertEquals(NeoForge, instance.loader?.provider)
        assertEquals(build, instance.loader?.version)
        val files = instance.files().copy(clientPath = root.resolve("client.jar"))
        assertEquals(VersionJson.fromJsonObject(base).downloads!!.client!!.sha1, Sha1.ofFile(files.clientPath.toFile()))
        val plan = testPlan(ResolvedGameVersion.forInstance(instance, root))
        assertEquals("net.neoforged.fml.startup.Client", plan.mainClass)
        assertTrue(plan.jvmArgs.any { it.startsWith("-DlibraryDirectory=") && !it.contains('$') })
        assertTrue(NeoForge.additionalLibraries(files.raw).any { it.artifact().url!!.endsWith("-universal.jar") })
        assertFalse(VersionFileResolver.plan(files).targets.any { it.url.endsWith("-universal.jar") })
        assertFalse(VersionFileResolver.classpath(files).any { it.endsWith("-universal.jar") })
        val output = root.resolve("libraries/net/neoforged/minecraft-client-patched/$build/minecraft-client-patched-$build.jar")
        Files.createDirectories(output.parent)
        Files.writeString(output, "corrupt")
        assertTrue(runCatching { NeoForge.verifyFiles(files) }.exceptionOrNull() is ResourceVerificationException)
        NeoForge.prepareFiles(files, session)
        NeoForge.verifyFiles(files)
        val config = root.resolve("config/fml.toml")
        assertTrue(Files.exists(config))
        Files.writeString(config, "earlyWindowControl = true")
        NeoForge.prepareFiles(files, session)
        assertEquals("earlyWindowControl = true", Files.readString(config))
        ZipFile(root.resolve("reference.jar").toFile()).use { expected ->
            ZipFile(output.toFile()).use { actual ->
                assertEquals(expected.size(), actual.size())
                for (entry in expected.entries()) {
                    assertArrayEquals(entry.name, expected.getInputStream(entry).use { it.readBytes() },
                        actual.getInputStream(actual.getEntry(entry.name)).use { it.readBytes() })
                }
            }
        }
    }

    @Test fun additionalLibrariesAreOwnedByNeoForgeOutsideStandardPlanAndClasspath() = runBlocking {
        val root = temp.root.toPath()
        val build = "26.3.0.119"
        val clientBytes = "client".toByteArray()
        val universalBytes = "universal".toByteArray()
        val patchedBytes = "patched".toByteArray()
        val clientSha = Sha1.hex(clientBytes)
        val universalSha = Sha1.hex(universalBytes)
        val patchedSha = Sha1.hex(patchedBytes)
        val indexSha = Sha1.hex("""{"objects":{}}""".toByteArray())
        val raw = VersionJson.parseRaw("""
            {
              "id": "neoforge-$build",
              "inheritsFrom": "26.3",
              "type": "release",
              "mainClass": "net.neoforged.fml.startup.Client",
              "downloads": {
                "client": { "url": "https://example.invalid/client.jar", "sha1": "$clientSha", "size": ${clientBytes.size} }
              },
              "assetIndex": { "id": "34", "url": "https://example.invalid/34.json", "sha1": "$indexSha" },
              "arguments": { "game": [] },
              "libraries": [],
              "additionalLibraries": [
                {
                  "name": "net.neoforged:neoforge:$build:universal",
                  "downloads": {
                    "artifact": {
                      "path": "net/neoforged/neoforge/$build/neoforge-$build-universal.jar",
                      "url": "https://example.invalid/neoforge-$build-universal.jar",
                      "sha1": "$universalSha",
                      "size": ${universalBytes.size}
                    }
                  }
                }
              ]
            }
        """.trimIndent())
        val instance = InstanceManager(root).createEmpty("NeoUnit")
        instance.save(raw)
        val files = instance.files()

        assertTrue(VersionFileResolver.plan(files).byKind(VersionFileKind.LIBRARY).isEmpty())
        assertFalse(VersionFileResolver.classpath(files).any { it.endsWith("-universal.jar") })
        assertEquals(1, NeoForge.additionalLibraries(files.raw).size)

        // Pre-populate patched client + stamp so only the additional library is missing.
        val patched = root.resolve("libraries/net/neoforged/minecraft-client-patched/$build/minecraft-client-patched-$build.jar")
        Files.createDirectories(patched.parent)
        Files.write(patched, patchedBytes)
        Files.writeString(patched.resolveSibling("${patched.fileName}.stamp"), "$clientSha:$patchedSha")

        val missing = assertThrows(ResourceVerificationException::class.java) {
            runBlocking { NeoForge.verifyFiles(files) }
        }
        assertEquals(1, missing.issues.size)
        assertEquals(ResourceCategory.MOD_LOADER, missing.issues.single().category)
        assertEquals(ResourceProblemKind.MISSING, missing.issues.single().kind)

        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(okhttp3.ResponseBody.Companion.run { universalBytes.toResponseBody() })
                .build()
        }.build()
        val session = DownloadSession(root.resolve("cache"), engine = org.anmican.launcher.download.DownloadEngine(http, attempts = 1))
        NeoForge.prepareFiles(files, session)
        NeoForge.verifyFiles(files)
        val universalFile = root.resolve("libraries/net/neoforged/neoforge/$build/neoforge-$build-universal.jar")
        assertArrayEquals(universalBytes, Files.readAllBytes(universalFile))
    }
}
