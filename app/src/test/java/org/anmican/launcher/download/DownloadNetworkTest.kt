/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okio.Buffer
import okio.BufferedSink
import org.anmican.launcher.StringResourceTest

class DownloadNetworkTest : StringResourceTest() {
    private val payload = ByteArray(128_000) { (it % 251).toByte() }
    private val hash = ExpectedHash.sha1(Sha1.hex(payload))
    private val root = createTempDirectory("anmican-network-test")
    private val serverDelegate = lazy { MockWebServer().apply { start() } }
    private val server by serverDelegate

    @AfterTest
    fun tearDown() {
        if (serverDelegate.isInitialized()) server.close()
        root.toFile().deleteRecursively()
    }

    private class FakeNetworkMonitor(initial: DownloadNetworkType) : DownloadNetworkMonitor {
        private val mutable = MutableStateFlow(initial)
        override val state = mutable.asStateFlow()
        fun set(type: DownloadNetworkType) {
            mutable.value = type
        }
    }

    private fun item(name: String, route: String = name) =
        DownloadItem(server.url("/$route").toString(), root.resolve(name), hash, payload.size.toLong())

    private fun fullResponse(): MockResponse.Builder =
        MockResponse.Builder().body(Buffer().write(payload))

    private fun rangeResponse(offset: Int): MockResponse.Builder =
        MockResponse.Builder()
            .code(206)
            .addHeader("Content-Range", "bytes $offset-${payload.lastIndex}/${payload.size}")
            .body(Buffer().write(payload, offset, payload.size - offset))

    private fun blockingPartialResponse(byteCount: Int, release: CountDownLatch) {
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

    private fun splitStreamingResponse(splitAt: Int, release: CountDownLatch) {
        val body = object : MockResponseBody {
            override val contentLength = payload.size.toLong()
            override fun writeTo(sink: BufferedSink) {
                sink.write(payload, 0, splitAt)
                sink.flush()
                release.await(10, TimeUnit.SECONDS)
                sink.write(payload, splitAt, payload.size - splitAt)
                sink.flush()
            }
        }
        server.enqueue(MockResponse.Builder().body(body).build())
    }

    @Test
    fun classifyNetworkCapabilitiesMapsInternetAndMeteredFlags() {
        assertEquals(
            DownloadNetworkType.Offline,
            classifyNetworkCapabilities(hasInternet = false, isNotMetered = false),
        )
        assertEquals(
            DownloadNetworkType.Offline,
            classifyNetworkCapabilities(hasInternet = false, isNotMetered = true),
        )
        assertEquals(
            DownloadNetworkType.Metered,
            classifyNetworkCapabilities(hasInternet = true, isNotMetered = false),
        )
        assertEquals(
            DownloadNetworkType.Unmetered,
            classifyNetworkCapabilities(hasInternet = true, isNotMetered = true),
        )
    }

    @Test
    fun meteredDownloadPausesBeforeRequestAndResumesAutomaticallyOnWifi() = runBlocking {
        server.enqueue(fullResponse().build())
        val monitor = FakeNetworkMonitor(DownloadNetworkType.Metered)
        val engine = DownloadEngine(attempts = 1, networkMonitor = monitor)
        val pausedCount = AtomicInteger()
        val unmeteredEvents = CopyOnWriteArrayList<Boolean>()
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = true
            override fun onPausedForMetered(handle: DownloadHandle) {
                pausedCount.incrementAndGet()
            }

            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) {
                unmeteredEvents += wasPausedForMetered
            }
        }
        val target = item("a")
        val handle = engine.submit(DownloadTask(listOf(target)), networkGuard = guard)
        handle.start()

        withTimeout(5000) {
            while (handle.progress.value.state != DownloadState.Paused || pausedCount.get() == 0) {
                delay(10)
            }
        }
        assertEquals(0, server.requestCount)
        assertEquals(1, pausedCount.get())

        monitor.set(DownloadNetworkType.Unmetered)
        val result = withTimeout(5000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertEquals(1, server.requestCount)
        assertEquals(listOf(true), unmeteredEvents)
        assertContentEquals(payload, Files.readAllBytes(target.destination))
    }

