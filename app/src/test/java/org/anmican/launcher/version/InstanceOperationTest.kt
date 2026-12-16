package org.anmican.launcher.version

import kotlinx.coroutines.runBlocking
import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.tasks.TaskId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstanceOperationTest : StringResourceTest() {
    @Test fun instanceOperationsTrackCaseInsensitiveLocksAndRevision() = runBlocking {
        val operations = InstanceOperations()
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
