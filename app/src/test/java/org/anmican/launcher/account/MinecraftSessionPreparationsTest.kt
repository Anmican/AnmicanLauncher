package org.anmican.launcher.account

import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftSessionPreparationsTest {
    private val account = LauncherAccount("account", "Player", AccountType.MICROSOFT)

    @Test fun waitingDoesNotOwnTheRequestAndExpiryReplacesOnlyThatAccountsSession() = runBlocking {
        val clock = TestTimeSource()
        val allowRefresh = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val sessions = MinecraftSessionPreparations(this) {
            calls += it.id
            allowRefresh.await()
            MinecraftSession(it, "token", "xuid", clock.markNow() + 1.minutes)
        }
        assertNull(sessions.prepare(account.copy(type = AccountType.OFFLINE)))
        val first = checkNotNull(sessions.prepare(account))
        assertSame(first, sessions.prepare(account.copy(name = "Renamed")))
        val waiting = CompletableDeferred<Unit>()
        val waiter = launch {
            waiting.complete(Unit)
            sessions.await(account, first)
        }
        waiting.await()
        waiter.cancelAndJoin()
        assertFalse(first.isCancelled)
        allowRefresh.complete(Unit)
        sessions.await(account, first)
        assertSame(first, sessions.prepare(account))

        clock += 2.minutes
        val other = account.copy(id = "other")
        val otherPreparation = checkNotNull(sessions.prepare(other))
        val refreshed = checkNotNull(sessions.prepare(account))
        assertNotSame(first, refreshed)
        assertEquals(other, sessions.await(other, otherPreparation).account)
        assertEquals(account, sessions.await(account, refreshed).account)
        assertEquals(listOf("account", "other", "account"), calls)
    }

    @Test fun failureIsDeliveredToTheLaunchAndRetryGetsANewPreparation() = runBlocking {
        val error = IllegalStateException("authorization expired")
        var attempts = 0
        val sessions = MinecraftSessionPreparations(this) {
            if (++attempts == 1) throw error
            MinecraftSession(it, "token", "xuid", null)
        }
        val failed = checkNotNull(sessions.prepare(account))
        assertSame(error, failed.await().exceptionOrNull())
        assertSame(failed, sessions.prepare(account))
        assertSame(error, runCatching { sessions.await(account, failed) }.exceptionOrNull())
        assertTrue(checkNotNull(sessions.prepare(account)).await().isSuccess)
        assertEquals(2, attempts)
    }
}
