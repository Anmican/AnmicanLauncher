package org.anmican.launcher.version

import java.nio.file.Path
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.tasks.TaskId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InstanceOperationTest : StringResourceTest() {
    @Test fun launchReservationReusesVerificationAndCancellingWaitDoesNotCancelIt() = runBlocking {
        val operations = InstanceManager(Path.of("."))
        val instance = GameInstance(Path.of("."), "demo", Path.of("versions", "demo"))
        val finish = CompletableDeferred<Unit>()
        val waiting = CompletableDeferred<Unit>()
        val shared = checkNotNull(operations.verifyResources(instance, this) { finish.await() })
        val launch = launch {
            operations.withLock(instance.id, labelRes = R.string.instance_lock_preparing, forLaunch = true) {
                val task = operations.verifyResources(instance, this) { error("coalescing failed") }
                assertSame(shared, task)
                assertFalse(operations.tryAcquire("DEMO", labelRes = R.string.instance_lock_deleting))
                waiting.complete(Unit)
                shared.await()
            }
        }
        waiting.await()
        launch.cancelAndJoin()
        assertFalse(operations.isBusy(instance.id))
        assertFalse(shared.isCancelled)
        finish.complete(Unit)
        assertTrue(shared.await().isSuccess)
        assertSame(shared, operations.verifyResources(instance, this) { error("reran verification") })
    }

    @Test fun modificationInvalidatesEvenIfItFinishesBeforeTheOldVerifier() = runBlocking {
        val operations = InstanceManager(Path.of("."))
        val instance = GameInstance(Path.of("."), "demo", Path.of("versions", "demo"))
        val started = CompletableDeferred<Unit>()
        val finishOld = CompletableDeferred<Unit>()
        val old = checkNotNull(operations.verifyResources(instance, this) {
            withContext(NonCancellable) {
                started.complete(Unit)
                finishOld.await()
            }
        })
        started.await()
        try {
            assertTrue(operations.tryAcquire("DEMO", labelRes = R.string.instance_lock_renaming))
            assertNull(operations.verifyResources(instance, this) { error("ran during modification") })
            operations.release("DEMO")
            val fresh = checkNotNull(operations.verifyResources(instance, this) {})
            assertNotSame(old, fresh)
            assertTrue(fresh.await().isSuccess)
            finishOld.complete(Unit)
            old.join()
            assertTrue(old.isCancelled)
            assertSame(fresh, operations.verifyResources(instance, this) { error("lost current generation") })
        } finally {
            finishOld.complete(Unit)
        }
    }

    @Test fun instanceOperationsTrackCaseInsensitiveLocksAndRevision() = runBlocking {
        val operations = InstanceManager(Path.of("."))
        val installTask = TaskId(1L)
        assertTrue(operations.tryAcquire("install", labelRes = R.string.instance_lock_installing, taskId = installTask))
        assertTrue(operations.tryAcquire("old", "new", labelRes = R.string.instance_lock_renaming))
        assertFalse(operations.tryAcquire("OLD", labelRes = R.string.instance_lock_deleting))

        assertTrue(operations.isBusy("Install"))
        assertEquals(
            InstanceLock("install", R.string.instance_lock_installing, installTask),
            operations.activeLock("INSTALL"),
        )
        assertTrue(operations.isBusy("OLD"))
        assertTrue(operations.isBusy("new"))
        assertFalse(operations.isBusy("other"))
        assertNull(operations.activeLock("other"))

        val boundTask = TaskId(2L)
        operations.bindTask("old", boundTask)
        assertEquals(boundTask, operations.activeLock("old")?.taskId)

        operations.release("old", "new")
        assertFalse(operations.isBusy("old"))
        assertFalse(operations.isBusy("new"))
        assertTrue(operations.isBusy("install"))

        val beforeRevision = operations.revision.value
        val result = operations.withLock("other", labelRes = R.string.instance_lock_managing_mods) {
            assertTrue(operations.isBusy("other"))
            "done"
        }
        assertEquals("done", result)
        assertFalse(operations.isBusy("other"))
        operations.notifyChanged()
        assertEquals(beforeRevision + 1, operations.revision.value)
    }
}
