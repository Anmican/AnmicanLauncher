package org.anmican.launcher.jre

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JvmProcessUseTest {
    @Test
    fun concurrentProbeAndLaunchHaveOnlyOneOwnerAndCannotRetry() {
        val use = JvmProcessUse()
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val attempts = listOf("probe", "launch").map { operation ->
                pool.submit<Boolean> {
                    gate.await()
                    try {
                        use.claim(operation); true
                    } catch (_: IllegalStateException) {
                        false
                    }
                }
            }
            gate.countDown()
            assertEquals(1, attempts.count { it.get(5, TimeUnit.SECONDS) })
            assertFailsWith<IllegalStateException> { use.claim("retry after failure") }
        } finally {
            pool.shutdownNow()
        }
    }
}
