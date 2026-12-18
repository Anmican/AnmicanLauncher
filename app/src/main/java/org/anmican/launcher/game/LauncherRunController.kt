/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.annotation.StringRes
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.ui.LaunchError

sealed interface LauncherRunState {
    data object Idle : LauncherRunState

    data class Preparing(
        val instanceId: String,
        @StringRes val progressRes: Int,
    ) : LauncherRunState

    data class Running(
        val instanceId: String? = null,
        val handedOff: Boolean = true,
    ) : LauncherRunState

    data class LaunchFailed(
        val instanceId: String,
        val error: LaunchError,
    ) : LauncherRunState

    data class ExitedAbnormally(
        val instanceId: String? = null,
        val summary: String,
        val detail: String? = null,
    ) : LauncherRunState

    val isGameActive: Boolean get() = this is Preparing || this is Running
}

internal sealed interface ProcessExitClassification {
    data object Normal : ProcessExitClassification
    data object UserRequested : ProcessExitClassification
    data class Abnormal(val summary: String, val detail: String? = null) : ProcessExitClassification
}

internal interface GameProcessProbe {
    fun gameProcessPid(): Int?
    fun killProcess(pid: Int)
    fun historicalExit(pid: Int?, launchedAfterEpochMs: Long?, sessionId: String?): ProcessExitClassification?
}

internal class AndroidGameProcessProbe(private val context: Context) : GameProcessProbe {
    private val gameProcessName = "${context.applicationInfo.processName}:game"

    override fun gameProcessPid(): Int? {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        return manager.runningAppProcesses
            ?.firstOrNull { it.processName == gameProcessName }
            ?.pid
    }

    override fun killProcess(pid: Int) {
        Process.killProcess(pid)
    }

