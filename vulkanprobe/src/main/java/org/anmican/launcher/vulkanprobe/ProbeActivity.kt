/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.vulkanprobe

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Process
import android.widget.TextView
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver
import org.anmican.vulkan.VulkanProbe
import java.io.File
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

class ProbeActivity : Activity() {
    private var pendingApproval: CompletableFuture<Boolean>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "host"
        setContentView(TextView(this).apply {
            text = "正在检测：${Reports.modes.getValue(mode)}\n完成后自动返回。返回键可中止本次检测。"
            textSize = 18f; setPadding(24, 48, 24, 24)
        })
        thread(name = "vulkan-probe") {
            var identity = ""
            val body = try {
                val caps = when (mode) {
                    "host" -> VulkanProbe.inspect(this)
                    "bundled", "custom" -> {
                        val bundled = mode == "bundled"
                        val dir = noBackupFilesDir.resolve("probe-drivers").apply { mkdirs() }
                        val file = File.createTempFile("libvulkan-", ".so", dir)
                        try {
                            val name = if (bundled) "libvulkan_freedreno.so" else "所选 Vulkan 驱动"
                            val input =
                                if (bundled) assets.open(name) else contentResolver.openInputStream(
                                    requireNotNull(intent.data) { "没有选择驱动文件" })
                            val hash = checkNotNull(input).use { ProbeDriverImport.copy(it, file) }
                            val imported = KnownVulkanDrivers.identify(this, name, hash)
                            if (!bundled && !approve(imported, "导入")) throw DriverCancelled()
                            val loading = KnownVulkanDrivers.identify(this, file, name)
                            identity =
                                "$name\n来源：${loading.source ?: intent.data ?: "未知"}\nSO SHA-256：${loading.sha256}\n"
                            if (!approve(loading, "加载并检测")) throw DriverCancelled()
                            check(DriverBinary.sha256(file) == loading.sha256) { "Vulkan 驱动文件已变更，请重新确认后再检测" }
                            VulkanProbe.inspect(this, VulkanDriver.Custom(file))
                        } finally {
                            file.delete()
                        }
                    }

                    else -> error("未知检测模式：$mode")
                }
                buildString {
                    appendLine(caps.summary())
                    appendLine("设备：${caps.deviceName}\nVulkan：${caps.apiVersion}\n驱动 ID：${caps.driverId}")
                    appendLine("能力基线：${if (caps.ok) "通过" else "未通过（仅针对当前驱动）"}")
                    if (caps.error.isNotEmpty()) appendLine("原生错误：${caps.error}")
                    caps.requirements.forEach {
                        appendLine("${if (it.supported) "✓" else "✗"} ${if (it.required) "必需" else "可选"} ${it.kind}: ${it.name}")
                    }
                    appendLine("\n这份报告只验证当前驱动的 Vulkan 能力基线，不验证游戏画面或全部运行时行为。")
                }
            } catch (_: DriverCancelled) {
                "已取消驱动操作。"
            } catch (t: Throwable) {
                android.util.Log.e("AnmicanLauncher/VulkanProbe", "检测失败", t)
                "检测失败，未获得完整能力结论：\n${t.stackTraceToString()}"
            }
            try {
                Reports.write(this, mode, Reports.report(mode, identity + body))
            } finally {
                runOnUiThread { finish() }
            }
        }
    }

    private fun approve(identity: KnownVulkanDrivers.Identity, action: String): Boolean {
        if (identity.known) return true
        val decision = CompletableFuture<Boolean>()
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                decision.complete(false)
                return@runOnUiThread
            }
            pendingApproval = decision
            AlertDialog.Builder(this)
                .setTitle("未知 Vulkan 驱动")
                .setMessage("${identity.name}\nSHA-256：${identity.sha256}\n\n此驱动可能有风险。是否继续$action？")
                .setPositiveButton("无视风险并继续") { _, _ -> decision.complete(true) }
                .setNegativeButton("取消") { _, _ -> decision.complete(false) }
                .setOnDismissListener {
                    decision.complete(false)
                    if (pendingApproval === decision) pendingApproval = null
                }
                .show()
        }
        return decision.get()
    }

    private class DriverCancelled : Exception()

    override fun onDestroy() {
        pendingApproval?.complete(false)
        super.onDestroy()
        // loader、HAL 与 hook 状态无法通过关闭 Activity 复原。每次检测结束回收
        // :probe 进程，使下次候选从新进程开始；返回键中止也走相同清理路径。
        if (isFinishing) Process.killProcess(Process.myPid())
    }
}
