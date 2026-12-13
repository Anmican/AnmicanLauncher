/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.vulkanprobe

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** UI 进程不加载 Vulkan；宿主与候选驱动分别进入新的 :probe 进程。 */
class MainActivity : Activity() {
    private lateinit var reports: TextView
    private var pendingDriverUri: android.net.Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(
            24,
            24,
            24,
            24
        )
        }

        fun text(value: String) {
            layout.addView(TextView(this).apply { text = value; textSize = 16f })
        }

        fun button(label: String, action: () -> Unit) {
            layout.addView(Button(this).apply { text = label; setOnClickListener { action() } })
        }
        text(getString(R.string.probe_title))
        text(getString(R.string.probe_system_driver_hint))
        button(getString(R.string.probe_check_system_driver)) { startProbe("host") }
        if ("libvulkan_freedreno.so" in assets.list("").orEmpty()) {
            button(getString(R.string.probe_check_bundled_turnip_select_gpus_only)) { startProbe("bundled") }
        }
        button(getString(R.string.probe_choose_and_check_another_so)) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }, 1)
        }
        text(getString(R.string.probe_custom_driver_hint))
        button(getString(R.string.probe_copy_report)) {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("VulkanProbe", reports.text))
            Toast.makeText(this, getString(R.string.probe_report_copied), Toast.LENGTH_SHORT).show()
        }
        reports = TextView(this).apply { setTextIsSelectable(true); textSize = 13f }
        layout.addView(reports)
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun startProbe(mode: String, data: android.net.Uri? = null) {
        Reports.write(
            this,
            mode,
            Reports.report(this, mode, getString(R.string.probe_checking_hint), true)
        )
        startActivity(Intent(this, ProbeActivity::class.java).putExtra("mode", mode).setData(data))
    }

    @Deprecated("Android Activity callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) data?.data?.let {
            pendingDriverUri = it
        }
    }

    override fun onResume() {
        super.onResume()
        reports.text = Reports.modes.keys.mapNotNull { mode ->
            Reports.read(this, mode)?.let { result ->
                if (result.getBoolean("running")) {
                    result.put("running", false).put(
                        "report", result.getString("report") +
                                getString(R.string.probe_interrupted_check)
                    )
                    Reports.write(this, mode, result)
                }
                DateFormat.getDateTimeInstance()
                    .format(Date(result.getLong("time"))) + "\n" + result.getString("report")
            }
        }.joinToString("\n\n────────────\n\n").ifEmpty { getString(R.string.probe_no_report_yet) }
        // 选择器结果先于 onResume 送达；恢复后再启动，避免把刚写的运行标记误报为中断。
        pendingDriverUri?.let { uri -> pendingDriverUri = null; startProbe("custom", uri) }
    }
}