    override fun historicalExit(pid: Int?, launchedAfterEpochMs: Long?, sessionId: String?): ProcessExitClassification? {
        if (pid == null && launchedAfterEpochMs == null) return null
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val reasons = try {
            manager.getHistoricalProcessExitReasons(context.packageName, pid ?: 0, 10)
        } catch (_: RuntimeException) {
            return null
        }.filter {
            it.processName == gameProcessName && (pid == null || it.pid == pid) &&
                (launchedAfterEpochMs == null || it.timestamp >= launchedAfterEpochMs)
        }
        val marker = sessionId?.let { GAME_SESSION_MARKER + it }
        val info = if (marker == null) reasons.firstOrNull() else {
            reasons.firstOrNull { it.processStateSummary?.decodeToString() == marker }
                ?: reasons.firstOrNull {
                    it.processStateSummary?.decodeToString()?.startsWith(GAME_SESSION_MARKER) != true
                }
        }
        info ?: return null

        return when (info.reason) {
            ApplicationExitInfo.REASON_USER_REQUESTED -> ProcessExitClassification.UserRequested
            ApplicationExitInfo.REASON_LOW_MEMORY -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_low_memory),
                formatExitDetail(info),
            )
            ApplicationExitInfo.REASON_CRASH_NATIVE -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_native_crash),
                formatExitDetail(info),
            )
            ApplicationExitInfo.REASON_CRASH -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_crash),
                formatExitDetail(info),
            )
            ApplicationExitInfo.REASON_ANR -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_anr),
                formatExitDetail(info),
            )
            ApplicationExitInfo.REASON_SIGNALED -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_signaled),
                formatExitDetail(info),
            )
            ApplicationExitInfo.REASON_EXIT_SELF -> if (info.status == 0) {
                ProcessExitClassification.Normal
            } else {
                ProcessExitClassification.Abnormal(
                    context.getString(R.string.game_exit_code, info.status),
                    formatExitDetail(info),
                )
            }
            else -> ProcessExitClassification.Abnormal(
                context.getString(R.string.game_exit_unexpected),
                formatExitDetail(info),
            )
        }
    }

    private fun formatExitDetail(info: ApplicationExitInfo): String = buildString {
        append("PID ").append(info.pid)
        if (info.status != 0 && (info.reason == ApplicationExitInfo.REASON_SIGNALED ||
                info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE)
        ) {
            append(" · status=").append(info.status)
        }
        info.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
            append('\n').append(redactExitDetail(it).take(2048))
        }
        traceDetail(info)?.let { append("\n\n").append(it) }
    }

    private fun traceDetail(info: ApplicationExitInfo): String? = try {
        when (info.reason) {
            ApplicationExitInfo.REASON_ANR -> info.traceInputStream?.use { trace ->
                // Keep just the main thread's Java frames. The ANR dump can contain other processes.
                trace.readDiagnosticPrefix(32 * 1024).decodeToString().lineSequence()
                    .dropWhile { !it.startsWith("----- pid ${info.pid} ") }
                    .drop(1)
                    .takeWhile { !it.startsWith("-----") }
                    .dropWhile { !it.startsWith("\"main\" ") }
                    .drop(1)
                    .takeWhile { it.isNotBlank() && !it.startsWith('"') }
                    .map { it.trimStart() }
                    .filter { it.startsWith("at ") }
                    .take(48)
                    .joinToString("\n") { redactExitDetail(it).take(256) }
                    .takeIf { it.isNotBlank() }
                    ?.let { context.getString(R.string.game_exit_anr_main_thread) + "\n" + it }
            }
            ApplicationExitInfo.REASON_CRASH_NATIVE -> if (Build.VERSION.SDK_INT >= 31) {
                info.traceInputStream?.use { context.getString(R.string.game_exit_native_tombstone_available) }
            } else null
            else -> null
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

/**
 * Coordinates the launcher's game-session overlay lifecycle with the `:game` process.
 */
internal class LauncherRunController(
    private val probe: GameProcessProbe,
    private val outcomes: GameSessionOutcomeStore,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val sessionIdFactory: () -> String = { UUID.randomUUID().toString() },
    private val handoffGraceMs: Long = 5_000L,
) {
    private val lock = Any()
    private val syncLock = Any()
    private val mutableState = MutableStateFlow<LauncherRunState>(LauncherRunState.Idle)
    val state = mutableState.asStateFlow()

    private var activeSessionId: String? = null
    private var observedPid: Int? = null
    private var handedOffAtMs: Long? = null
    private var launchedAtEpochMs: Long? = null
    private var leftForegroundAfterHandoff = false

    fun beginLaunch(instanceId: String, @StringRes initialProgressRes: Int): String? {
        val livePid = probe.gameProcessPid()
        return synchronized(lock) {
            if (mutableState.value !is LauncherRunState.Idle) return@synchronized null
            if (livePid != null) {
                enterProcessRunningLocked(livePid)
                return@synchronized null
            }
            val sessionId = sessionIdFactory()
            resetTrackingLocked()
            activeSessionId = sessionId
            mutableState.value = LauncherRunState.Preparing(
                instanceId = instanceId,
                progressRes = initialProgressRes,
            )
            sessionId
        }
    }

    fun updateProgress(@StringRes progressRes: Int) = synchronized(lock) {
        val current = mutableState.value
        if (current is LauncherRunState.Preparing) {
            mutableState.value = current.copy(progressRes = progressRes)
        }
    }

    fun finishLaunchCancelled() = synchronized(lock) {
        if (mutableState.value is LauncherRunState.Preparing) {
            resetTrackingLocked()
            mutableState.value = LauncherRunState.Idle
        }
    }

    fun finishLaunchFailed(error: LaunchError) = synchronized(lock) {
        val current = mutableState.value
        if (current is LauncherRunState.Preparing) {
            resetTrackingLocked()
            mutableState.value = LauncherRunState.LaunchFailed(current.instanceId, error)
        }
    }

    fun markGameStarted(startedAtEpochMs: Long = wallClock()) {
        val livePid = probe.gameProcessPid()
        synchronized(lock) {
            val current = mutableState.value
            if (current is LauncherRunState.Preparing) {
                handedOffAtMs = clock()
                launchedAtEpochMs = startedAtEpochMs
                observedPid = livePid
                leftForegroundAfterHandoff = false
                mutableState.value = LauncherRunState.Running(
                    instanceId = current.instanceId,
                    handedOff = false,
                )
            }
        }
    }

    fun onLauncherBackgrounded() = synchronized(lock) {
        val current = mutableState.value
        if (current is LauncherRunState.Running) {
            leftForegroundAfterHandoff = true
            if (!current.handedOff) {
                mutableState.value = current.copy(handedOff = true)
            }
        }
    }

    fun syncWithGameProcess(): LauncherRunState = synchronized(syncLock) {
        val pid = probe.gameProcessPid()
        var exitInstanceId: String? = null
        var exitSessionId: String? = null
        var exitPid: Int? = null
        var exitEpochMs: Long? = null
        var expectedRunning: LauncherRunState.Running? = null

        val immediate = synchronized(lock) {
            when (val current = mutableState.value) {
                LauncherRunState.Idle -> {
                    if (pid != null) enterProcessRunningLocked(pid)
                    mutableState.value
                }

                is LauncherRunState.Preparing,
                is LauncherRunState.LaunchFailed,
                is LauncherRunState.ExitedAbnormally,
                -> current

                is LauncherRunState.Running -> {
                    if (pid != null) {
                        observedPid = pid
                        if (!current.handedOff && clock() - (handedOffAtMs ?: 0L) >= 600L) {
                            mutableState.value = current.copy(handedOff = true)
                        }
                        mutableState.value
                    } else {
                        val elapsed = clock() - (handedOffAtMs ?: 0L)
                        if (observedPid != null || leftForegroundAfterHandoff || elapsed >= handoffGraceMs) {
                            exitInstanceId = current.instanceId
                            exitSessionId = activeSessionId
                            exitPid = observedPid
                            exitEpochMs = launchedAtEpochMs
                            expectedRunning = current
                            null
                        } else {
                            current
                        }
                    }
                }
            }
        }
        if (immediate != null) return@synchronized immediate

        val nextState = classifyExit(exitInstanceId, exitSessionId, exitPid, exitEpochMs)
        synchronized(lock) {
            if (mutableState.value === expectedRunning) {
                resetTrackingLocked()
                mutableState.value = nextState
            }
            mutableState.value
        }
    }

    fun forceStopGame() = synchronized(syncLock) {
        val pid = probe.gameProcessPid()
        if (pid != null) probe.killProcess(pid)
        val [sessionId, trackedPid] = synchronized(lock) {
            val snapshot = activeSessionId to (observedPid ?: pid)
            resetTrackingLocked()
            mutableState.value = LauncherRunState.Idle
            snapshot
        }
        outcomes.clear(sessionId, trackedPid)
    }

    fun dismissResult() = synchronized(lock) {
        when (mutableState.value) {
            is LauncherRunState.LaunchFailed,
            is LauncherRunState.ExitedAbnormally,
            -> {
                resetTrackingLocked()
                mutableState.value = LauncherRunState.Idle
            }

            LauncherRunState.Idle,
            is LauncherRunState.Preparing,
            is LauncherRunState.Running,
            -> Unit
        }
    }

    private fun classifyExit(
        instanceId: String?,
        sessionId: String?,
        pid: Int?,
        launchedAfterEpochMs: Long?,
    ): LauncherRunState {
        // Check the session outcome file before ApplicationExitInfo because GameActivity.onDestroy()
        // always finishes with Process.killProcess(myPid()), which Android records as REASON_SIGNALED.
        val outcome = outcomes.consume(sessionId, pid)
        val recordedAt = outcome?.recordedAtEpochMs
        // After launcher recreation, only a PID is known until Android publishes that process's exit.
        val stale = sessionId == null && recordedAt != null &&
            launchedAfterEpochMs != null && recordedAt < launchedAfterEpochMs
        if (outcome != null && !stale) {
            return when (outcome.kind) {
                GameExitKind.NORMAL, GameExitKind.USER_CANCELLED -> LauncherRunState.Idle
                GameExitKind.NON_ZERO_EXIT -> LauncherRunState.ExitedAbnormally(
                    instanceId = instanceId,
                    summary = appString(R.string.game_exit_code, outcome.exitCode ?: -1),
                    detail = outcome.detail,
                )
                GameExitKind.LAUNCH_ERROR -> LauncherRunState.ExitedAbnormally(
                    instanceId = instanceId,
                    summary = appString(R.string.launch_failed),
                    detail = outcome.detail,
                )
                GameExitKind.JAVA_CRASH -> LauncherRunState.ExitedAbnormally(
                    instanceId = instanceId,
                    summary = appString(R.string.game_exit_crash),
                    detail = "PID ${outcome.pid}\n${outcome.detail.orEmpty()}",
                )
            }
        }
        return when (val historical = probe.historicalExit(pid, launchedAfterEpochMs, sessionId)) {
            ProcessExitClassification.Normal,
            ProcessExitClassification.UserRequested,
            -> LauncherRunState.Idle

            is ProcessExitClassification.Abnormal -> LauncherRunState.ExitedAbnormally(
                instanceId = instanceId,
                summary = historical.summary,
                detail = historical.detail,
            )

            null -> LauncherRunState.ExitedAbnormally(
                instanceId = instanceId,
                summary = appString(R.string.game_exit_unexpected),
                detail = null,
            )
        }
    }

    private fun enterProcessRunningLocked(pid: Int) {
        activeSessionId = null
        observedPid = pid
        handedOffAtMs = null
        launchedAtEpochMs = wallClock()
        leftForegroundAfterHandoff = false
        mutableState.value = LauncherRunState.Running(instanceId = null)
    }

    private fun resetTrackingLocked() {
        activeSessionId = null
        observedPid = null
        handedOffAtMs = null
        launchedAtEpochMs = null
        leftForegroundAfterHandoff = false
    }
}
