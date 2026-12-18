/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.appString
import org.anmican.launcher.ui.LaunchError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherRunControllerTest : StringResourceTest() {
    private class FakeProbe : GameProcessProbe {
        var pid: Int? = null
        val killedPids = mutableListOf<Int>()
        var historical: ProcessExitClassification? = null

        override fun gameProcessPid(): Int? = pid

        override fun killProcess(pid: Int) {
            killedPids += pid
            if (this.pid == pid) this.pid = null
        }

        override fun historicalExit(pid: Int?, launchedAfterEpochMs: Long?, sessionId: String?): ProcessExitClassification? =
            historical
    }

    private class FakeOutcomeStore : GameSessionOutcomeStore {
        var outcome: GameSessionOutcome? = null

        override fun write(outcome: GameSessionOutcome) {
            this.outcome = outcome
        }

        override fun consume(sessionId: String?, pid: Int?): GameSessionOutcome? {
            val current = outcome ?: return null
            val matches = (sessionId != null || pid != null) &&
                (sessionId == null || current.sessionId == sessionId) && (pid == null || current.pid == pid)
            if (!matches) return null
            outcome = null
            return current
        }

        override fun clear(sessionId: String?, pid: Int?) {
            val current = outcome ?: return
            if ((sessionId == null && pid == null) ||
                (sessionId != null && current.sessionId == sessionId) ||
                (pid != null && current.pid == pid)
            ) {
                outcome = null
            }
        }
    }

    @Test
    fun beginLaunchMovesToPreparingAndRejectsReentrantLaunch() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { 0L },
            sessionIdFactory = { "session-1" },
        )

        assertEquals(LauncherRunState.Idle, controller.state.value)
        assertEquals("session-1", controller.beginLaunch("1.21", 100))
        assertEquals(
            LauncherRunState.Preparing(instanceId = "1.21", progressRes = 100),
            controller.state.value,
        )
        assertNull(controller.beginLaunch("1.21.1", 101))
        assertEquals(
            LauncherRunState.Preparing(instanceId = "1.21", progressRes = 100),
            controller.state.value,
        )
    }

    @Test
    fun updateProgressAndCancelReturnToIdle() {
        val probe = FakeProbe()
        val controller = LauncherRunController(probe, FakeOutcomeStore(), clock = { 0L })

        assertNotNull(controller.beginLaunch("1.21", 100))
        controller.updateProgress(200)
        assertEquals(
            LauncherRunState.Preparing(instanceId = "1.21", progressRes = 200),
            controller.state.value,
        )
        // Preparation phase owns the transition; sync must not drop it prematurely.
        assertEquals(
            LauncherRunState.Preparing(instanceId = "1.21", progressRes = 200),
            controller.syncWithGameProcess(),
        )

        controller.finishLaunchCancelled()
        assertEquals(LauncherRunState.Idle, controller.state.value)
    }

    @Test
    fun finishLaunchFailedKeepsOverlayUntilDismissed() {
        val probe = FakeProbe()
        val controller = LauncherRunController(probe, FakeOutcomeStore(), clock = { 0L })
        val error = LaunchError.General("boom", "boom detail")

        assertNotNull(controller.beginLaunch("26.3", 100))
        controller.finishLaunchFailed(error)
        assertEquals(LauncherRunState.LaunchFailed("26.3", error), controller.state.value)
        // Sync must not wipe the error screen.
        assertEquals(LauncherRunState.LaunchFailed("26.3", error), controller.syncWithGameProcess())

        controller.dismissResult()
        assertEquals(LauncherRunState.Idle, controller.state.value)
    }

    @Test
    fun normalOutcomeFileReturnsToIdleEvenIfHistoricalReasonIsSignaled() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        var now = 1000L
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { now },
            sessionIdFactory = { "s1" },
            handoffGraceMs = 5_000L,
        )

        assertEquals("s1", controller.beginLaunch("26.3", 100))
        controller.markGameStarted()
        assertEquals(LauncherRunState.Running("26.3", handedOff = false), controller.state.value)

        probe.pid = 4321
        assertEquals(LauncherRunState.Running("26.3", handedOff = false), controller.syncWithGameProcess())

        // Simulate GameActivity.onDestroy() calling Process.killProcess after exitCode == 0.
        outcomes.write(GameSessionOutcome("s1", 4321, GameExitKind.NORMAL, exitCode = 0))
        probe.historical = ProcessExitClassification.Abnormal("signaled", "kill")
        probe.pid = null
        now += 100L
        assertEquals(LauncherRunState.Idle, controller.syncWithGameProcess())
    }

    @Test
    fun cancellingGameCurtainSuppressesHistoricalSignalError() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe, outcomes = outcomes, clock = { 1000L }, sessionIdFactory = { "cancelled" },
        )
        controller.beginLaunch("26.3", 100)
        probe.pid = 4321
        controller.markGameStarted()
        outcomes.write(GameSessionOutcome("cancelled", 4321, GameExitKind.USER_CANCELLED))
        probe.pid = null
        probe.historical = ProcessExitClassification.Abnormal("signaled", "kill")
        assertEquals(LauncherRunState.Idle, controller.syncWithGameProcess())
    }

    @Test
    fun nonZeroExitOutcomeShowsExitedAbnormallyUntilDismissed() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { 1000L },
            sessionIdFactory = { "s2" },
        )

        assertEquals("s2", controller.beginLaunch("26.3", 100))
        probe.pid = 4321
        controller.markGameStarted()

        outcomes.write(GameSessionOutcome("s2", 4321, GameExitKind.NON_ZERO_EXIT, exitCode = 1))
        probe.pid = null

        val synced = controller.syncWithGameProcess()
        assertTrue(synced is LauncherRunState.ExitedAbnormally)
        val abnormal = synced as LauncherRunState.ExitedAbnormally
        assertEquals("26.3", abnormal.instanceId)
        assertEquals(appString(R.string.game_exit_code, 1), abnormal.summary)

        controller.dismissResult()
        assertEquals(LauncherRunState.Idle, controller.state.value)
    }

    @Test
    fun launchErrorOutcomeShowsExitedAbnormally() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { 1000L },
            sessionIdFactory = { "s3" },
        )

        assertEquals("s3", controller.beginLaunch("26.3", 100))
        probe.pid = 5555
        controller.markGameStarted()

        outcomes.write(GameSessionOutcome("s3", 5555, GameExitKind.LAUNCH_ERROR, detail = "Vulkan init failed"))
        probe.pid = null

        assertEquals(
            LauncherRunState.ExitedAbnormally("26.3", appString(R.string.launch_failed), "Vulkan init failed"),
            controller.syncWithGameProcess(),
        )
    }

    @Test
    fun missingOutcomeUsesHistoricalExitReason() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { 1000L },
            sessionIdFactory = { "s4" },
        )

        // Native crash -> ExitedAbnormally
        assertEquals("s4", controller.beginLaunch("26.3", 100))
        probe.pid = 8001
        controller.markGameStarted()
        probe.historical = ProcessExitClassification.Abnormal("native crash", "SIGSEGV")
        probe.pid = null
        assertEquals(
            LauncherRunState.ExitedAbnormally("26.3", "native crash", "SIGSEGV"),
            controller.syncWithGameProcess(),
        )
        controller.dismissResult()

        // User requested removal from recents -> Idle
        assertEquals("s4", controller.beginLaunch("26.3", 100))
        probe.pid = 8002
        controller.markGameStarted()
        probe.historical = ProcessExitClassification.UserRequested
        probe.pid = null
        assertEquals(LauncherRunState.Idle, controller.syncWithGameProcess())
    }

    @Test
    fun immediateCrashAfterBackgroundingDoesNotWaitGracePeriod() {
        val probe = FakeProbe()
        var now = 1000L
        val controller = LauncherRunController(
            probe = probe,
            outcomes = FakeOutcomeStore(),
            clock = { now },
            handoffGraceMs = 5_000L,
        )

        assertNotNull(controller.beginLaunch("26.3", 100))
        controller.markGameStarted()
        controller.onLauncherBackgrounded()
        now += 100L
        probe.historical = ProcessExitClassification.Abnormal("oom", null)

        assertEquals(
            LauncherRunState.ExitedAbnormally("26.3", "oom", null),
            controller.syncWithGameProcess(),
        )
    }

    @Test
    fun staysRunningUntilGracePeriodElapsesWhenProcessNeverAppearedOrBackgrounded() {
        val probe = FakeProbe()
        var now = 1000L
        val controller = LauncherRunController(
            probe = probe,
            outcomes = FakeOutcomeStore(),
            clock = { now },
            handoffGraceMs = 5_000L,
        )

        assertNotNull(controller.beginLaunch("26.3", 100))
        controller.markGameStarted()

        now = 5999L
        assertEquals(LauncherRunState.Running("26.3", handedOff = false), controller.syncWithGameProcess())

        now = 6000L
        assertEquals(
            LauncherRunState.ExitedAbnormally("26.3", appString(R.string.game_exit_unexpected), null),
            controller.syncWithGameProcess(),
        )
    }

    @Test
    fun coldRestartRecoversRunningStateAndMatchesOutcomeByPid() {
        val probe = FakeProbe().apply { pid = 9999 }
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(probe, outcomes, clock = { 0L })

        assertEquals(LauncherRunState.Running(instanceId = null), controller.syncWithGameProcess())

        // Stale outcome from a different pid must not match; matching pid consumes cleanly.
        outcomes.write(GameSessionOutcome("old", 1111, GameExitKind.NORMAL, exitCode = 0))
        probe.historical = ProcessExitClassification.Abnormal("crash", "segfault")
        probe.pid = null
        assertEquals(
            LauncherRunState.ExitedAbnormally(null, "crash", "segfault"),
            controller.syncWithGameProcess(),
        )
        controller.dismissResult()

        // Cold restart followed by normal exit recorded for the recovered pid -> Idle.
        probe.pid = 7777
        assertEquals(LauncherRunState.Running(instanceId = null), controller.syncWithGameProcess())
        outcomes.write(GameSessionOutcome("recovered", 7777, GameExitKind.NORMAL, exitCode = 0))
        probe.pid = null
        assertEquals(LauncherRunState.Idle, controller.syncWithGameProcess())
    }

    @Test
    fun reportsJavaCrashFromSessionEvenIfPidWasNeverObserved() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe, outcomes, clock = { 0L }, sessionIdFactory = { "fast-crash" },
        )
        controller.beginLaunch("26.4", R.string.opening_game)
        controller.markGameStarted()
        controller.onLauncherBackgrounded()
        outcomes.write(GameSessionOutcome("fast-crash", 711, GameExitKind.JAVA_CRASH, detail = "java.lang.AssertionError"))

        assertEquals(
            LauncherRunState.ExitedAbnormally("26.4", appString(R.string.game_exit_crash), "PID 711\njava.lang.AssertionError"),
            controller.syncWithGameProcess(),
        )
    }

    @Test
    fun ignoresOlderCrashWithReusedPidAfterLauncherRecreation() {
        val probe = FakeProbe().apply { pid = 711 }
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(probe, outcomes, clock = { 0L }, wallClock = { 200L })
        controller.syncWithGameProcess()
        outcomes.write(GameSessionOutcome("old", 711, GameExitKind.JAVA_CRASH, recordedAtEpochMs = 100L))
        probe.pid = null
        probe.historical = ProcessExitClassification.Normal

        assertEquals(LauncherRunState.Idle, controller.syncWithGameProcess())
    }

    @Test
    fun forceStopKillsLiveProcessReturnsToIdleAndClearsOutcome() {
        val probe = FakeProbe()
        val outcomes = FakeOutcomeStore()
        val controller = LauncherRunController(
            probe = probe,
            outcomes = outcomes,
            clock = { 0L },
            sessionIdFactory = { "s5" },
        )

        assertEquals("s5", controller.beginLaunch("26.3", 100))
        probe.pid = 777
        controller.markGameStarted()
        outcomes.write(GameSessionOutcome("s5", 777, GameExitKind.NON_ZERO_EXIT, exitCode = 137))

        controller.forceStopGame()
        assertEquals(listOf(777), probe.killedPids)
        assertEquals(LauncherRunState.Idle, controller.state.value)
        assertNull(outcomes.outcome)
    }

    @Test
    fun handedOffTransitionsOnBackgroundingOrLiveSplitScreenTimeout() {
        val probe = FakeProbe()
        var now = 1000L
        val controller = LauncherRunController(probe, FakeOutcomeStore(), clock = { now })

        assertNotNull(controller.beginLaunch("26.3", 100))
        controller.markGameStarted()
        assertEquals(LauncherRunState.Running("26.3", handedOff = false), controller.state.value)

        controller.onLauncherBackgrounded()
        assertEquals(LauncherRunState.Running("26.3", handedOff = true), controller.state.value)
        controller.forceStopGame()

        assertNotNull(controller.beginLaunch("26.3", 100))
        controller.markGameStarted()
        probe.pid = 888
        now = 1599L
        assertEquals(LauncherRunState.Running("26.3", handedOff = false), controller.syncWithGameProcess())
        now = 1600L
        assertEquals(LauncherRunState.Running("26.3", handedOff = true), controller.syncWithGameProcess())
    }
}
