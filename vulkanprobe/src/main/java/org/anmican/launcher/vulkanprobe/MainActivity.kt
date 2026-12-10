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
        text("Anmican VulkanProbe · 安装前环境检测")
        text("先检查系统驱动，再按需测试候选驱动。某个驱动失败只代表该设备与该驱动组合失败；通过能力基线也不等于游戏完全兼容。")
        button("检测系统驱动") { startProbe("host") }
        if ("libvulkan_freedreno.so" in assets.list("").orEmpty()) {
            button("检测随包 Turnip（不适用于所有 GPU）") { startProbe("bundled") }
        }
        button("选择其他驱动 .so 并检测") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }, 1)
        }
        text("其他驱动需为 arm64 单个 .so；需要私有依赖库或厂商专用加载机制的驱动可能不适用当前加载器。")
        button("复制检测报告") {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("VulkanProbe", reports.text))
            Toast.makeText(this, "报告已复制", Toast.LENGTH_SHORT).show()
        }
        reports = TextView(this).apply { setTextIsSelectable(true); textSize = 13f }
        layout.addView(reports)
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun startProbe(mode: String, data: android.net.Uri? = null) {
        Reports.write(
            this,
            mode,
            Reports.report(mode, "正在检测；如果进程异常退出，将在返回后标记为中断。", true)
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
                                "\n检测进程崩溃或被终止，未获得完整结论。原生错误请查看 logcat / tombstone；不能据此判定设备不支持 Vulkan。"
                    )
                    Reports.write(this, mode, result)
                }
                DateFormat.getDateTimeInstance()
                    .format(Date(result.getLong("time"))) + "\n" + result.getString("report")
            }
        }.joinToString("\n\n────────────\n\n").ifEmpty { "尚无检测报告。" }
        // 选择器结果先于 onResume 送达；恢复后再启动，避免把刚写的运行标记误报为中断。
        pendingDriverUri?.let { uri -> pendingDriverUri = null; startProbe("custom", uri) }
    }
}
