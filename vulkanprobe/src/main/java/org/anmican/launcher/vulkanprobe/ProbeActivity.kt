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
import java.io.File
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver
import org.anmican.vulkan.VulkanProbe

class ProbeActivity : Activity() {
    private var pendingApproval: CompletableFuture<Boolean>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "host"
        setContentView(TextView(this).apply {
            text = getString(R.string.probe_checking_driver, getString(Reports.modes.getValue(mode)))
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
                            val name = if (bundled) "libvulkan_freedreno.so" else getString(R.string.probe_selected_vulkan_driver)
                            val input =
                                if (bundled) assets.open(name) else contentResolver.openInputStream(
                                    requireNotNull(intent.data) { getString(R.string.probe_no_driver_file_selected) })
                            val hash = checkNotNull(input).use { ProbeDriverImport.copy(it, file) }
                            val imported = KnownVulkanDrivers.identify(this, name, hash)
                            if (!bundled && !approve(imported, getString(R.string.probe_import_label))) throw DriverCancelled()
                            val loading = KnownVulkanDrivers.identify(this, file, name)
                            identity =
                                getString(R.string.probe_driver_source, name, loading.source ?: intent.data ?: getString(R.string.probe_unknown), loading.sha256)
                            if (!approve(loading, getString(R.string.probe_load_and_check))) throw DriverCancelled()
                            check(DriverBinary.sha256(file) == loading.sha256) { getString(R.string.probe_driver_changed) }
                            VulkanProbe.inspect(this, VulkanDriver.Custom(file))
                        } finally {
                            file.delete()
                        }
                    }

                    else -> error(getString(R.string.probe_unknown_check_mode, mode))
                }
                caps.report(this)
            } catch (_: DriverCancelled) {
                getString(R.string.probe_driver_operation_canceled)
            } catch (error: DriverBinary.InvalidDriver) {
                getString(error.reason)
            } catch (_: ProbeDriverImport.DestinationExists) {
                getString(R.string.probe_driver_already_exists)
            } catch (t: Throwable) {
                android.util.Log.e("AnmicanLauncher/VulkanProbe", getString(R.string.probe_check_failed), t)
                getString(R.string.probe_check_failed_incomplete_results, t.stackTraceToString())
            }
            try {
                Reports.write(this, mode, Reports.report(this, mode, identity + body))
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
                .setTitle(getString(R.string.probe_unknown_vulkan_driver))
                .setMessage(getString(R.string.probe_driver_warning, identity.name, identity.sha256, action))
                .setPositiveButton(getString(R.string.probe_accept_risk_and_continue)) { _, _ -> decision.complete(true) }
                .setNegativeButton(getString(R.string.probe_cancel)) { _, _ -> decision.complete(false) }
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
