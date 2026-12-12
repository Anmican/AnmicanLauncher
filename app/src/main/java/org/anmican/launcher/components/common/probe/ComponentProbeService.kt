/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.probe

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcelable
import android.os.Process
import androidx.core.os.BundleCompat
import kotlinx.serialization.json.Json
import org.anmican.launcher.components.common.ProbeOutcome

internal interface ProbeRequest : Parcelable {
    fun execute(context: Context): ProbeResult
}

/** One request per process. Never loads external native code in the launcher process. */
internal class ComponentProbeService : Service() {
    private var started = false
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == STOP) {
            Process.killProcess(Process.myPid()); return@Handler true
        }
        if (message.what == RUN && !started) {
            started = true
            val args = message.data
            val reply = message.replyTo
            Thread({
                val result = runCatching { probe(args) }.getOrElse {
                    ProbeResult(ProbeOutcome.FAILED, it.message ?: it.toString())
                }
                val data = Bundle().apply {
                    putString(REPLY, Json.encodeToString(result))
                }
                runCatching {
                    reply.send(
                        Message.obtain().apply { what = RESULT; this.data = data })
                }
            }, "component-probe").start()
        }
        true
    })

    override fun onBind(intent: Intent): IBinder = messenger.binder
    override fun onUnbind(intent: Intent): Boolean {
        Process.killProcess(Process.myPid())
        return false
    }

    private fun probe(args: Bundle): ProbeResult {
        args.classLoader = ProbeRequest::class.java.classLoader
        val request =
            requireNotNull(BundleCompat.getParcelable(args, REQUEST, ProbeRequest::class.java))
        return request.execute(this)
    }

    companion object {
        const val REQUEST = "request"
        const val REPLY = "reply"
        const val RUN = 1;
        const val STOP = 2;
        const val RESULT = 3
    }
}
