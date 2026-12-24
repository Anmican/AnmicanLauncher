package org.anmican.launcher.version

import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.download.*
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.loader.Fabric
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class MetadataCacheTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `loader lists persist until explicitly refreshed`() = runBlocking {
        val requests = AtomicInteger()
        var loader = "0.20.1"
        var fail = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            val body = """[{"loader":{"version":"$loader","stable":true}}]"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (fail) 503 else 200).message("test").body(body.toResponseBody()).build()
        }.build()
        val cacheDir = temporary.newFolder("app-cache").toPath()
        fun operation() = DownloadSession(cacheDir, engine = DownloadEngine(client, attempts = 1))
        assertEquals("0.20.1", Fabric.builds("26.3", operation()).single().version)
        val afterFirstLoad = requests.get()
        assertTrue(afterFirstLoad >= 1)
        loader = "0.20.2"
        assertEquals("0.20.1", Fabric.builds("26.3", operation()).single().version)
        assertEquals(afterFirstLoad, requests.get())
        assertEquals("0.20.2", Fabric.builds("26.3", operation(), refresh = true).single().version)
        val afterRefresh = requests.get()
        assertTrue(afterRefresh > afterFirstLoad)
        fail = true
        assertFailsWith<IllegalStateException> { Fabric.builds("26.3", operation(), refresh = true) }
        assertEquals("0.20.2", Fabric.builds("26.3", operation()).single().version)
        val afterFailedRefresh = requests.get()
        val cancelled = operation().also { it.cancel() }
        assertFailsWith<kotlinx.coroutines.CancellationException> { Fabric.builds("26.3", cancelled) }
        assertEquals(afterFailedRefresh, requests.get())
    }

    @Test fun `items without checks always overwrite while checked items reuse or repair`() = runBlocking {
        val requests = AtomicInteger()
        var bytes = "first".toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(client, attempts = 1)
        val destination = temporary.root.toPath().resolve("manifest.json")
        val progress = mutableListOf<DownloadProgress>()
        suspend fun execute(item: DownloadItem) = DownloadSession(
            temporary.root.toPath(), engine = engine, onDownloadProgress = { progress += it }).download(DownloadTask(listOf(item)))
        val item = DownloadItem("https://test.invalid/data", destination)
        assertTrue(execute(item).ok)
        bytes = "other".toByteArray()
        assertTrue(execute(item).ok)
        assertContentEquals(bytes, Files.readAllBytes(destination))
        assertEquals(2, requests.get())
        val checked = item.copy(expectedHash = ExpectedHash.sha1(Sha1.hex(bytes)), expectedSize = bytes.size.toLong())
        assertEquals(1, execute(checked).reusedCount)
        assertEquals(2, requests.get())
        Files.writeString(destination, "wrong")
        assertEquals(1, execute(checked).downloadedCount)
        assertContentEquals(bytes, Files.readAllBytes(destination))
        assertEquals(3, requests.get())
        assertTrue(progress.isNotEmpty(), "下载与校验应直接发布下载器进度")
        assertTrue(progress.any { it.total == 1 })
    }
}