    @Test
    fun approvedMeteredTransferCompletesWithoutAbortAndUsesFreshConnectionAfterWifi() = runBlocking {
        val splitAt = payload.size / 2
        val release = CountDownLatch(1)
        splitStreamingResponse(splitAt, release)
        server.enqueue(fullResponse().build())

        val monitor = FakeNetworkMonitor(DownloadNetworkType.Metered)
        val engine = DownloadEngine(parallelism = 1, attempts = 1, networkMonitor = monitor)
        val pausedCount = AtomicInteger()
        val unmeteredEvents = CopyOnWriteArrayList<Boolean>()
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = false
            override fun onPausedForMetered(handle: DownloadHandle) {
                pausedCount.incrementAndGet()
            }

            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) {
                unmeteredEvents += wasPausedForMetered
            }
        }
        val first = item("first")
        val second = item("second")
        val handle = engine.submit(DownloadTask(listOf(first, second), parallelism = 1), networkGuard = guard)
        try {
            handle.start()
            val firstPart = root.resolve("first.part")
            withTimeout(5000) {
                while (!Files.exists(firstPart) || Files.size(firstPart) < splitAt) delay(10)
            }

            monitor.set(DownloadNetworkType.Unmetered)
            withTimeout(5000) {
                while (unmeteredEvents.isEmpty()) delay(10)
            }
            delay(100)
            assertEquals(DownloadState.Running, handle.progress.value.state)
            assertEquals(1, server.requestCount)
            assertEquals(0, pausedCount.get())
            assertEquals(listOf(false), unmeteredEvents)

            release.countDown()
            val result = withTimeout(5000) { handle.awaitResult() }
            assertTrue(result.ok)
            assertEquals(2, server.requestCount)
            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            assertEquals("/first", req1.url.encodedPath)
            assertEquals("/second", req2.url.encodedPath)
            // After stale cellular connection finishes, idle pool eviction forces a new socket on Wi-Fi.
            assertTrue(req2.connectionIndex != req1.connectionIndex)
            assertEquals(0, req2.exchangeIndex)
            assertContentEquals(payload, Files.readAllBytes(first.destination))
            assertContentEquals(payload, Files.readAllBytes(second.destination))
        } finally {
            release.countDown()
            handle.cancel()
        }
    }

    @Test
    fun switchingToMeteredMidTransferPausesAndResumesWithRangeOnWifi() = runBlocking {
        val offset = payload.size / 2
        val release = CountDownLatch(1)
        blockingPartialResponse(offset, release)
        server.enqueue(rangeResponse(offset).build())

        val monitor = FakeNetworkMonitor(DownloadNetworkType.Unmetered)
        val engine = DownloadEngine(attempts = 1, networkMonitor = monitor)
        val pausedCount = AtomicInteger()
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = true
            override fun onPausedForMetered(handle: DownloadHandle) {
                pausedCount.incrementAndGet()
            }

            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) = Unit
        }
        val target = item("mid")
        val handle = engine.submit(DownloadTask(listOf(target)), networkGuard = guard)
        try {
            handle.start()
            val part = root.resolve("mid.part")
            withTimeout(5000) {
                while (!Files.exists(part) || Files.size(part) < offset) delay(10)
            }

            monitor.set(DownloadNetworkType.Metered)
            withTimeout(5000) {
                while (handle.progress.value.state != DownloadState.Paused || pausedCount.get() == 0) {
                    delay(10)
                }
            }
            release.countDown()

            monitor.set(DownloadNetworkType.Unmetered)
            val result = withTimeout(5000) { handle.awaitResult() }
            assertTrue(result.ok)
            assertEquals("/mid", server.takeRequest().url.encodedPath)
            assertEquals("bytes=$offset-", server.takeRequest().headers["Range"])
            assertContentEquals(payload, Files.readAllBytes(target.destination))
        } finally {
            release.countDown()
            handle.cancel()
        }
    }

    @Test
    fun meteredApprovalResumesPausedTransferOnMeteredNetwork() = runBlocking {
        val offset = payload.size / 2
        val release = CountDownLatch(1)
        blockingPartialResponse(offset, release)
        server.enqueue(rangeResponse(offset).build())

        val monitor = FakeNetworkMonitor(DownloadNetworkType.Unmetered)
        val engine = DownloadEngine(attempts = 1, networkMonitor = monitor)
        val allowMetered = AtomicBoolean(false)
        val pausedCount = AtomicInteger()
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = !allowMetered.get()
            override fun onPausedForMetered(handle: DownloadHandle) {
                pausedCount.incrementAndGet()
            }

            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) = Unit
        }
        val target = item("approved")
        val handle = engine.submit(DownloadTask(listOf(target)), networkGuard = guard)
        try {
            handle.start()
            val part = root.resolve("approved.part")
            withTimeout(5000) {
                while (!Files.exists(part) || Files.size(part) < offset) delay(10)
            }

            monitor.set(DownloadNetworkType.Metered)
            withTimeout(5000) {
                while (handle.progress.value.state != DownloadState.Paused || pausedCount.get() == 0) {
                    delay(10)
                }
            }
            release.countDown()

            allowMetered.set(true)
            engine.resumeFromMeteredApproval(handle)
            val result = withTimeout(5000) { handle.awaitResult() }
            assertTrue(result.ok)
            assertEquals("/approved", server.takeRequest().url.encodedPath)
            assertEquals("bytes=$offset-", server.takeRequest().headers["Range"])
            assertContentEquals(payload, Files.readAllBytes(target.destination))
        } finally {
            release.countDown()
            handle.cancel()
        }
    }

    @Test
    fun alreadyVerifiedFilesCompleteOnMeteredNetworkWithoutPausing() = runBlocking {
        val monitor = FakeNetworkMonitor(DownloadNetworkType.Metered)
        val engine = DownloadEngine(attempts = 1, networkMonitor = monitor)
        val pausedCount = AtomicInteger()
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = true
            override fun onPausedForMetered(handle: DownloadHandle) {
                pausedCount.incrementAndGet()
            }

            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) = Unit
        }
        val target = item("cached")
        Files.write(target.destination, payload)
        val handle = engine.submit(DownloadTask(listOf(target)), networkGuard = guard)
        handle.start()
        val result = withTimeout(5000) { handle.awaitResult() }
        assertTrue(result.ok)
        assertEquals(1, result.reusedCount)
        assertEquals(0, server.requestCount)
        assertEquals(0, pausedCount.get())
    }

    @Test
    fun cancellingWhilePausedForMeteredCompletesAsCancelled() = runBlocking {
        val monitor = FakeNetworkMonitor(DownloadNetworkType.Metered)
        val engine = DownloadEngine(attempts = 1, networkMonitor = monitor)
        val guard = object : DownloadNetworkGuard {
            override suspend fun shouldPauseOnMetered() = true
            override fun onPausedForMetered(handle: DownloadHandle) = Unit
            override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) = Unit
        }
        val handle = engine.submit(DownloadTask(listOf(item("cancelled"))), networkGuard = guard)
        handle.start()
        withTimeout(5000) {
            while (handle.progress.value.state != DownloadState.Paused) delay(10)
        }
        handle.cancel()
        val result = withTimeout(5000) { handle.awaitResult() }
        assertTrue(result.cancelled)
        assertEquals(0, server.requestCount)
    }
}
