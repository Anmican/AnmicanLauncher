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
            text = Messages.checkingDriver(Reports.modes.getValue(mode))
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
                            val name = if (bundled) "libvulkan_freedreno.so" else Messages.selectedVulkanDriver
                            val input =
                                if (bundled) assets.open(name) else contentResolver.openInputStream(
                                    requireNotNull(intent.data) { Messages.noDriverFileSelected })
                            val hash = checkNotNull(input).use { ProbeDriverImport.copy(it, file) }
                            val imported = KnownVulkanDrivers.identify(this, name, hash)
                            if (!bundled && !approve(imported, Messages.importLabel)) throw DriverCancelled()
                            val loading = KnownVulkanDrivers.identify(this, file, name)
                            identity =
                                Messages.driverSource(name, loading.source ?: intent.data ?: Messages.unknown, loading.sha256)
                            if (!approve(loading, Messages.loadAndCheck)) throw DriverCancelled()
                            check(DriverBinary.sha256(file) == loading.sha256) { Messages.driverChanged }
                            VulkanProbe.inspect(this, VulkanDriver.Custom(file))
                        } finally {
                            file.delete()
                        }
                    }

                    else -> error(Messages.unknownCheckMode(mode))
                }
                caps.report(this)
            } catch (_: DriverCancelled) {
                Messages.driverOperationCanceled
            } catch (t: Throwable) {
                android.util.Log.e("AnmicanLauncher/VulkanProbe", Messages.checkFailed, t)
                Messages.checkFailedIncompleteResults(t.stackTraceToString())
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
                .setTitle(Messages.unknownVulkanDriver)
                .setMessage(Messages.driverWarning(identity.name, identity.sha256, action))
                .setPositiveButton(Messages.acceptRiskAndContinue) { _, _ -> decision.complete(true) }
                .setNegativeButton(Messages.cancel) { _, _ -> decision.complete(false) }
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
