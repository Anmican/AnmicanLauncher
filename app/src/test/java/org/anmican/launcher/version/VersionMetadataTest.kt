package org.anmican.launcher.version

import org.anmican.launcher.R
import org.anmican.launcher.InvalidState
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.metadata.MinecraftJson

import java.nio.file.Path
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.PreTouchPolicy
import org.anmican.launcher.game.launch.JvmMemory
import org.anmican.launcher.game.launch.ResolvedGameVersion
import org.anmican.launcher.game.testPlan
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.VersionFileKind
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.VersionMetadata
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class VersionMetadataTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun resource(name: String) = javaClass.getResource("/version/$name")!!.readText()

    @Test fun `provided manifest retains lookup fields and ignores unused fields`() {
        val manifest = VersionManifest.parse(resource("version_manifest_v2.json"))
        assertEquals("26.3", manifest.latest?.release)
        assertEquals("11f1aefe473eefba0af62e3286c33b692807b2eb", manifest.findVersion("26.3").sha1)
        assertEquals(
            listOf("26.4-snapshot-4", "26.4-snapshot-3", "26.4-snapshot-2", "26.4-snapshot-1", "26.3", "26.3-rc-3"),
            SupportedVersions.filter(manifest.versions.orEmpty()).map { it.id },
        )
        assertFailsWith<IllegalStateException> { manifest.findVersion("missing") }
    }

    @Test fun `provided version resolves Android files and memory settings override defaults`() {
        val version = VersionJson.parse(resource("26.3.json"))
        version.validate()
        val files = VersionFileResolver.plan(version, Path.of("versions/我的世界/我的世界.jar"), VersionRuleContext.ANDROID_ARM64, includeAssets = true)
        assertEquals(Path.of("versions/我的世界/我的世界.jar"), files.byKind(VersionFileKind.CLIENT_JAR).single().destination)
        assertEquals(Path.of("assets/indexes/${version.assetIndex!!.sha1}.json"), files.byKind(VersionFileKind.ASSET_INDEX).single().destination)
        assertTrue(files.byKind(VersionFileKind.LIBRARY).none { it.destination.fileName.toString().contains("natives-") })
        assertTrue(files.byKind(VersionFileKind.LIBRARY).any { it.destination.fileName.toString().contains("lwjgl-sdl") })
        val plan = testPlan(ResolvedGameVersion(
            version, VersionRuleContext.ANDROID_ARM64, "/hooks", "/assets", "/natives", listOf("client.jar"), instanceId = "26.3",
        ), heap = JvmMemory.Heap(null, null, 0, 2560),
            extraJvmArgs = listOf("-Xmx8G", "-Xms4G"),
        )
        assertEquals(listOf("-Xms2048M", "-Xmx2252M"), plan.jvmArgs.filter { it.startsWith("-Xms") || it.startsWith("-Xmx") })
        assertTrue("-XX:+UseCompactObjectHeaders" in plan.jvmArgs)
        assertTrue("-XX:+AlwaysPreTouch" in plan.jvmArgs)
        assertTrue("-XX:+UseZGC" in plan.jvmArgs)
        assertFalse("-XX:+UseG1GC" in plan.jvmArgs)
        assertTrue("-XstartOnFirstThread" !in plan.jvmArgs)
    }

    @Test fun `explicit pre-touch setting replaces both forms of the option`() {
        val version = VersionJson.parse(resource("26.3.json"))
        val request = ResolvedGameVersion(
            version, VersionRuleContext.ANDROID_ARM64, "/hooks", "/assets", "/natives", listOf("client.jar"), instanceId = "26.3",
        )
        for ((enabled, flag) in listOf(true to "-XX:+AlwaysPreTouch", false to "-XX:-AlwaysPreTouch")) {
            val plan = testPlan(request, settings = GameSettingsData(
                preTouch = if (enabled) PreTouchPolicy.On else PreTouchPolicy.Off,
            ), extraJvmArgs = listOf("-XX:-AlwaysPreTouch"))
            assertEquals(listOf(flag), plan.jvmArgs.filter { it.endsWith("AlwaysPreTouch") })
            assertTrue("-Xms2048M" in plan.jvmArgs)
        }
    }

    @Test fun `argument decoder rejects malformed values instead of dropping them`() {
        for (value in listOf("42", "null", "{}", "{\"value\":[\"ok\",42]}"))
            assertFails { VersionJson.parse("""{"arguments":{"jvm":[$value]}}""") }
    }

    @Test fun `explicit false features override true profile flags`() {
        val version = VersionJson.parse("""{"id":"26.3","mainClass":"Main","arguments":{"game":[
            {"rules":[{"action":"allow","features":{"is_demo_user":true}}],"value":"--demo"}]}}""")
        val plan = testPlan(ResolvedGameVersion(version,
            VersionRuleContext("linux", "arm64", features = setOf("is_demo_user")).withFeatures(mapOf("is_demo_user" to false)),
            "/hooks", "/assets", "/natives", emptyList(), instanceId = "26.3"))
        assertFalse("--demo" in plan.gameArgs)
    }

    @Test fun `version fetch verifies response bytes and metadata identity`() = runBlocking {
        val text = resource("26.3.json").replace("\"id\": \"26.3\"", "\"future\": \"原样保留\", \"id\": \"26.3\"")
        val bytes = text.toByteArray()
        val snapshotBytes = text.replace("\"type\": \"release\"", "\"type\": \"snapshot\"").toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/version.json" -> bytes
                "/snapshot.json" -> snapshotBytes
                else -> error("Unexpected metadata URL: ${request.url}")
            }
            // Serve UTF-8 bytes with a misleading charset to exercise byte-preserving reads.
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json; charset=ISO-8859-1".toMediaType())).build()
        }.build()
        val downloader = DownloadSession(
            cacheDir = temporary.root.toPath(), engine = DownloadEngine(client, attempts = 1),
        )
        val entry = VersionManifest.VersionSummary(
            "26.3", "release", "https://test.invalid/version.json", sha1 = Sha1.hex(bytes),
        )
        val result = VersionMetadata.fetchBytes(entry, downloader)
        assertContentEquals(bytes, result)
        assertFailsWith<IllegalStateException> { VersionMetadata.fetchBytes(entry.copy(sha1 = "0".repeat(40)), downloader) }
        val wrongId = assertFailsWith<InvalidState> {
            VersionMetadata.fetchBytes(entry.copy(id = "26.4"), downloader)
        }
        val wrongType = assertFailsWith<InvalidState> {
            VersionMetadata.fetchBytes(
                entry.copy(url = "https://test.invalid/snapshot.json", sha1 = Sha1.hex(snapshotBytes)), downloader,
            )
        }
        assertEquals(R.string.version_metadata_differs_from_manifest, wrongId.reason)
        assertEquals(wrongId.reason, wrongType.reason)
    }
}
