/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.bundled.BundledVulkanAsset
import org.anmican.launcher.components.probe.ComponentProbeClient
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.components.probe.toProbeState
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.utils.osFingerprint
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver

internal class VulkanComponentManager private constructor(
    private val app: AnmicanApplication,
) {
    private val repository = VulkanRepository.forContext(app)
    private val probeCache = app.probeCache
    private val manifest = app.bundledManifest
    private val osFp = osFingerprint()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opMutex = Mutex()

    private val mutable = MutableStateFlow(VulkanState())
    val state = mutable.asStateFlow()

    @Volatile
    private var bundledAssets: List<BundledVulkanAsset> = emptyList()

    @Volatile
    private var importedRecords: List<ImportedVulkanRecord> = emptyList()

    @Volatile
    private var healthProblems: Map<String, String> = emptyMap()

    private val startupJob: Job

    init {
        scope.launch {
            probeCache.entries.collect {
                publishItems()
            }
        }
        startupJob = scope.launch { initializeAndProbe() }
    }

    private suspend fun initializeAndProbe() {
        try {
            bundledAssets = manifest.vulkan.filter { asset ->
                runCatching { ApkVulkanDriver.findLinkerPath(app, asset.asset) != null }.getOrDefault(false)
            }
            val user = repository.load()
            importedRecords = user
            healthProblems = user.mapNotNull { record ->
                repository.verify(record)?.let { record.id to it }
            }.toMap()
            mutable.update { it.copy(loaded = true, syncing = false, error = null) }
            publishItems()

            val validKeys = currentItems().mapTo(mutableSetOf()) { probeKey(it.id) }
            probeCache.retainKeysWithPrefix(PROBE_PREFIX, validKeys)

            probePendingItems()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.update {
                it.copy(
                    loaded = true,
                    syncing = false,
                    progress = null,
                    error = error.message ?: app.getString(R.string.component_initialization_failed),
                )
            }
            publishItems()
        }
    }

    private suspend fun probePendingItems() {
        val pending = currentItems().filter { it.probeState is ProbeState.Pending }
        for (item in pending) {
            runProbe(item)
        }
    }

    private suspend fun runProbe(item: VulkanItem) {
        mutable.update { it.copy(probingId = item.id, progress = app.getString(R.string.checking)) }
        try {
            val payload = ComponentProbeClient.run(
                app,
                VulkanProbeRequest(item.id, item.source, item.assetPath, item.sha256),
            )
            probeCache.putPassed(probeKey(item.id), item.probeFingerprint, payload)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.probe_failure)
            probeCache.putFailed(probeKey(item.id), item.probeFingerprint, reason)
        } finally {
            mutable.update { current ->
                if (current.probingId == item.id) current.copy(probingId = null, progress = null) else current
            }
            publishItems()
        }
    }

    suspend fun prepareForLaunch(
        version: MinecraftVersion,
        preferredId: String? = null,
    ): Pair<String, VulkanDriver> {
        startupJob.join()
        return opMutex.withLock {
            val item = state.value.requireForLaunch(version, preferredId)
            item.id to repository.resolveDriver(app, item.source, item.id, item.assetPath, item.sha256)
        }
    }

    fun rename(id: String, name: String): Job = scope.launch {
        runOperation(app.getString(R.string.renaming)) {
            importedRecords = repository.rename(id, name)
            publishItems()
            app.getString(R.string.done)
        }
    }

    fun remove(id: String): Job = scope.launch {
        runOperation(app.getString(R.string.deleting)) {
            val target = importedRecords.firstOrNull { it.id == id } ?: return@runOperation ""
            importedRecords = repository.remove(target.id)
            healthProblems = healthProblems - target.id
            probeCache.remove(probeKey(target.id))
            publishItems()
            app.getString(R.string.done)
        }
    }

    fun importDriver(
        uri: Uri,
        approve: suspend (KnownVulkanDrivers.Identity) -> Boolean,
    ): Job = scope.launch {
        val task = app.tasks.start(
            title = appString(R.string.vulkan_import_title),
            icon = TaskIcon.Drawable(R.drawable.ic_import),
        )
        opMutex.withLock {
            mutable.update {
                it.copy(
                    operating = true,
                    progress = app.getString(R.string.importing),
                    operationMessage = null,
                )
            }
            try {
                task.update(app.getString(R.string.importing))
                val record = withContext(Dispatchers.IO) {
                    repository.importDriver(app, uri, approve) { step ->
                        mutable.update { it.copy(progress = step) }
                        task.update(step)
                    }
                }
                importedRecords = importedRecords + record
                publishItems()
                val item = currentItems().first { it.id == record.id }
                task.update(app.getString(R.string.checking))
                runProbe(item)
                task.succeed(app.getString(R.string.done))
            } catch (cancelled: CancellationException) {
                task.cancelled()
                throw cancelled
            } catch (error: Exception) {
                task.fail(error.message ?: app.getString(R.string.operation_failed))
            } finally {
                mutable.update { it.copy(operating = false, progress = null) }
            }
        }
    }

    fun testDriver(id: String): Job = scope.launch {
        opMutex.withLock {
            val item = currentItems().firstOrNull { it.id == id } ?: return@withLock
            if (item.probeState is ProbeState.Missing) return@withLock
            runProbe(item)
        }
    }

    private suspend fun runOperation(label: String, action: suspend () -> String) {
        opMutex.withLock {
            mutable.update { it.copy(operating = true, progress = label, operationMessage = null) }
            try {
                val message = withContext(Dispatchers.IO) { action() }
                mutable.update { it.copy(operationMessage = message.takeIf { s -> s.isNotBlank() }) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: app.getString(R.string.operation_failed)
                mutable.update { it.copy(operationMessage = app.getString(R.string.operation_failed_with_reason, message)) }
            } finally {
                mutable.update { it.copy(operating = false, progress = null) }
            }
        }
    }

    private fun currentItems(): List<VulkanItem> {
        val entries = probeCache.entries.value
        val systemFp = "$osFp:system"
        val systemItem = VulkanItem(
            id = SYSTEM_ID,
            name = appString(R.string.system_vulkan),
            source = VulkanSource.SYSTEM,
            probeFingerprint = systemFp,
            probeState = entries[probeKey(SYSTEM_ID)].toProbeState(systemFp),
        )
        val bundled = bundledAssets.map { asset ->
            val id = "$BUNDLED_PREFIX${asset.id}"
            val fp = "$osFp:bundled:${asset.version}"
            VulkanItem(
                id = id,
                name = asset.name,
                source = VulkanSource.BUNDLED,
                assetPath = asset.asset,
                probeFingerprint = fp,
                probeState = entries[probeKey(id)].toProbeState(fp),
            )
        }
        val imported = importedRecords.map { record ->
            val fp = "$osFp:imported:${record.sha256}"
            VulkanItem(
                id = record.id,
                name = record.name,
                source = VulkanSource.IMPORTED,
                sizeBytes = record.sizeBytes,
                sha256 = record.sha256,
                probeFingerprint = fp,
                probeState = entries[probeKey(record.id)].toProbeState(fp, healthProblems[record.id]),
            )
        }
        return listOf(systemItem) + bundled + imported
    }

    private fun publishItems() {
        mutable.update { it.copy(items = currentItems()) }
    }

    private fun probeKey(id: String): String = "$PROBE_PREFIX$id"

    companion object {
        const val SYSTEM_ID = "system"
        const val BUNDLED_PREFIX = "bundled:"
        private const val PROBE_PREFIX = "vulkan:"

        @Volatile
        private var instance: VulkanComponentManager? = null

        fun get(app: Application): VulkanComponentManager = instance ?: synchronized(this) {
            instance ?: VulkanComponentManager(app as AnmicanApplication).also { instance = it }
        }
    }
}
