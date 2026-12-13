/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import org.anmican.launcher.Messages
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
                jobs.initializationProblem(Messages.cannotCleanUpPendingVulkanOperation(record.name, error.message))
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
        jobs.run(Messages.verifyingComponentFiles) {
            jobs.initializationProblem(null)
            syncCatalog()
            Messages.done
        }
    }

    fun select(id: String) = jobs.run(Messages.selecting) {
        store.select(id, environment)
        Messages.done
    }

    fun rename(id: String, name: String) = jobs.run(Messages.renaming) {
        store.rename(id, name)
        Messages.done
    }

    fun remove(id: String) = jobs.run(Messages.deleting) {
        val record = store.record(id)
        operations.delete(record) { deleteFiles(record) }
        Messages.done
    }

    private fun scanCatalog(): List<VulkanRecord> = buildList {
        add(VulkanRecord("vulkan:system", Messages.systemVulkan, VulkanDetails(VulkanSource.SYSTEM)))
        if (BundledVulkanDriver.find(app) != null)
            add(
                VulkanRecord(
                    "vulkan:bundled",
                    Messages.bundledVulkan,
                    VulkanDetails(VulkanSource.BUNDLED)
                )
            )
        for (id in storage.discoverIds()) {
            add(
                VulkanRecord(
                    id,
                    Messages.importedVulkanDriver(id),
                    VulkanDetails(VulkanSource.IMPORTED)
                )
            )
        }
    }

    fun importDriver(uri: Uri, approve: suspend (KnownVulkanDrivers.Identity) -> Boolean) =
        jobs.run(
            Messages.importing, Messages.vulkanImportTitle,
        ) { progress ->
            val record = VulkanRecord(
                UUID.randomUUID().toString(), Messages.vulkanDrivers, VulkanDetails(VulkanSource.IMPORTED),
            )
            operations.install(record, removeFiles = { storage.remove(record.id) }) {
                val imported = storage.importDriver(app, uri, record.id, record.name)
                val identity = KnownVulkanDrivers.identify(app, imported.name, imported.sha256)
                if (!identity.known) {
                    progress(Messages.pendingDriverConfirmation)
                    if (!approve(identity)) throw CancellationException(Messages.importCanceled)
                }
                snapshot(record.copy(name = imported.name, sha256 = imported.sha256))
            }
            Messages.importCheckRequired
        }

    fun testDriver(id: String, selectAfter: Boolean) = jobs.run(Messages.checking, probeId = id) {
        storage.acquireUse(id).use {
            val checked = snapshot(store.record(id))
            operations.check(checked, environment, selectAfter) {
                ComponentProbeClient.run(app, VulkanProbeRequest(checked.id, checked.details.source, checked.sha256))
            }
        }
        Messages.done
    }

    private fun snapshot(record: VulkanRecord) = record.readFiles {
        storage.acquireUse(record.id).use { inspect(record) }
    }

    private fun inspect(record: VulkanRecord): VulkanRecord {
        val details = record.details
        if (details.source == VulkanSource.IMPORTED) {
            val file = storage.file(record.id)
            check(file.isFile) { Messages.importedDriverFileMissing }
            check(record.sha256 != null) { Messages.driverRecordMissingImportAgain }
            check(DriverBinary.sha256(file) == record.sha256) { Messages.driverReimport }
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
