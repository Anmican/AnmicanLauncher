/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.app.Application
import android.net.Uri
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.operation.ComponentTasks
import org.anmican.launcher.components.common.probe.ComponentProbeClient
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers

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
                jobs.initializationProblem(app.getString(R.string.cannot_clean_up_pending_vulkan_operation, record.name, error.message))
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
        jobs.run(app.getString(R.string.verifying_component_files)) {
            jobs.initializationProblem(null)
            syncCatalog()
            app.getString(R.string.done)
        }
    }

    fun select(id: String) = jobs.run(app.getString(R.string.selecting)) {
        store.select(id, environment)
        app.getString(R.string.done)
    }

    fun rename(id: String, name: String) = jobs.run(app.getString(R.string.renaming)) {
        store.rename(id, name)
        app.getString(R.string.done)
    }

    fun remove(id: String) = jobs.run(app.getString(R.string.deleting)) {
        val record = store.record(id)
        operations.delete(record) { deleteFiles(record) }
        app.getString(R.string.done)
    }

    private fun scanCatalog(): List<VulkanRecord> = buildList {
        add(VulkanRecord("vulkan:system", app.getString(R.string.system_vulkan), VulkanDetails(VulkanSource.SYSTEM)))
        if (BundledVulkanDriver.find(app) != null)
            add(
                VulkanRecord(
                    "vulkan:bundled",
                    app.getString(R.string.bundled_vulkan),
                    VulkanDetails(VulkanSource.BUNDLED)
                )
            )
        for (id in storage.discoverIds()) {
            add(
                VulkanRecord(
                    id,
                    app.getString(R.string.imported_vulkan_driver, id),
                    VulkanDetails(VulkanSource.IMPORTED)
                )
            )
        }
    }

    fun importDriver(uri: Uri, approve: suspend (KnownVulkanDrivers.Identity) -> Boolean) =
        jobs.run(
            app.getString(R.string.importing), app.getString(R.string.vulkan_import_title),
        ) { progress ->
            val record = VulkanRecord(
                UUID.randomUUID().toString(), app.getString(R.string.vulkan_drivers), VulkanDetails(VulkanSource.IMPORTED),
            )
            operations.install(record, removeFiles = { storage.remove(record.id) }) {
                val imported = storage.importDriver(app, uri, record.id, record.name)
                val identity = KnownVulkanDrivers.identify(app, imported.name, imported.sha256)
                if (!identity.known) {
                    progress(app.getString(R.string.pending_driver_confirmation))
                    if (!approve(identity)) throw CancellationException(app.getString(R.string.import_canceled))
                }
                snapshot(record.copy(name = imported.name, sha256 = imported.sha256))
            }
            app.getString(R.string.import_check_required)
        }

    fun testDriver(id: String, selectAfter: Boolean) = jobs.run(app.getString(R.string.checking), probeId = id) {
        storage.acquireUse(id).use {
            val checked = snapshot(store.record(id))
            operations.check(checked, environment, selectAfter) {
                ComponentProbeClient.run(app, VulkanProbeRequest(checked.id, checked.details.source, checked.sha256))
            }
        }
        app.getString(R.string.done)
    }

    private fun snapshot(record: VulkanRecord) = record.readFiles {
        storage.acquireUse(record.id).use { inspect(record) }
    }

    private fun inspect(record: VulkanRecord): VulkanRecord {
        val details = record.details
        if (details.source == VulkanSource.IMPORTED) {
            val file = storage.file(record.id)
            check(file.isFile) { app.getString(R.string.imported_driver_file_missing) }
            check(record.sha256 != null) { app.getString(R.string.driver_record_missing_import_again) }
            check(DriverBinary.sha256(file) == record.sha256) { app.getString(R.string.driver_reimport) }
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
