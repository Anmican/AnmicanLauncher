package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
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
            {"id":"1.19.4", "type":"release"},
            {"id":"27.1", "type":"snapshot"}
        ]}
    """.trimIndent().replace("\n", "\r\n").encodeToByteArray()

    @Test fun `version lookup shares an in-flight startup refresh`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var calls = 0
        val store = VersionManifestStore(temporary.root.toPath()) { _ ->
            calls++
            started.complete(Unit)
            resume.await()
            bytes("26.3")
        }
        withTimeout(5_000) {
            val refresh = async { store.refresh() }
            started.await()
            assertNull(store.manifest.value)
            val lookup = async(start = CoroutineStart.UNDISPATCHED) { store.resolveVersion("26.3") }
            resume.complete(Unit)
            assertEquals(refresh.await().findVersion("26.3"), lookup.await())
            assertEquals(1, calls)
        }
    }

    @Test fun `official update wins over its mirror but cannot overwrite a newer refresh`() = runBlocking {
        var firstUpdate: (suspend (ByteArray) -> Unit)? = null
        val store = VersionManifestStore(temporary.root.toPath()) { update ->
            if (firstUpdate == null) {
                firstUpdate = update
                update(bytes("26.4"))
                bytes("26.3")
            } else bytes("26.5")
        }
        assertEquals("26.4", store.refresh().latest?.release)
        store.refresh()
        checkNotNull(firstUpdate)(bytes("26.4"))
        assertEquals("26.5", store.manifest.value?.latest?.release)
    }

    @Test fun `pack lookup refreshes a cold cache and reuses the downloaded manifest`() = runBlocking {
        var calls = 0
        val dir = temporary.root.toPath()
        val store = VersionManifestStore(dir) { _ -> calls++; bytes("26.3") }
        assertNull(store.manifest.value)
        assertEquals("26.3", withTimeout(5_000) { store.resolveVersion("26.3") }.id)
        val cached = VersionManifestStore(dir) { _ -> error("unexpected fetch") }
        assertEquals("26.3", cached.resolveVersion("26.3").id)
        assertEquals(1, calls)
    }

    @Test fun `pack lookup propagates offline failure and refreshes stale data`() = runBlocking {
        var release: String? = null
        val store = VersionManifestStore(temporary.root.toPath()) { _ ->
            bytes(release ?: throw java.io.IOException("offline"))
        }
        assertFailsWith<java.io.IOException> { withTimeout(5_000) { store.resolveVersion("26.3") } }
        assertNull(store.manifest.value)
        release = "26.3"
        assertEquals("26.3", store.resolveVersion("26.3").id)
        release = "26.4"
        assertEquals("26.4", store.resolveVersion("26.4").id)
    }

    @Test fun `empty state is observable and refresh publishes filtered data while storing exact bytes`() = runBlocking {
        val dir = temporary.root.toPath()
        val cache = dir.resolve("version-metadata/version_manifest_v2.json")
        var remote = bytes("26.3")
        val store = VersionManifestStore(dir) { _ -> remote }
        store.loadCache()
        val updates = Channel<VersionManifest>(Channel.UNLIMITED)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            store.manifest.filterNotNull().collect { updates.send(it) }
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
            assertEquals("26.3", store.manifest.value?.latest?.release)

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
        assertEquals(listOf("26.3"), store.manifest.value?.versions?.map { it.id })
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
            store.manifest.filterNotNull().collect { updates.send(it) }
        }
        try {
            store.refresh()
            assertEquals("26.3", withTimeout(5_000) { updates.receive() }.latest?.release)
            assertEquals("26.4", withTimeout(5_000) { updates.receive() }.latest?.release)
            assertTrue(hosts.contains("piston-meta.mojang.com"))
            assertTrue(hosts.contains("bmclapi2.bangbang93.com"))

            status = 503
            assertFailsWith<IllegalStateException> { store.refresh() }
            assertEquals("26.4", store.manifest.value?.latest?.release)
        } finally {
            collector.cancel()
        }
    }
}
