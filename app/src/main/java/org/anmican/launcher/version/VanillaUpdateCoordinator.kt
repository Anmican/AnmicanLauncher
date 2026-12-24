/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import android.util.Log
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.version.metadata.VersionManifest

internal class VanillaUpdateCoordinator(
    private val app: AnmicanApplication,
    private val tasks: TaskRegistry,
    private val operations: InstanceManager,
    private val scope: CoroutineScope,
    private val runner: InstallTaskRunner,
) {
    private val pendingUpdates = linkedMapOf<Path, VanillaUpdate>()
    private val mutablePendingQueue = MutableStateFlow<List<VanillaUpdate>>(emptyList())
    val pendingQueue: StateFlow<List<VanillaUpdate>> = mutablePendingQueue.asStateFlow()

    private val runningUpdates = mutableSetOf<Path>()
    private val ignoredUpdates = mutableSetOf<Pair<String, String?>>()
    private val updateScanRequests = MutableStateFlow(0L)
    private var latestManifest: VersionManifest? = null

    fun observe() {
        scope.launch {
            combine(app.manifestStore.manifest, app.instanceManager.instances, updateScanRequests) { manifest, instances, _ ->
                manifest to instances
            }.collectLatest { (manifest, instances) ->
                if (instances == null) return@collectLatest
                latestManifest = manifest
                val previousOffers = pendingUpdates.keys.toSet()
                val (updates, existingOffers) = withContext(Dispatchers.IO) {
                    try {
                        val manager = app.instanceManager
                        val versions = manager.versions.toAbsolutePath().normalize()
                        val existing = previousOffers.filterTo(mutableSetOf()) {
                            it.parent == versions && Files.isDirectory(it)
                        }
                        manager.findVanillaUpdates(manifest) to existing
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        Log.w("AnmicanLauncher", app.getString(R.string.cannot_check_for_vanilla_updates), error)
                        emptyList<VanillaUpdate>() to emptySet<Path>()
                    }
                }
                offerUpdates(manifest, updates, existingOffers)
            }
        }
    }

    fun requestUpdateScan() = updateScanRequests.update { it + 1 }

    private fun publishPending() {
        mutablePendingQueue.value = pendingUpdates.values.toList()
    }

    private fun offerUpdates(
        manifest: VersionManifest,
        updates: List<VanillaUpdate>,
        existingOffers: Set<Path>,
    ) {
        val byDirectory = updates.associateBy { it.directory }
        val releases = manifest.versions.orEmpty().associateBy { it.id }
        var changed = false
        for ((directory, proposed) in pendingUpdates.toMap()) {
            val candidate = byDirectory[directory]
            if (directory !in existingOffers || releases[proposed.summary.id] != proposed.summary ||
                (candidate != null && candidate != proposed)
            ) {
                pendingUpdates.remove(directory)
                changed = true
            }
        }
        for (update in updates) {
            if (update.directory in pendingUpdates || update.directory in runningUpdates ||
                update.ignoreKey() in ignoredUpdates
            ) continue
            pendingUpdates[update.directory] = update
            changed = true
        }
        if (changed) publishPending()
    }

    private fun VanillaUpdate.ignoreKey() = instanceId to summary.sha1?.lowercase()

    fun skipUpdate(update: VanillaUpdate) {
        val existing = pendingUpdates[update.directory] ?: return
        if (existing != update) return
        pendingUpdates.remove(update.directory)
        ignoredUpdates += update.ignoreKey()
        publishPending()
    }

    fun confirmUpdate(update: VanillaUpdate) {
        val existing = pendingUpdates[update.directory] ?: return
        if (existing != update || operations.isBusy(update.instanceId)) return
        val current = latestManifest?.versions?.firstOrNull { it.id == update.summary.id }
        if (current != update.summary) {
            pendingUpdates.remove(update.directory)
            publishPending()
            requestUpdateScan()
            return
        }
        if (!operations.tryAcquire(update.instanceId, labelRes = R.string.instance_lock_updating)) return
        try {
            val loaderName = operations.instances.value
                ?.firstOrNull { it.directory == update.directory }
                ?.loaderName
            val log = InstallTaskLog(update.instanceId)
            val cancellation = InstallCancellation()
            val title = app.getString(R.string.update_instance_configuration, update.instanceId)
            val task = tasks.start(
                title = title,
                log = log,
                onCancel = cancellation::cancel,
                icon = TaskIcon.Version(loaderName),
            )
            operations.bindTask(update.instanceId, task.id)
            runner.register(task, title, log)
            pendingUpdates.remove(update.directory)
            publishPending()
            runningUpdates.add(update.directory)
            task.update(stage = app.getString(R.string.preparing_task))
            val updateJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runner.performInstall(
                        task,
                        log,
                        cancellation,
                        app.getString(R.string.update_and_repair),
                    ) { operation ->
                        runner.withInstance(update.instanceId, log, update.directory) { installer ->
                            installer.updateVanillaAndRepair(update, operation)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    log.append(app.getString(R.string.canceled))
                    task.cancelled()
                    throw cancelled
                } catch (error: Exception) {
                    task.fail(log.failure(error.message ?: app.getString(R.string.update_failed)))
                } finally {
                    runner.remove(task.id)
                    cancellation.operation = null
                    cancellation.job = null
                    runningUpdates.remove(update.directory)
                    operations.release(update.instanceId)
                    operations.notifyChanged()
                    if (latestManifest?.versions?.firstOrNull { it.id == update.summary.id }?.sha1 != update.summary.sha1) {
                        requestUpdateScan()
                    }
                }
            }
            updateJob.invokeOnCompletion { operations.release(update.instanceId) }
            cancellation.job = updateJob
            updateJob.start()
        } catch (error: Throwable) {
            operations.release(update.instanceId)
            throw error
        }
    }
}
