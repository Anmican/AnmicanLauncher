/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.GameInstance

internal class InstanceMods(private val context: Context, private val selected: GameInstance) {
    private val app = context.applicationContext as AnmicanApplication
    private val current = active.computeIfAbsent(selected.directory) { MutableStateFlow(null) }
    private val groupFlow = listings.computeIfAbsent(selected.directory) { MutableStateFlow(null) }

    val groups: StateFlow<List<ModGroup>?> = groupFlow.asStateFlow()
    val searchTarget: ModTarget? = selected.modTarget()
    val installing = current.asStateFlow()

    suspend fun refreshGroups(): List<ModGroup> = withContext(Dispatchers.IO) {
        val fresh = groupInstalledMods(InstanceModFiles(instance().directory).listInstalled())
        groupFlow.value = fresh
        fresh
    }

    suspend fun installedVersionStates(versions: List<ModVersion>): Map<String, Boolean> =
        withContext(Dispatchers.IO) {
            val files = InstanceModFiles(instance().directory)
            val byJarName = files.list().groupBy { it.jarName.lowercase() }
            buildMap {
                for (version in versions) {
                    val jar = version.jar ?: continue
                    val matches = byJarName[jar.filename.lowercase()].orEmpty()
                    if (matches.isEmpty()) continue
                    val expected = runCatching { jar.downloadTo(files.path(matches.first())).expectedHash }
                        .getOrNull() ?: continue
                    val matchingFiles = matches.filter { mod ->
                        val file = files.path(mod)
                        expected.algorithm.matches(file.toFile(), expected.hex)
                    }
                    if (matchingFiles.isNotEmpty()) {
                        put(version.id, matchingFiles.any { it.enabled })
                    }
                }
            }
        }

    fun readLocalMetadata(mod: LocalMod): LocalModMetadata = runCatching {
        ModFileCache.metadata(InstanceModFiles(selected.directory).path(mod))
    }.getOrElse { LocalModMetadata() }

    fun icon(mod: LocalMod): ByteArray? = runCatching {
        readModIcon(InstanceModFiles(selected.directory).path(mod).toFile())
    }.getOrNull()

    suspend fun target(): ModTarget? = withContext(Dispatchers.IO) { instance().modTarget() }

    suspend fun identify(mod: LocalMod): ModrinthFileMatch? = withContext(Dispatchers.IO) {
        val files = InstanceModFiles(instance().directory)
        val hash = sha1(files.path(mod))
        Modrinth.identify(setOf(hash))[hash]
    }

    suspend fun setEnabled(mod: LocalMod, enabled: Boolean) = edit { files, _ ->
        if (enabled) {
            val targetMeta = runCatching { files.path(mod) }.getOrNull()?.let(ModFileCache::metadata)
            if (!targetMeta?.modId.isNullOrBlank()) {
                files.disableMatchingModIds(setOf(targetMeta.modId), setOf(mod.jarName))
            }
        }
        files.setEnabled(mod, enabled)
    }

    suspend fun enableOnly(mod: LocalMod, peers: List<LocalMod>) = edit { files, _ ->
        files.enableExclusively(mod, peers)
    }

    suspend fun disableGroup(mods: List<LocalMod>) = edit { files, _ ->
        files.disableAll(mods)
    }

    suspend fun remove(mod: LocalMod) = edit { files, _ ->
        files.remove(mod)
    }

    suspend fun importJar(uri: Uri) = edit { files, _ ->
        val filename = queryDisplayName(uri)
        check(!filename.isNullOrBlank() && filename.endsWith(".jar", true)) {
            appString(R.string.mod_select_jar_file)
        }
        val job = currentCoroutineContext()
        files.importJar(filename, checkActive = { job.ensureActive() }) {
            checkNotNull(context.contentResolver.openInputStream(uri)) {
                appString(R.string.cannot_read_selected_file)
            }
        }
    }

