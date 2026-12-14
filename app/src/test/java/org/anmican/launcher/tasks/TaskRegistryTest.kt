package org.anmican.launcher.tasks

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.*
import org.junit.Test

class TaskRegistryTest : StringResourceTest() {
    @Test fun modalQueueFollowsCreationAndTransitionsInPlace() {
        val tasks = TaskRegistry()
        val details = object : TaskDetails {}
        val background = tasks.start("Background")
        val modal = object : TaskModal {}
        val first = tasks.requestConfirmation("First", details, modal, "Update available")
        val second = tasks.requestConfirmation("Second", details, modal)
        tasks.reopenModal(background.id)
        fun visible() = tasks.tasks.value.nextModalTask()
        assertEquals(first.id, visible()?.id)
        first.update(stage = "Premature")
        assertEquals(TaskState.PendingConfirmation("Update available"), visible()?.state)
        tasks.requestCancel(first.id)
        var cancellations = 0
        assertTrue(first.beginRunning { cancellations++ })
        assertFalse(first.beginRunning())
        assertEquals(first.id, visible()?.id)
        assertEquals(TaskState.Running(), visible()?.state)
        tasks.minimizeModal(first.id)
        assertEquals(second.id, visible()?.id)
        second.cancelled("Skipped")
        assertNull(visible())
        tasks.reopenModal(first.id)
        tasks.requestCancel(first.id)
        assertEquals(1, cancellations)
        assertTrue(visible()?.state is TaskState.Cancelling)
        first.cancelled()
        assertNull(visible())
        tasks.reopenModal(second.id)
        tasks.reopenModal(first.id)
        assertEquals(first.id, visible()?.id)
        assertSame(modal, visible()?.modal)
        assertFalse(background.beginRunning())
    }

    @Test fun aNewStageKeepsCompletedStagesAndResetsStageProgress() {
        val tasks = TaskRegistry()
        val install = tasks.start("Install")
        install.update(stage = "Libraries")
        install.update("Checking", 0.5f, stage = "Libraries")
        install.update("Downloading", 0.2f)
        install.update(stage = "Assets")

        val active = tasks.tasks.value.single()
        assertEquals(listOf("Libraries"), active.completedStages)
        assertEquals("Assets", active.stage)
        assertEquals(TaskState.Running(), active.state)
        install.fail("Missing asset")
        install.update(stage = "Late update")
        assertEquals("Assets", tasks.tasks.value.single().stage)
    }

    @Test fun repeatedOperationsKeepIndependentResults() {
        val tasks = TaskRegistry()
        val first = tasks.start("Import")
        val second = tasks.start("Import")
        first.succeed("first")
        second.fail("second")
        assertNotEquals(first.id, second.id)
        assertEquals(2, tasks.tasks.value.size)
        tasks.acknowledge(setOf(first.id))
        assertEquals(second.id, tasks.tasks.value.single().id)
    }

    @Test fun acknowledgementDoesNotRemoveActiveOrUnseenResults() {
        val tasks = TaskRegistry()
        val seen = tasks.start("seen").also { it.succeed() }
        val active = tasks.start("active")
        val unseen = tasks.start("unseen").also { it.succeed() }
        tasks.acknowledge(setOf(seen.id, active.id))
        assertEquals(setOf(active.id, unseen.id), tasks.tasks.value.map { it.id }.toSet())
        active.succeed()
        assertEquals(2, tasks.tasks.value.size)
    }

    @Test fun cancellationWaitsForBusinessCleanupAndIsRequestedOnlyOnce() {
        val tasks = TaskRegistry()
        var requests = 0
        val task = tasks.start("cancel", onCancel = { requests++ })
        task.update("running", 0.4f)
        tasks.requestCancel(task.id)
        tasks.requestCancel(task.id)
        assertEquals(1, requests)
        assertTrue(tasks.tasks.value.single().state is TaskState.Cancelling)
        assertFalse(tasks.tasks.value.single().cancellable)
        task.update("cleaning", 0.5f)
        assertTrue(tasks.tasks.value.single().state is TaskState.Cancelling)
        task.cancelled("cleaned")
        assertEquals("cleaned", (tasks.tasks.value.single().state as TaskState.Cancelled).message)
    }

    @Test fun actualSuccessCanWinACancellationRaceAndCannotBeOverwritten() {
        val tasks = TaskRegistry()
        lateinit var task: TaskHandle
        task = tasks.start("race", onCancel = { task.succeed("already committed") })
        tasks.requestCancel(task.id)
        task.cancelled()
        task.fail("late error")
        task.update("late progress", 0f)
        assertEquals("already committed", (tasks.tasks.value.single().state as TaskState.Succeeded).message)
    }

