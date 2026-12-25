/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.probe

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
import kotlin.time.Duration.Companion.milliseconds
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
import org.anmican.launcher.R

internal object ComponentProbeClient {
    private val mutex = Mutex()
    private var unavailable = false

    suspend fun run(context: Context, request: ProbeRequest): JsonObject = try {
        mutex.withLock { execute(context, request) }
    } catch (error: Exception) {
        if (error !is CancellationException) Log.e("ComponentProbe", context.getString(R.string.check_failed), error)
        throw error
    }

    private suspend fun execute(context: Context, request: ProbeRequest): JsonObject {
        check(!unavailable) { context.getString(R.string.previous_check_still_running) }
        return withContext(Dispatchers.Main.immediate) {
            val result = CompletableDeferred<JsonObject>()
            val died = CompletableDeferred<Unit>()
            var remote: Messenger? = null
            var binder: IBinder? = null
            val death = IBinder.DeathRecipient {
                died.complete(Unit)
                result.completeExceptionally(IllegalStateException(context.getString(R.string.probe_exited)))
            }
            val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what == ComponentProbeService.RESULT) {
                    val errorText = msg.data.getString(ComponentProbeService.ERROR)
                    val response = msg.data.getString(ComponentProbeService.REPLY)
                    try {
                        if (errorText != null) throw IllegalStateException(errorText)
                        checkNotNull(response) { context.getString(R.string.probe_failure) }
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
                                putParcelable(ComponentProbeService.REQUEST, request)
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
                    result.completeExceptionally(IllegalStateException(context.getString(R.string.cannot_connect_to_check_process)))
                }
            }
            val bound = context.bindService(
                Intent(context, ComponentProbeService::class.java),
                connection,
                Context.BIND_AUTO_CREATE,
            )
            check(bound) { context.getString(R.string.cannot_start_check_process) }
            try {
                withTimeoutOrNull(90_000.milliseconds) { result.await() }
                    ?: error(context.getString(R.string.check_timed_out_90_seconds))
            } finally {
                withContext(NonCancellable) {
                    try {
                        remote?.send(Message.obtain().apply { what = ComponentProbeService.STOP })
                    } catch (_: Exception) {
                    }
                    context.unbindService(connection)
                    // Do not start another probe until the previous native process has exited.
                    if (binder != null && withTimeoutOrNull(10_000.milliseconds) { died.await(); true } != true) {
                        unavailable = true
                        error(context.getString(R.string.check_still_running))
                    }
                    try {
                        binder?.unlinkToDeath(death, 0)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