    fun startInstall(
        target: ModTarget,
        version: ModVersion,
        title: String,
        includeRequired: Boolean,
        iconUrl: String? = null,
    ): Boolean {
        if (!current.compareAndSet(null, version)) return false
        scope.launch {
            val job = checkNotNull(coroutineContext[Job])
            val task = app.tasks.startTemporary(
                title = appString(R.string.mod_install_task_title, title, selected.id),
                icon = TaskIcon.Mod(title, iconUrl),
            ) { job.cancel() }
            try {
                install(target, version, includeRequired, task)
                task.succeed()
                Toast.makeText(app, appString(R.string.mod_installed_toast, title), Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                task.cancelled()
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message ?: appString(R.string.mod_install_failed_named, title)
                task.fail(message)
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                current.value = null
            }
        }
        return true
    }

    private suspend fun install(
        target: ModTarget,
        version: ModVersion,
        includeRequired: Boolean,
        task: TaskHandle,
    ) = edit(taskId = task.id) { files, instance ->
        check(instance.modTarget() == target) { appString(R.string.mod_instance_target_changed) }
        check(version.supports(target)) { appString(R.string.mod_version_incompatible) }
        val plan = planDownloads(files, target, version, includeRequired, task)
        applyPlan(files, plan, task)
    }

    private suspend fun planDownloads(
        files: InstanceModFiles,
        target: ModTarget,
        version: ModVersion,
        includeRequired: Boolean,
        task: TaskHandle,
    ): ModInstallPlan {
        task.update(stage = appString(R.string.mod_stage_checking_local))
        val installed = identifyFiles(files)
        val plan = modInstallPlan(version, target, installed, includeRequired) { id ->
            task.update(message = id, stage = appString(R.string.mod_stage_resolving_dependencies))
            Modrinth.versions(target, id)
        }
        val names = plan.toDownload.map { checkNotNull(it.jar).filename }
        check(names.distinctBy { it.lowercase() }.size == names.size) {
            appString(R.string.mod_duplicate_filename)
        }
        names.forEach { files.destination(it) }
        return plan
    }

    private suspend fun applyPlan(
        files: InstanceModFiles,
        plan: ModInstallPlan,
        task: TaskHandle,
    ) {
        if (plan.toDownload.isEmpty()) {
            task.update(stage = appString(R.string.mod_stage_writing))
            val enableModIds = plan.toEnable.mapNotNull { mod ->
                ModFileCache.metadata(files.path(mod)).modId
            }.toSet()
            val excludeNames = plan.toEnable.map { it.jarName }.toSet()
            for (mod in plan.toDisable) {
                files.setEnabled(mod, false)
            }
            files.disableMatchingModIds(enableModIds, excludeNames)
            for (mod in plan.toEnable) {
                files.setEnabled(mod, true)
            }
            return
        }

        val names = plan.toDownload.map { checkNotNull(it.jar).filename }
        val job = currentCoroutineContext()
        files.stageDownload { stage ->
            task.update(stage = appString(R.string.mod_stage_downloading))
            val items = plan.toDownload.mapIndexed { index, mod ->
                checkNotNull(mod.jar).downloadTo(stage.resolve("$index.jar"))
            }
            val result = transferBatch(items, names, task)
            check(result.ok) {
                result.items.firstNotNullOfOrNull { it.error }
                    ?: result.error
                    ?: appString(R.string.mod_download_failed)
            }
            val staged = names.zip(items.map { it.destination })
            task.update(stage = appString(R.string.mod_stage_writing))
            job.ensureActive()
            val newModIds = mutableSetOf<String>()
            staged.forEach { (name, path) ->
                ZipFile(path.toFile()).use {
                    check(it.size() > 0) { appString(R.string.mod_empty_jar_file, name) }
                }
                readLocalModMetadata(path.toFile()).modId?.let { newModIds += it }
            }
            plan.toEnable.forEach { mod ->
                ModFileCache.metadata(files.path(mod)).modId?.let { newModIds += it }
            }
            job.ensureActive()
            val excludeNames = (names + plan.toEnable.map { it.jarName }).toSet()
            for (mod in plan.toDisable) {
                files.setEnabled(mod, false)
            }
            files.disableMatchingModIds(newModIds, excludeNames)
            for (mod in plan.toEnable) {
                files.setEnabled(mod, true)
            }
            staged.forEach { (name, path) -> files.publish(name, path) }
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private suspend fun identifyFiles(files: InstanceModFiles): Map<LocalMod, ModrinthFileMatch> {
        val byHash = files.list().groupBy { mod -> sha1(files.path(mod)) }
        if (byHash.isEmpty()) return emptyMap()
        return Modrinth.identify(byHash.keys).flatMap { (hash, match) ->
            byHash[hash].orEmpty().map { it to match }
        }.toMap()
    }

    private suspend fun sha1(file: Path): String {
        val job = currentCoroutineContext()
        return ModFileCache.sha1(file, checkActive = { job.ensureActive() })
    }

    private fun instance(): GameInstance = app.instanceManager.requireCurrent(selected)

    private suspend fun <T> edit(
        taskId: TaskId? = null,
        action: suspend (InstanceModFiles, GameInstance) -> T,
    ): T = app.instanceManager.withLock(
        selected.id,
        labelRes = R.string.instance_lock_managing_mods,
        taskId = taskId,
    ) {
        withContext(Dispatchers.IO) {
            val instance = instance()
            val files = InstanceModFiles(instance.directory)
            try {
                action(files, instance)
            } finally {
                runCatching { groupInstalledMods(files.listInstalled()) }
                    .onSuccess { groupFlow.value = it }
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val listings = ConcurrentHashMap<Path, MutableStateFlow<List<ModGroup>?>>()
        val active = ConcurrentHashMap<Path, MutableStateFlow<ModVersion?>>()
    }
}

private fun GameInstance.modTarget(): ModTarget? {
    val game = minecraftVersion ?: return null
    val loader = loader ?: return null
    return ModTarget(game.id, loader.id)
}

private fun ModDownload.downloadTo(destination: Path): DownloadItem {
    val source = url.toHttpUrlOrNull()
    check(source != null && source.isHttps && source.host == "cdn.modrinth.com") {
        appString(R.string.mod_invalid_download_url, filename)
    }
    val sha512 = hashes["sha512"]
    val hash = if (sha512 != null) ExpectedHash(HashAlgorithm.SHA512, sha512)
    else ExpectedHash.sha1(checkNotNull(hashes["sha1"]) { appString(R.string.mod_missing_checksum, filename) })
    return DownloadItem(source.toString(), destination, hash, size)
}

private suspend fun transferBatch(
    items: List<DownloadItem>,
    names: List<String>,
    task: TaskHandle,
) = coroutineScope {
    val handle = DownloadEngine.shared.submit(DownloadTask(items, parallelism = 4))
    val monitor = launch {
        handle.progress.collect { progress ->
            val fraction = when {
                progress.bytesTotal != null && progress.bytesTotal > 0 ->
                    progress.bytesDone.toFloat() / progress.bytesTotal
                progress.total > 0 -> progress.done.toFloat() / progress.total
                else -> null
            }?.coerceIn(0f, 1f)
            val label = if (items.size == 1) names.single() else "${progress.done}/${progress.total}"
            val message = if (progress.bytesPerSecond > 0) {
                "$label · ${formatTransferRate(progress.bytesPerSecond)}"
            } else {
                label
            }
            task.update(message, fraction)
        }
    }
    handle.start()
    try {
        handle.awaitResult()
    } catch (cancelled: CancellationException) {
        handle.cancel()
        withContext(NonCancellable) { handle.awaitResult() }
        throw cancelled
    } finally {
        monitor.cancel()
    }
}
