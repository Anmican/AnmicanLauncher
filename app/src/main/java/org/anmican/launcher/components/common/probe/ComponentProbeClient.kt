/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.probe

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.anmican.launcher.components.common.ProbeOutcome
import kotlin.time.Duration.Companion.milliseconds

internal object ComponentProbeClient {
    private val mutex = Mutex()
    private var unavailable = false

    suspend fun run(context: Context, request: ProbeRequest): ProbeResult = mutex.withLock {
        check(!unavailable) { "上次检测进程未能退出，请重启启动器" }
        withContext(Dispatchers.Main.immediate) {
            val result = CompletableDeferred<ProbeResult>()
            val died = CompletableDeferred<Unit>()
            var remote: Messenger? = null
            var binder: IBinder? = null
            val death = IBinder.DeathRecipient {
                died.complete(Unit)
                result.complete(ProbeResult(ProbeOutcome.FAILED, "检测进程意外退出，组件未通过检测"))
            }
            val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what == ComponentProbeService.RESULT) {
                    val response = msg.data.getString(ComponentProbeService.REPLY)
                    val probe =
                        runCatching { Json.decodeFromString<ProbeResult>(requireNotNull(response)) }
                            .getOrElse { ProbeResult(ProbeOutcome.FAILED, "无法读取检测结果") }
                    result.complete(probe)
                }
                true
            })
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    try {
                        binder = service
                        service.linkToDeath(death, 0)
                        remote = Messenger(service)
                        remote.send(Message.obtain().apply {
                            what = ComponentProbeService.RUN
                            replyTo = reply
                            data = Bundle().apply {
                                putParcelable(
                                    ComponentProbeService.REQUEST,
                                    request
                                )
                            }
                        })
                    } catch (error: Exception) {
                        result.complete(ProbeResult(ProbeOutcome.FAILED, error.toString()))
                    }
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    death.binderDied()
                }

                override fun onBindingDied(name: ComponentName) {
                    death.binderDied()
                }

                override fun onNullBinding(name: ComponentName) {
                    result.complete(ProbeResult(ProbeOutcome.FAILED, "无法连接检测进程"))
                }
            }
            val bound = context.bindService(
                Intent(context, ComponentProbeService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
            check(bound) { "无法启动检测进程" }
            try {
                withTimeoutOrNull(90_000.milliseconds) { result.await() } ?: ProbeResult(
                    ProbeOutcome.FAILED,
                    "检测超时（90 秒）"
                )
            } finally {
                withContext(NonCancellable) {
                    runCatching {
                        remote?.send(
                            Message.obtain().apply { what = ComponentProbeService.STOP })
                    }
                    context.unbindService(connection)
                    // Do not start another probe until the previous native process has exited.
                    if (binder != null && withTimeoutOrNull(10_000.milliseconds) { died.await(); true } != true) {
                        unavailable = true
                        error("检测进程未能退出，请重启启动器后重试")
                    }
                    runCatching { binder?.unlinkToDeath(death, 0) }
                }
            }
        }
    }
}
