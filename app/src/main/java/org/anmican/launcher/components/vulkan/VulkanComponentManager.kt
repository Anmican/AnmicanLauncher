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
import org.anmican.launcher.appString
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.components.common.operation.ComponentController
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.components.common.probe.ComponentProbeClient
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver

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
            controller.initializationProblem(app.getString(R.string.cannot_clean_up_pending_vulkan_operation, record.name, error.message.orEmpty()))
        }
        store.register(VulkanRecord("vulkan:system", appString(R.string.system_vulkan), VulkanDetails(VulkanSource.SYSTEM)))
        if (BundledVulkanDriver.find(app) != null) {
            store.register(VulkanRecord("vulkan:bundled", appString(R.string.bundled_vulkan), VulkanDetails(VulkanSource.BUNDLED)))
        } else {
            store.remove("vulkan:bundled")
        }
    }

    suspend fun prepareForLaunch(version: MinecraftVersion, preferredId: String? = null): Pair<String, VulkanDriver> {
        val record = store.read().requireForLaunch(environment, version, preferredId)
        return record.id to storage.resolveDriver(record.details.source, app, record.id, record.sha256)
    }

    fun rename(id: String, name: String) = controller.run(app.getString(R.string.renaming)) {
        store.rename(id, name)
        app.getString(R.string.done)
    }

    fun remove(id: String) = controller.run(app.getString(R.string.deleting)) {
        val record = store.record(id)
        operations.delete(record) { deleteFiles(record) }
        app.getString(R.string.done)
    }

    fun importDriver(uri: Uri, approve: suspend (KnownVulkanDrivers.Identity) -> Boolean) =
        controller.run(
            appString(R.string.importing),
            startTask = {
                app.tasks.start(
                    title = appString(R.string.vulkan_import_title),
                    icon = TaskIcon.Drawable(R.drawable.ic_import),
                )
            },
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

    fun testDriver(id: String) = controller.run(app.getString(R.string.checking), probeId = id) {
        val checked = snapshot(store.record(id))
        operations.check(checked, environment) {
            ComponentProbeClient.run(
                app,
                VulkanProbeRequest(checked.id, checked.details.source, checked.sha256)
            )
        }
        app.getString(R.string.done)
    }

    private fun snapshot(record: VulkanRecord) = record.readFiles {
        inspect(record)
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
            instance ?: VulkanComponentManager(app as AnmicanApplication).also { instance = it }
        }
    }
}

internal fun VulkanState.launchReadiness(
    version: MinecraftVersion?,
    preferredId: String? = null,
): ComponentReadiness = launchReadiness(
    initializingSummary = appString(R.string.blocker_vulkan_initializing),
    initFailedSummary = appString(R.string.blocker_vulkan_init_failed),
    probingSummary = appString(R.string.blocker_vulkan_probing),
    operatingSummary = appString(R.string.blocker_vulkan_operating),
) {
    when (val resolved = catalog.resolveForLaunch(environment, version, preferredId)) {
        is VulkanResolution.Matched -> ComponentReadiness.Ready(
            if (resolved.automatic) appString(R.string.auto_selected_component, resolved.record.name)
            else resolved.record.name
        )

        is VulkanResolution.Failed -> ComponentReadiness.Unavailable(resolved.summary, resolved.detail)
    }
}
