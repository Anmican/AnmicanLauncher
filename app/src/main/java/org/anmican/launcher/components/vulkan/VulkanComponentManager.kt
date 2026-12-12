/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.components.common.operation.ComponentController
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.probe.ComponentProbeClient
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver
import java.util.UUID

internal class VulkanComponentManager private constructor(
    private val app: AnmicanApplication,
) {
    private val storage = VulkanDriverStorage(app.noBackupFilesDir)
    private val environment = environmentFingerprint(app)
    private val store = app.componentSettings.vulkan
    private val operations = ComponentOperations(store)
    private val controller = ComponentController(store, environment)
    val state = controller.state

    init {
        controller.load(::initializeCatalog)
    }

    private suspend fun initializeCatalog() {
        operations.recoverPending(::deleteFiles) { record, error ->
            controller.initializationProblem("未完成的 Vulkan 操作暂时无法清理，请退出游戏后重启启动器：${record.name}\n${error.message}")
        }
        store.register(VulkanRecord("vulkan:system", "系统 Vulkan", VulkanDetails(VulkanSource.SYSTEM)))
        if (BundledVulkanDriver.find(app) != null) {
            store.register(VulkanRecord("vulkan:bundled", "随包 Vulkan", VulkanDetails(VulkanSource.BUNDLED)))
        } else {
            store.remove("vulkan:bundled")
        }
    }

    suspend fun prepareForLaunch(version: MinecraftVersion): Pair<String, VulkanDriver> {
        val record = store.read().requireSelected(environment)
        val caps = checkNotNull(record.probe?.vulkanCapabilities) { "请重新检测 Vulkan 驱动" }
        MinecraftVulkanRequirements.check(version, caps)
        return record.id to storage.acquireUse(record.id).use {
            storage.resolveDriver(record.details.source, app, record.id, record.sha256)
        }
    }

    fun select(id: String) = controller.run("正在选择") {
        store.select(id, environment)
        "操作完成"
    }

    fun rename(id: String, name: String) = controller.run("正在改名") {
        store.rename(id, name)
        "操作完成"
    }

    fun remove(id: String) = controller.run("正在删除") {
        val record = store.record(id)
        operations.delete(record) { deleteFiles(record) }
        "操作完成"
    }

    fun importDriver(uri: Uri, approve: suspend (KnownVulkanDrivers.Identity) -> Boolean) =
        controller.run(
            "正在导入", startTask = { app.tasks.start("导入 VULKAN · Vulkan 驱动") },
        ) { progress ->
            val record = VulkanRecord(
                UUID.randomUUID().toString(), "Vulkan 驱动", VulkanDetails(VulkanSource.IMPORTED),
            )
            operations.install(record, removeFiles = { storage.remove(record.id) }) {
                val imported = storage.importDriver(app, uri, record.id, record.name)
                val identity = KnownVulkanDrivers.identify(app, imported.name, imported.sha256)
                if (!identity.known) {
                    progress("等待确认未知 Vulkan 驱动")
                    if (!approve(identity)) throw CancellationException("已取消导入")
                }
                snapshot(record.copy(name = imported.name, sha256 = imported.sha256))
            }
            "导入完成，检测通过后才能选择使用。"
        }

    fun testDriver(id: String, selectAfter: Boolean) = controller.run("正在检测", probeId = id) {
        storage.acquireUse(id).use {
            val checked = snapshot(store.record(id))
            operations.check(checked, environment, selectAfter) {
                ComponentProbeClient.run(
                    app,
                    VulkanProbeRequest(checked.id, checked.details.source, checked.sha256)
                )
            }
        }
        "操作完成"
    }

    private fun snapshot(record: VulkanRecord) = record.readFiles {
        storage.acquireUse(record.id).use { inspect(record) }
    }

    private fun inspect(record: VulkanRecord): VulkanRecord {
        val details = record.details
        if (details.source == VulkanSource.IMPORTED) {
            val file = storage.file(record.id)
            check(file.isFile) { "导入的驱动文件不存在" }
            check(record.sha256 != null) { "驱动缺少导入记录，请重新导入" }
            check(DriverBinary.sha256(file) == record.sha256) { "驱动文件已变更，请重新导入" }
            return record.copy(sizeBytes = file.length())
        }
        if (details.source == VulkanSource.SYSTEM) return record
        val info = BundledVulkanDriver.require(app).inspect()
        return record.copy(sha256 = info.sha256, sizeBytes = info.sizeBytes)
    }

    private fun deleteFiles(record: VulkanRecord) {
        if (record.details.source == VulkanSource.IMPORTED) storage.remove(record.id)
    }

    companion object {
        @Volatile
        private var instance: VulkanComponentManager? = null
        fun get(app: Application): VulkanComponentManager = instance ?: synchronized(this) {
            instance ?: VulkanComponentManager(app as AnmicanApplication).also { instance = it }
        }
    }
}
