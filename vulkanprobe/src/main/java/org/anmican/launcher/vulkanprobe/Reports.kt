/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.vulkanprobe

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import org.json.JSONObject

object Reports {
    val modes = linkedMapOf(
        "host" to R.string.probe_system_driver,
        "bundled" to R.string.probe_bundled_turnip_driver,
        "custom" to R.string.probe_manually_selected_driver
    )

    fun report(context: Context, mode: String, body: String, running: Boolean = false): JSONObject = JSONObject()
        .put("mode", mode).put("running", running).put("time", System.currentTimeMillis())
        .put(
            "report", "${context.getString(modes.getValue(mode))}\n" +
                    "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                    "${Build.FINGERPRINT}\n\n$body"
        )

    private fun file(context: Context, mode: String): AtomicFile {
        require(mode in modes)
        return AtomicFile(context.noBackupFilesDir.resolve("$mode.json"))
    }

    fun read(context: Context, mode: String): JSONObject? {
        val file = file(context, mode)
        if (!file.baseFile.exists()) return null
        return JSONObject(file.openRead().bufferedReader().use { it.readText() })
    }

    fun write(context: Context, mode: String, report: JSONObject) {
        val file = file(context, mode)
        val stream = file.startWrite()
        try {
            stream.write(report.toString(2).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (t: Throwable) {
            file.failWrite(stream)
            throw t
        }
    }
}
