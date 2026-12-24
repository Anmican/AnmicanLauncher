package org.anmican.launcher.download

import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSink
import okio.buffer
import org.anmican.launcher.StringResourceTest

class DownloadEngineTest : StringResourceTest() {
    private val payload = ByteArray(300_000) { (it % 251).toByte() }
    private val hash = ExpectedHash.sha1(Sha1.hex(payload))
    private val root = createTempDirectory("anmican-download-test")
    private val serverDelegate = lazy { MockWebServer().apply { start() } }
    private val server by serverDelegate

    @AfterTest
    fun tearDown() {
        if (serverDelegate.isInitialized()) server.close()
        root.toFile().deleteRecursively()
    }

    private fun item(name: String, route: String = "ok") =
        DownloadItem(server.url("/$route").toString(), root.resolve(name), hash, payload.size.toLong())

    private fun payloadResponse(offset: Int = 0): MockResponse.Builder {
        val response = MockResponse.Builder().body(Buffer().write(payload, offset, payload.size - offset))
        if (offset > 0) {
            response.code(206).addHeader("Content-Range", "bytes $offset-${payload.lastIndex}/${payload.size}")
        }
        return response
    }

    private fun enqueuePartialResponse(byteCount: Int, release: CountDownLatch) {
        val body = object : MockResponseBody {
            override val contentLength = payload.size.toLong()

            override fun writeTo(sink: BufferedSink) {
                sink.write(payload, 0, byteCount)
                sink.flush()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        server.enqueue(MockResponse.Builder().body(body).build())
    }

    @Test
    fun verifyOnlyDoesNotFetchOrWrite() = runBlocking {
        val valid = item("valid")
        val corrupt = item("corrupt")
        val missing = item("nested/missing")
        val unknown = item("unknown").copy(expectedHash = null, expectedSize = null)
        Files.write(valid.destination, payload)
        Files.write(corrupt.destination, payload.reversedArray())
        Files.write(unknown.destination, payload)
        val partial = root.resolve("corrupt.part")
        Files.write(partial, byteArrayOf(1))
        val handle = DownloadEngine(attempts = 1).submit(DownloadTask(listOf(valid, corrupt, missing, unknown)))
        assertEquals(DownloadState.Created, handle.progress.value.state)
        assertEquals(0, handle.progress.value.done)
        handle.start(DownloadMode.VerifyOnly)
        val result = withTimeout(5000) { handle.awaitResult() }
        assertEquals(
            listOf(DownloadItemStatus.Verified, DownloadItemStatus.Invalid, DownloadItemStatus.Missing, DownloadItemStatus.Unverifiable),
            result.items.map { it.status },
        )
        assertEquals(0, server.requestCount)
        assertEquals(0L, result.networkBytes)
        assertEquals(0L, handle.progress.value.bytesPerSecond)
        assertEquals(4, handle.progress.value.done)
        assertFalse(Files.exists(missing.destination.parent))
        assertContentEquals(payload.reversedArray(), Files.readAllBytes(corrupt.destination))
        assertContentEquals(byteArrayOf(1), Files.readAllBytes(partial))
    }

    @Test
    fun completePartialIsCommittedWithoutNetworkTraffic() = runBlocking {
        Files.write(root.resolve("complete.part"), payload)
        val handle = DownloadEngine(attempts = 1).submit(DownloadTask(listOf(item("complete"))))
        handle.start()
        assertTrue(withTimeout(5000) { handle.awaitResult() }.ok)
        assertEquals(0, server.requestCount)
        assertEquals(0L, handle.progress.value.networkBytes)
        assertFalse(Files.exists(root.resolve("complete.part")))
    }

    @Test
    fun failuresPreserveDestinationAndDoNotStopOtherFiles() = runBlocking {
        server.enqueue(payloadResponse().build())
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/ok").build())
        server.enqueue(payloadResponse().build())
        val wrongHash = item("wrong").copy(expectedHash = ExpectedHash.sha1("0".repeat(40)))
        val original = byteArrayOf(1, 2, 3)
        Files.write(wrongHash.destination, original)
        val redirected = item("redirected", "redirect")
        val handle = DownloadEngine(attempts = 1).submit(
            DownloadTask(listOf(wrongHash, item("missing", "fail"), redirected), parallelism = 1),
        )
        handle.start()
        val result = withTimeout(5000) { handle.awaitResult() }
        assertEquals(listOf(DownloadItemStatus.Failed, DownloadItemStatus.Failed, DownloadItemStatus.Downloaded), result.items.map { it.status })
        assertFalse(result.ok)
        assertContentEquals(original, Files.readAllBytes(wrongHash.destination))
        assertFalse(Files.exists(root.resolve("wrong.part")))
        assertContentEquals(payload, Files.readAllBytes(redirected.destination))
    }

    @Test
    fun pauseReleasesSlotAndResumeUsesRangeOnTheSameHandle() = runBlocking {
        val offset = payload.size / 2
        val firstPart = root.resolve("paused.part")
        val release = CountDownLatch(1)
        enqueuePartialResponse(offset, release)
        server.enqueue(payloadResponse().build())
        server.enqueue(payloadResponse(offset).build())
        val engine = DownloadEngine(parallelism = 1, attempts = 1)
        val paused = engine.submit(DownloadTask(listOf(item("paused", "pause"))))
        try {
            paused.start()
            withTimeout(5000) {
                while (!Files.exists(firstPart) || Files.size(firstPart) < offset) delay(10)
            }
            paused.pause()
            assertEquals(DownloadState.Paused, paused.progress.value.state)
            assertEquals(0L, paused.progress.value.bytesPerSecond)
            val other = engine.submit(DownloadTask(listOf(item("other"))))
            other.start()
            assertTrue(withTimeout(5000) { other.awaitResult() }.ok)
            assertFalse(Files.exists(root.resolve("paused")))
            paused.resume()
            val result = withTimeout(5000) { paused.awaitResult() }
            assertTrue(result.ok)
            assertEquals("/pause", server.takeRequest().url.encodedPath)
            assertEquals("/ok", server.takeRequest().url.encodedPath)
            assertEquals("bytes=$offset-", server.takeRequest().headers["Range"])
            assertEquals(payload.size.toLong(), result.networkBytes)
            assertContentEquals(payload, Files.readAllBytes(root.resolve("paused")))
        } finally {
            release.countDown()
            paused.cancel()
        }
    }

    @Test
    fun cancelStopsActiveRequestAndSkipsRemainingFiles() = runBlocking {
        val release = CountDownLatch(1)
        enqueuePartialResponse(1, release)
        val engine = DownloadEngine()
        val handle = engine.submit(DownloadTask(listOf(item("active", "blocked"), item("queued")), parallelism = 1))
        try {
            handle.start()
            withTimeout(5000) {
                val part = root.resolve("active.part")
                while (!Files.exists(part) || Files.size(part) == 0L) delay(10)
            }
            handle.cancel()
            val result = withTimeout(5000) { handle.awaitResult() }
            assertTrue(result.cancelled)
            assertEquals(List(2) { DownloadItemStatus.Cancelled }, result.items.map { it.status })
            assertEquals(DownloadState.Cancelled, handle.progress.value.state)
            assertEquals(1, server.requestCount)
            assertFalse(Files.exists(root.resolve("active")))
        } finally {
            release.countDown()
            handle.cancel()
        }
    }

    @Test
    fun ignoredRangeRestartsFromTheBeginning() = runBlocking {
        server.enqueue(payloadResponse().build())
        val item = item("restart")
        Files.write(root.resolve("restart.part"), payload.copyOf(1000))
        val handle = DownloadEngine(attempts = 1).submit(DownloadTask(listOf(item)))
        handle.start()
        assertTrue(withTimeout(5000) { handle.awaitResult() }.ok)
        assertEquals(payload.size.toLong(), handle.progress.value.networkBytes)
        assertContentEquals(payload, Files.readAllBytes(item.destination))
    }

    @Test
    fun handlesSharingADestinationOnlyFetchItOnce() = runBlocking {
        server.enqueue(payloadResponse().build())
        val engine = DownloadEngine(parallelism = 2, attempts = 1)
        val task = DownloadTask(listOf(item("shared")))
        val first = engine.submit(task)
        val second = engine.submit(task)
        first.start()
        second.start()
        val results = withTimeout(5000) { listOf(first.awaitResult(), second.awaitResult()) }
        assertTrue(results.all { it.ok })
        assertEquals(1, results.sumOf { it.reusedCount })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun mismatchedRangeRestartsWithoutAppendingWrongBytes() = runBlocking {
        val item = item("range", "wrong-range")
        Files.write(root.resolve("range.part"), payload.copyOf(1000))
        server.enqueue(payloadResponse(999).build())
        server.enqueue(payloadResponse().build())
        val handle = DownloadEngine(attempts = 2).submit(DownloadTask(listOf(item)))
        handle.start()
        assertTrue(withTimeout(5000) { handle.awaitResult() }.ok)
        assertEquals(2, server.requestCount)
        assertEquals(payload.size.toLong(), handle.progress.value.networkBytes)
        assertContentEquals(payload, Files.readAllBytes(item.destination))
    }

    @Test fun `engine checks every item before automatically falling back from mirror to official`() = runBlocking {
        lateinit var handle: DownloadHandle
        val hosts = mutableListOf<String>()
        val bytes = "correct".toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals(DownloadPhase.Downloading, handle.progress.value.phase)
            assertTrue(handle.checks.all { it != null })
            val host = chain.request().url.host
            hosts += host
            if (host == "bmclapi2.bangbang93.com") {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(503).message("Unavailable")
                    .body(byteArrayOf().toResponseBody()).build()
            } else {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(bytes.toResponseBody()).build()
            }
        }.build()
        val engine = DownloadEngine(client, attempts = 2)
        val cached = root.resolve("cached.jar")
        Files.write(cached, bytes)
        val items = listOf("cached", "missing").map { name -> DownloadItem(
            "https://libraries.minecraft.net/$name.jar", root.resolve("$name.jar"),
            ExpectedHash.sha1(Sha1.hex(bytes)), bytes.size.toLong()) }
        handle = engine.submit(DownloadTask(items))
        handle.start()
        val result = handle.awaitResult()
        assertTrue(result.ok)
        assertEquals(1, result.reusedCount)
        assertEquals(bytes.size.toLong(), result.networkBytes)
        assertContentEquals(bytes, Files.readAllBytes(items[1].destination))
        assertEquals(listOf("bmclapi2.bangbang93.com", "libraries.minecraft.net"), hosts)
        assertEquals(items[1].url, result.items[1].item.url)
    }

    @Test fun `slow mirror switches automatically to official source`() = runBlocking {
        val hosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val slowBytes = ByteArray(16_384) { (it % 127).toByte() }
        val hash = ExpectedHash.sha1(Sha1.hex(slowBytes))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            hosts += host
            if (host == "bmclapi2.bangbang93.com") {
                val body = object : okhttp3.ResponseBody() {
                    override fun contentType() = null
                    override fun contentLength() = slowBytes.size.toLong()
                    override fun source(): okio.BufferedSource = (object : okio.Source {
                        private var sent = false
                        override fun read(sink: okio.Buffer, byteCount: Long): Long {
                            if (sent) return -1L
                            Thread.sleep(200)
                            sink.write(slowBytes, 0, 128)
                            sent = true
                            return 128L
                        }
                        override fun timeout() = okio.Timeout.NONE
                        override fun close() {}
                    }).buffer()
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body).build()
            } else {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(slowBytes.toResponseBody()).build()
            }
        }.build()
        val engine = DownloadEngine(
            client = client,
            attempts = 2,
            stallWindowMs = 100L,
            minStallBytesPerSecond = 1_000_000L,
        )
        val destination = root.resolve("slow.jar")
        val handle = engine.submit(DownloadTask(listOf(
            DownloadItem("https://libraries.minecraft.net/slow.jar", destination, hash, slowBytes.size.toLong()),
        )))
        handle.start()
        val result = withTimeout(5000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertEquals(listOf("bmclapi2.bangbang93.com", "libraries.minecraft.net"), hosts.toList())
        assertContentEquals(slowBytes, Files.readAllBytes(destination))
    }

    @Test fun `fetch returns fast mirror immediately and delivers differing official update`() = runBlocking {
        val mirrorData = "mirror-v1".toByteArray()
        val officialData = "official-v2".toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            val body = if (host == "bmclapi2.bangbang93.com") {
                mirrorData
            } else {
                Thread.sleep(200)
                officialData
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(client)
        val update = kotlinx.coroutines.CompletableDeferred<ByteArray>()
        val initial = withTimeout(5000) {
            engine.fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json") { bytes ->
                update.complete(bytes)
            }
        }
        assertContentEquals(mirrorData, initial)
        assertContentEquals(officialData, withTimeout(5000) { update.await() })
    }

    @Test fun `fetch does not invoke onUpdate when official wins first`() = runBlocking {
        val officialData = "official-v2".toByteArray()
        val mirrorData = "mirror-v1".toByteArray()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            val body = if (host == "bmclapi2.bangbang93.com") {
                Thread.sleep(250)
                mirrorData
            } else {
                officialData
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(client)
        val updated = java.util.concurrent.atomic.AtomicBoolean(false)
        val initial = withTimeout(5000) {
            engine.fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json") {
                updated.set(true)
            }
        }
        assertContentEquals(officialData, initial)
        delay(350)
        assertFalse(updated.get())
    }
    @Test fun `dynamic work-stealing splits slow file across mirror and official`() = runBlocking {
        val big = ByteArray(600_000) { (it % 241).toByte() }
        val bigHash = ExpectedHash.sha1(Sha1.hex(big))
        val hosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val ranges = java.util.concurrent.CopyOnWriteArrayList<String>()
        val rangeClient = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            val range = chain.request().header("Range")!!
            hosts += host
            ranges += range
            val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(range)!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            if (host == "mod.mcimirror.top") {
                val slowBody = object : okhttp3.ResponseBody() {
                    override fun contentType() = null
                    override fun contentLength() = (end - start + 1).toLong()
                    override fun source(): okio.BufferedSource = (object : okio.Source {
                        private var cursor = start
                        override fun read(sink: okio.Buffer, byteCount: Long): Long {
                            if (cursor > end) return -1L
                            Thread.sleep(60)
                            val chunk = minOf(8_192, end - cursor + 1)
                            sink.write(big, cursor, chunk)
                            cursor += chunk
                            return chunk.toLong()
                        }
                        override fun timeout() = okio.Timeout.NONE
                        override fun close() {}
                    }).buffer()
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                    .header("Content-Range", "bytes $start-$end/${big.size}")
                    .body(slowBody).build()
            } else {
                val slice = big.copyOfRange(start, end + 1)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                    .header("Content-Range", "bytes $start-$end/${big.size}")
                    .body(slice.toResponseBody()).build()
            }
        }.build()
        val engine = DownloadEngine(
            client = rangeClient,
            parallelism = 4,
            attempts = 2,
            splitThresholdBytes = 200_000L,
            minPieceBytes = 64_000L,
            maxSegmentsPerFile = 4,
            initialSpeedFloorBps = 10_000_000L,
        )
        val dest = root.resolve("split.jar")
        val handle = engine.submit(DownloadTask(listOf(
            DownloadItem("https://cdn.modrinth.com/data/s/versions/v1/split.jar", dest, bigHash, big.size.toLong()),
        )))
        handle.start()
        val result = withTimeout(10_000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertTrue(ranges.size >= 2, "Expected dynamic split (>=2 range requests), got $ranges")
        assertTrue("mod.mcimirror.top" in hosts && "cdn.modrinth.com" in hosts, "Expected split across both hosts, got $hosts")
        assertContentEquals(big, Files.readAllBytes(dest))
    }

    @Test fun `bmclapi and github urls never split dynamically`() = runBlocking {
        val bytes = ByteArray(400_000) { (it % 233).toByte() }
        val hash = ExpectedHash.sha1(Sha1.hex(bytes))
        val rangesSeen = java.util.concurrent.CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            chain.request().header("Range")?.let { rangesSeen += it }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(
            client = client,
            parallelism = 4,
            attempts = 1,
            splitThresholdBytes = 100_000L,
            minPieceBytes = 50_000L,
            initialSpeedFloorBps = 10_000_000L,
        )
        val handle = engine.submit(DownloadTask(listOf(
            DownloadItem("https://libraries.minecraft.net/com/example/big.jar", root.resolve("bmcl.jar"), hash, bytes.size.toLong()),
            DownloadItem("https://github.com/org/repo/releases/download/v1/mod.jar", root.resolve("gh.jar"), hash, bytes.size.toLong()),
        )))
        handle.start()
        val result = withTimeout(5_000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertTrue(rangesSeen.isEmpty(), "Expected no Range headers for BMCLAPI/GitHub, got $rangesSeen")
    }

    @Test fun `adaptive download falls back cleanly when server returns 200`() = runBlocking {
        val big = ByteArray(300_000) { (it % 227).toByte() }
        val bigHash = ExpectedHash.sha1(Sha1.hex(big))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(big.toResponseBody()).build()
        }.build()
        val engine = DownloadEngine(
            client = client,
            parallelism = 2,
            attempts = 2,
            splitThresholdBytes = 100_000L,
            minPieceBytes = 50_000L,
        )
        val dest = root.resolve("norange.jar")
        val handle = engine.submit(DownloadTask(listOf(
            DownloadItem("https://cdn.modrinth.com/data/nr/versions/v1/norange.jar", dest, bigHash, big.size.toLong()),
        )))
        handle.start()
        val result = withTimeout(5_000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertContentEquals(big, Files.readAllBytes(dest))
    }

    @Test fun `adaptive download resumes remaining range on backup after mid-stream failure`() = runBlocking {
        val big = ByteArray(300_000) { (it % 223).toByte() }
        val bigHash = ExpectedHash.sha1(Sha1.hex(big))
        val ranges = java.util.concurrent.CopyOnWriteArrayList<String>()
        val hosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            val range = chain.request().header("Range")!!
            hosts += host
            ranges += range
            val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(range)!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            if (host == "mod.mcimirror.top") {
                val truncBody = object : okhttp3.ResponseBody() {
                    override fun contentType() = null
                    override fun contentLength() = (end - start + 1).toLong()
                    override fun source(): okio.BufferedSource = (object : okio.Source {
                        private var sent = false
                        override fun read(sink: okio.Buffer, byteCount: Long): Long {
                            if (sent) return -1L
                            sent = true
                            sink.write(big, start, 100_000)
                            return 100_000L
                        }
                        override fun timeout() = okio.Timeout.NONE
                        override fun close() {}
                    }).buffer()
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                    .header("Content-Range", "bytes $start-$end/${big.size}")
                    .body(truncBody).build()
            } else {
                val slice = big.copyOfRange(start, end + 1)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                    .header("Content-Range", "bytes $start-$end/${big.size}")
                    .body(slice.toResponseBody()).build()
            }
        }.build()
        val engine = DownloadEngine(
            client = client,
            parallelism = 2,
            attempts = 2,
            splitThresholdBytes = 100_000L,
            minPieceBytes = 500_000L,
        )
        val dest = root.resolve("resume-gap.jar")
        val handle = engine.submit(DownloadTask(listOf(
            DownloadItem("https://cdn.modrinth.com/data/rg/versions/v1/resume-gap.jar", dest, bigHash, big.size.toLong()),
        )))
        handle.start()
        val result = withTimeout(5_000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertTrue("bytes=100000-${big.lastIndex}" in ranges, "Expected backup to resume at 100000, got $ranges")
        assertTrue("cdn.modrinth.com" in hosts)
        assertContentEquals(big, Files.readAllBytes(dest))
    }

    @Test fun `mirror redirecting back to official skips mirror on subsequent files`() = runBlocking {
        val bytes = "mod-payload".toByteArray()
        val hash = ExpectedHash.sha1(Sha1.hex(bytes))
        val hosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            hosts += req.url.host
            if (req.url.host == "mod.mcimirror.top") {
                val targetUrl = req.url.newBuilder().host("cdn.modrinth.com").build()
                Response.Builder().request(req.newBuilder().url(targetUrl).build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(bytes.toResponseBody()).build()
            } else {
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(bytes.toResponseBody()).build()
            }
        }.build()
        val engine = DownloadEngine(client = client, parallelism = 1, attempts = 2)
        val items = listOf(
            DownloadItem("https://cdn.modrinth.com/data/a/versions/v1/a.jar", root.resolve("a.jar"), hash, bytes.size.toLong()),
            DownloadItem("https://cdn.modrinth.com/data/b/versions/v1/b.jar", root.resolve("b.jar"), hash, bytes.size.toLong()),
        )
        val handle = engine.submit(DownloadTask(items))
        handle.start()
        val result = withTimeout(5_000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertEquals(1, hosts.count { it == "mod.mcimirror.top" }, "Expected only first file to hit redirecting mirror, got $hosts")
        assertEquals(1, hosts.count { it == "cdn.modrinth.com" }, "Expected second file to go directly to official host, got $hosts")
    }

    @Test fun `verification speed resets before network transfer`() {
        var clock = 0L
        val tracker = ProgressTracker(DownloadTask(listOf(DownloadItem("https://test.invalid/a", root.resolve("a"), expectedSize = 1000))), { clock })
        tracker.running()
        tracker.verificationBytes.addAndGet(2000)
        clock = 1000
        val verifying = tracker.snapshot(DownloadState.Running)
        assertEquals(2000L, verifying.bytesPerSecond)
        assertEquals(0L, verifying.networkBytes)
        tracker.downloading(listOf(0))
        assertEquals(0L, tracker.snapshot(DownloadState.Running).bytesPerSecond)
        tracker.networkBytes.addAndGet(100)
        clock = 2000
        assertEquals(100L, tracker.snapshot(DownloadState.Running).bytesPerSecond)
    }
}