    @Test fun finishedTaskCannotCancelASubsequentOperation() {
        val tasks = TaskRegistry()
        var firstRequests = 0
        var secondRequests = 0
        val first = tasks.start("first", onCancel = { firstRequests++ })
        first.succeed()
        val second = tasks.start("second", onCancel = { secondRequests++ })
        tasks.requestCancel(first.id)
        assertEquals(0, firstRequests)
        assertEquals(0, secondRequests)
        tasks.requestCancel(second.id)
        assertEquals(1, secondRequests)
    }

    @Test fun failedCancelRequestDoesNotPretendBusinessHasStopped() {
        val tasks = TaskRegistry()
        var attempts = 0
        val task = tasks.start("cancel", onCancel = { attempts++; error("cannot cancel yet") })
        tasks.requestCancel(task.id)
        assertTrue(tasks.tasks.value.single().state is TaskState.Running)
        assertTrue(tasks.tasks.value.single().cancellable)
        tasks.requestCancel(task.id)
        assertEquals(2, attempts)
        task.succeed()
        assertTrue(tasks.tasks.value.single().finished)
    }

    @Test fun historyLimitKeepsRecentCompletionsAndAllActiveTasksEvenWithEqualTimestamps() {
        val tasks = TaskRegistry(historyLimit = 2, now = { 1L })
        val slow = tasks.start("slow")
        val first = tasks.start("first").also { it.succeed() }
        val second = tasks.start("second").also { it.fail("failed") }
        val third = tasks.start("third").also { it.cancelled() }
        assertEquals(setOf(slow.id, second.id, third.id), tasks.tasks.value.map { it.id }.toSet())
        first.update("cannot resurrect")
        slow.succeed()
        assertEquals(setOf(third.id, slow.id), tasks.tasks.value.map { it.id }.toSet())
    }

    @Test fun concurrentOwnersDoNotLoseTasksOrReuseIds() {
        val tasks = TaskRegistry(historyLimit = 200)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val jobs = (1..100).map { index -> pool.submit {
                val task = tasks.start("task $index")
                task.update("half", 0.5f)
                task.succeed()
            } }
            jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(100, tasks.tasks.value.size)
            assertEquals(100, tasks.tasks.value.map { it.id }.toSet().size)
            assertTrue(tasks.tasks.value.all { it.finished })
        } finally { pool.shutdownNow() }
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidProgressCannotReachTheUi() {
        TaskRegistry().start("task").update(fraction = Float.NaN)
    }

    @Test fun pauseAndResumePreserveProgressAndSupportModalAndCancellation() {
        val tasks = TaskRegistry()
        val modal = object : TaskModal {}
        var cancellations = 0
        val task = tasks.start("Install", details = null, onCancel = { cancellations++ }, modal = modal)
        tasks.minimizeModal(task.id)
        task.update("Downloading", 0.4f)

        assertTrue(task.pause("Waiting for Wi-Fi", reopenModal = true))
        val paused = tasks.tasks.value.single()
        assertEquals(TaskState.Paused("Waiting for Wi-Fi", 0.4f), paused.state)
        assertTrue(paused.modalVisible)
        assertFalse(task.pause("Still waiting", reopenModal = true))

        task.update("Late progress", 0.9f)
        assertEquals(TaskState.Paused("Still waiting", 0.4f), tasks.tasks.value.single().state)

        task.resume("Resumed")
        assertEquals(TaskState.Running("Resumed", 0.4f), tasks.tasks.value.single().state)

        task.pause("Paused again")
        tasks.requestCancel(task.id)
        assertEquals(1, cancellations)
        assertEquals(TaskState.Cancelling("Paused again", 0.4f), tasks.tasks.value.single().state)
        task.cancelled()
        assertTrue(tasks.tasks.value.single().state is TaskState.Cancelled)
    }

    @Test fun failedCancelWhilePausedRestoresPausedState() {
        val tasks = TaskRegistry()
        val task = tasks.start("Install", onCancel = { error("cannot cancel") })
        task.update("Downloading", 0.5f)
        task.pause("Waiting for Wi-Fi")
        tasks.requestCancel(task.id)
        val snapshot = tasks.tasks.value.single()
        assertTrue(snapshot.state is TaskState.Paused)
        assertEquals(0.5f, (snapshot.state as TaskState.Paused).fraction)
        assertTrue(snapshot.cancellable)
    }
}
