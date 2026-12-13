/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.probe

import org.anmican.launcher.Messages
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
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration.Companion.milliseconds

internal object ComponentProbeClient {
    private val mutex = Mutex()
    private var unavailable = false

    suspend fun run(context: Context, request: ProbeRequest): JsonObject = try {
        mutex.withLock { execute(context, request) }
    } catch (error: Exception) {
        if (error !is CancellationException) Log.e("ComponentProbe", Messages.checkFailed, error)
        throw error
    }

    private suspend fun execute(context: Context, request: ProbeRequest): JsonObject {
        check(!unavailable) { Messages.previousCheckStillRunning }
        return withContext(Dispatchers.Main.immediate) {
            val result = CompletableDeferred<JsonObject>()
            val died = CompletableDeferred<Unit>()
            var remote: Messenger? = null
            var binder: IBinder? = null
            val death = IBinder.DeathRecipient {
                died.complete(Unit)
                result.completeExceptionally(IllegalStateException(Messages.probeExited))
            }
            val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what == ComponentProbeService.RESULT) {
                    val response = msg.data.getString(ComponentProbeService.REPLY)
                    try {
                        checkNotNull(response) { Messages.probeFailure }
                        result.complete(Json.decodeFromString<JsonObject>(response))
                    } catch (error: Exception) {
                        result.completeExceptionally(error)
                    }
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
                        result.completeExceptionally(error)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    death.binderDied()
                }

                override fun onBindingDied(name: ComponentName) {
                    death.binderDied()
                }

                override fun onNullBinding(name: ComponentName) {
                    result.completeExceptionally(IllegalStateException(Messages.cannotConnectToCheckProcess))
                }
            }
            val bound = context.bindService(
                Intent(context, ComponentProbeService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
            check(bound) { Messages.cannotStartCheckProcess }
            try {
                withTimeoutOrNull(90_000.milliseconds) { result.await() } ?: error(Messages.checkTimedOut90Seconds)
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
                        error(Messages.checkStillRunning)
                    }
                    runCatching { binder?.unlinkToDeath(death, 0) }
                }
            }
        }
    }
}
