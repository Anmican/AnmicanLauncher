package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.VersionManifestStore
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class VersionManifestStoreTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    private fun bytes(release: String) = """
        {"latest":{"release":"$release"}, "versions":[
            {"id":"$release", "type":"release", "url":"https://test.invalid/version.json", "sha1":"${"a".repeat(40)}"},
            {"id":"26.2", "type":"release"},
            {"id":"27.1", "type":"snapshot"}
        ]}
    """.trimIndent().replace("\n", "\r\n").encodeToByteArray()

    @Test fun `empty cache waits and refresh publishes filtered data while storing exact bytes`() = runBlocking {
        val dir = temporary.root.toPath()
        val cache = dir.resolve("version-metadata/version_manifest_v2.json")
        var remote = bytes("26.3")
        val store = VersionManifestStore(dir) { _ -> remote }
        store.loadCache()
        val updates = Channel<VersionManifest>(Channel.UNLIMITED)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            store.manifest.collect { updates.send(it) }
        }
        try {
            assertTrue(updates.tryReceive().isFailure)
            store.refresh()
            assertEquals(listOf("26.3"), withTimeout(5_000) { updates.receive() }.versions!!.map { it.id })
            assertContentEquals(remote, Files.readAllBytes(cache))
            val stamp = Files.getLastModifiedTime(cache)
            Files.setLastModifiedTime(cache, FileTime.fromMillis(stamp.toMillis() - 60_000))
            val previousWrite = Files.getLastModifiedTime(cache)
            store.refresh()
            assertEquals(previousWrite, Files.getLastModifiedTime(cache))
            assertNull(withTimeoutOrNull(100) { updates.receive() })

            remote = "{}".encodeToByteArray()
            assertFailsWith<IllegalStateException> { store.refresh() }
            assertContentEquals(bytes("26.3"), Files.readAllBytes(cache))
            assertEquals("26.3", store.manifest.first().latest?.release)

            remote = bytes("26.4")
            store.refresh()
            assertEquals("26.4", withTimeout(5_000) { updates.receive() }.latest?.release)
            assertContentEquals(remote, Files.readAllBytes(cache))
        } finally {
            collector.cancel()
        }
    }

    @Test fun `previous launcher cache is loaded before any request and migrated as raw bytes`() = runBlocking {
        val dir = temporary.root.toPath()
        val previous = DownloadSession(dir).metadataPath(VersionManifest.URL)
        Files.createDirectories(previous.parent)
        Files.write(previous, bytes("26.3"))
        val store = VersionManifestStore(dir) { _ -> error("Unexpected network request") }
        store.loadCache()
        assertEquals(listOf("26.3"), withTimeout(5_000) { store.manifest.first() }.versions?.map { it.id })
        assertContentEquals(bytes("26.3"), Files.readAllBytes(previous.resolveSibling("version_manifest_v2.json")))
    }

    @Test fun `dual source fetch applies mirror first then official update and handles failures`() = runBlocking {
        val hosts = ConcurrentLinkedQueue<String>()
        var status = 200
        val mirrorBytes = bytes("26.3")
        val officialBytes = bytes("26.4")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            hosts += request.url.host
            val body = if (request.url.host == "bmclapi2.bangbang93.com") {
                mirrorBytes
            } else {
                if (status == 200) Thread.sleep(150)
                officialBytes
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status)
                .message("test").body(body.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(client)
        val store = VersionManifestStore(temporary.root.toPath()) { onUpdate ->
            engine.fetch(VersionManifest.URL, onUpdate = onUpdate)
        }
        val updates = Channel<VersionManifest>(Channel.UNLIMITED)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            store.manifest.collect { updates.send(it) }
        }
        try {
            store.refresh()
            assertEquals("26.3", withTimeout(5_000) { updates.receive() }.latest?.release)
            assertEquals("26.4", withTimeout(5_000) { updates.receive() }.latest?.release)
            assertTrue(hosts.contains("piston-meta.mojang.com"))
            assertTrue(hosts.contains("bmclapi2.bangbang93.com"))

            status = 503
            assertFailsWith<IllegalStateException> { store.refresh() }
            assertEquals("26.4", store.manifest.first().latest?.release)
        } finally {
            collector.cancel()
        }
    }
}
