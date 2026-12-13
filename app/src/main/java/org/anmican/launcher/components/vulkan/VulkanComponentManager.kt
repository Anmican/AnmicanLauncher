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
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.operation.ComponentTasks
import org.anmican.launcher.components.common.probe.ComponentProbeClient
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import java.util.UUID

internal class VulkanComponentManager private constructor(
    private val app: Application,
    tasks: TaskRegistry
) {
    private val storage = VulkanDriverStorage(app.noBackupFilesDir)
    private val environment = environmentFingerprint(app)
    private val store = vulkanStore()
    private val operations = ComponentOperations(store)
    private val jobs = ComponentTasks(store, environment, tasks)
    val state = jobs.state

    init {
        jobs.load(::syncCatalog)
    }

    private suspend fun syncCatalog() {
        for (record in store.read().records.filter { it.operation != null }) {
            try {
                operations.recover(record) { deleteFiles(record) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                jobs.initializationProblem("未完成的 Vulkan 操作暂时无法清理，请退出游戏后刷新：${record.name}\n${error.message}")
            }
        }
        val previous = store.read().records.associateBy { it.id }
        val records = scanCatalog().map { candidate ->
            val record =
                previous[candidate.id]?.takeIf { it.details == candidate.details } ?: candidate
            if (record.operation == null) snapshot(record) else record
        }
        store.reconcile(records)
    }

    fun refresh() {
        if (!state.value.loaded && !state.value.initializing) {
            jobs.load(::syncCatalog)
            return
        }
        jobs.run("正在核对组件文件") {
            jobs.initializationProblem(null)
            syncCatalog()
            "操作完成"
        }
    }

    fun select(id: String) = jobs.run("正在选择") {
        store.select(id, environment)
        "操作完成"
    }

    fun rename(id: String, name: String) = jobs.run("正在改名") {
        store.rename(id, name)
        "操作完成"
    }

    fun remove(id: String) = jobs.run("正在删除") {
        val record = store.record(id)
        operations.delete(record) { deleteFiles(record) }
        "操作完成"
    }

    private fun scanCatalog(): List<VulkanRecord> = buildList {
        add(VulkanRecord("vulkan:system", "系统 Vulkan", VulkanDetails(VulkanSource.SYSTEM)))
        if (BundledVulkanDriver.find(app) != null)
            add(
                VulkanRecord(
                    "vulkan:bundled",
                    "随包 Vulkan",
                    VulkanDetails(VulkanSource.BUNDLED)
                )
            )
        for (id in storage.discoverIds()) {
            add(
                VulkanRecord(
                    id,
                    "导入的 Vulkan 驱动 ($id)",
                    VulkanDetails(VulkanSource.IMPORTED)
                )
            )
        }
    }

    fun importDriver(uri: Uri, approve: suspend (KnownVulkanDrivers.Identity) -> Boolean) =
        jobs.run(
            "正在导入", "导入 VULKAN · Vulkan 驱动",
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

    fun testDriver(id: String, selectAfter: Boolean) = jobs.run("正在检测", probeId = id) {
        storage.acquireUse(id).use {
            val checked = snapshot(store.record(id))
            operations.check(checked, environment, selectAfter) {
                ComponentProbeClient.run(app, VulkanProbeRequest(checked.id, checked.details.source, checked.sha256))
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
            instance ?: VulkanComponentManager(
                app,
                (app as AnmicanApplication).tasks
            ).also { instance = it }
        }
    }
}
