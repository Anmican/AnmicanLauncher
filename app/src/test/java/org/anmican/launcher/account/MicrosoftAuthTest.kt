package org.anmican.launcher.account

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.OkHttpClient
import okio.BufferedSink
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.assertTrue
import org.junit.Test

class MicrosoftAuthTest : StringResourceTest() {
    @Test fun cancellingRefreshCancelsTheInFlightHttpCall() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val bodyStarted = CompletableDeferred<Unit>()
            val releaseBody = CountDownLatch(1)
            val json = """{"access_token":"abc"}"""
            server.enqueue(MockResponse.Builder().body(object : MockResponseBody {
                override val contentLength = json.length.toLong()
                override fun writeTo(sink: BufferedSink) {
                    sink.writeUtf8(json.substring(0, 2)).flush()
                    bodyStarted.complete(Unit)
                    releaseBody.await(5, TimeUnit.SECONDS)
                    sink.writeUtf8(json.substring(2))
                }
            }).build())
            val client = OkHttpClient()
            val issuedCall = CompletableDeferred<Call>()
            val auth = MicrosoftAuth { request ->
                client.newCall(request.newBuilder().url(server.url("/token")).build()).also {
                    issuedCall.complete(it)
                }
            }
            val job = launch { auth.refresh("refresh-token") }
            try {
                withTimeout(5_000) { bodyStarted.await() }
                job.cancelAndJoin()
                assertTrue(issuedCall.await().isCanceled())
            } finally {
                job.cancel()
                releaseBody.countDown()
                client.dispatcher.executorService.shutdown()
            }
        }
    }
}
