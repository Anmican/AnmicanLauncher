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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.version.metadata.VersionManifest

internal class VanillaUpdateCoordinator(
    private val app: AnmicanApplication,
    private val tasks: TaskRegistry,
    private val operations: InstanceOperations,
    private val scope: CoroutineScope,
    private val runner: InstallTaskRunner,
) {
    private val pendingUpdates = mutableMapOf<Path, Pair<TaskHandle, VanillaUpdateTaskDetails>>()
    private val runningUpdates = mutableSetOf<Path>()
    private val ignoredUpdates = mutableSetOf<Pair<String, String?>>()
    private val updateScanRequests = MutableStateFlow(0L)
    private var latestManifest: VersionManifest? = null

    fun observe() {
        scope.launch {
            val directories = Settings.data.map { it.version.gameDirectory }.distinctUntilChanged()
            combine(app.manifestStore.manifest, directories, updateScanRequests) { manifest, directory, _ ->
                manifest to directory
            }.collectLatest { (manifest, directory) ->
                latestManifest = manifest
                val previousOffers = pendingUpdates.keys.toSet()
                val (updates, existingOffers) = withContext(Dispatchers.IO) {
                    try {
                        val gameDirectory = GameDirectory.resolve(app, directory)
                        val versions = gameDirectory.versions.toAbsolutePath().normalize()
                        val existing = previousOffers.filterTo(mutableSetOf()) {
                            it.parent == versions && Files.isDirectory(it)
                        }
                        gameDirectory.manager().findVanillaUpdates(manifest) to existing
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

    private fun offerUpdates(
        manifest: VersionManifest,
        updates: List<VanillaUpdate>,
        existingOffers: Set<Path>,
    ) {
        val byDirectory = updates.associateBy { it.directory }
        val releases = manifest.versions.orEmpty().associateBy { it.id }
        for ((directory, pending) in pendingUpdates.toMap()) {
            val proposed = pending.second.update
            val candidate = byDirectory[directory]
            if (directory !in existingOffers || releases[proposed.summary.id] != proposed.summary ||
                (candidate != null && candidate != proposed)
            ) {
                pendingUpdates.remove(directory)
                pending.first.cancelled(app.getString(R.string.instance_or_version_manifest_changed))
            }
        }
        for (update in updates) {
            if (update.directory in pendingUpdates || update.directory in runningUpdates ||
                update.ignoreKey() in ignoredUpdates
            ) continue
            val details = VanillaUpdateTaskDetails(update)
            lateinit var task: TaskHandle
            val modal = VanillaUpdateModal(
                update = update,
                log = details.log,
                runner = runner,
                operations = operations,
                onConfirm = { confirmVanillaUpdate(task.id, details) },
                onSkip = { dismissVanillaUpdate(task.id, details) },
            )
            task = tasks.requestConfirmation(
                app.getString(R.string.update_instance_configuration, update.instanceId),
                details,
                modal,
                app.getString(R.string.upstream_vanilla_configuration_updated),
            )
            pendingUpdates[update.directory] = task to details
        }
    }

    private fun VanillaUpdate.ignoreKey() = instanceId to summary.sha1?.lowercase()

    private fun dismissVanillaUpdate(id: TaskId, details: VanillaUpdateTaskDetails) {
        val update = details.update
        val pending = pendingUpdates[update.directory] ?: return
        if (pending.first.id != id) return
        pendingUpdates.remove(update.directory)
        ignoredUpdates += update.ignoreKey()
        pending.first.cancelled(app.getString(R.string.skip_for_this_session))
    }

    private fun confirmVanillaUpdate(id: TaskId, details: VanillaUpdateTaskDetails) {
        val update = details.update
        val pending = pendingUpdates[update.directory] ?: return
        if (pending.first.id != id || operations.isBusy(update.instanceId)) return
        val current = latestManifest?.versions?.firstOrNull { it.id == update.summary.id }
        if (current != update.summary) {
            pendingUpdates.remove(update.directory)
            pending.first.cancelled(app.getString(R.string.version_manifest_changed))
            requestUpdateScan()
            return
        }
        if (!operations.tryAcquire(update.instanceId, labelRes = R.string.instance_lock_updating, taskId = pending.first.id)) return
        try {
            val cancellation = InstallCancellation()
            val task = pending.first
            runner.register(task, details.log, publishUi = false)
            if (!task.beginRunning(cancellation::cancel)) {
                runner.remove(task.id)
                operations.release(update.instanceId)
                return
            }
            pendingUpdates.remove(update.directory)
            runningUpdates.add(update.directory)
            task.update(stage = app.getString(R.string.preparing_task))
            val updateJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runner.performInstall(task, details.log, cancellation, app.getString(R.string.update_and_repair), publishUi = false) { operation ->
                        runner.withInstance(update.instanceId, details.log, update.directory) { installer ->
                            installer.updateVanillaAndRepair(update, operation)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    details.log.append(app.getString(R.string.canceled))
                    task.cancelled()
                    throw cancelled
                } catch (error: Exception) {
                    task.fail(details.log.failure(error.message ?: app.getString(R.string.update_failed)))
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
