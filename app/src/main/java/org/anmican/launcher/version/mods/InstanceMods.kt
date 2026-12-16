/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import android.content.Context
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import android.provider.OpenableColumns
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.R

internal class InstanceMods(private val context: Context, private val selected: InstalledInstance) {
    val cachedFiles get() = listings[selected.directory]
    val searchTarget = selected.minecraftVersion?.let { game ->
        ModLoaders.adapters.find { it.displayName == selected.loaderName }?.let { ModTarget(game, it.id) }
    }

    suspend fun list(): List<LocalMod> = withContext(Dispatchers.IO) {
        InstanceModFiles(instance().directory).list().also { listings[selected.directory] = it }
    }

    suspend fun installedIds(versions: List<ModVersion>) = withContext(Dispatchers.IO) {
        val files = InstanceModFiles(instance().directory)
        val enabled = files.list().filter { it.enabled }.associateBy { it.jarName }
        versions.mapNotNull { version ->
            val jar = version.jar ?: return@mapNotNull null
            val mod = enabled[jar.filename] ?: return@mapNotNull null
            val file = files.path(mod)
            val expected = jar.downloadTo(file).expectedHash ?: return@mapNotNull null
            version.id.takeIf { expected.algorithm.matches(file.toFile(), expected.hex) }
        }.toSet()
    }

    fun icon(mod: LocalMod): ByteArray? =
        readModIcon(InstanceModFiles(selected.directory).path(mod).toFile())

    suspend fun target(): ModTarget? = withContext(Dispatchers.IO) { instance().modTarget() }

    suspend fun identify(mod: LocalMod): ModrinthFileMatch? = withContext(Dispatchers.IO) {
        val files = InstanceModFiles(instance().directory)
        val hash = hash(files.path(mod))
        Modrinth.identify(setOf(hash))[hash]
    }

    suspend fun setEnabled(mod: LocalMod, enabled: Boolean) = edit { files, _ ->
        files.setEnabled(mod, enabled)
    }

    suspend fun remove(mod: LocalMod) = edit { files, _ -> files.remove(mod) }

    suspend fun importJar(uri: Uri) = edit { files, _ ->
        val resolver = context.contentResolver
        val filename = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        check(!filename.isNullOrBlank() && filename.endsWith(".jar", true)) { "请选择 JAR 模组文件" }
        val job = currentCoroutineContext()
        files.importJar(filename, checkActive = { job.ensureActive() }) {
            checkNotNull(resolver.openInputStream(uri)) { "无法读取所选文件" }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val listings = java.util.concurrent.ConcurrentHashMap<Path, List<LocalMod>>()
        val active = java.util.concurrent.ConcurrentHashMap<Path, MutableStateFlow<ModVersion?>>()
    }

    private val current = active.computeIfAbsent(selected.directory) { MutableStateFlow(null) }
    val installing = current.asStateFlow()

    fun startInstall(target: ModTarget, version: ModVersion, title: String, includeRequired: Boolean) {
        if (!current.compareAndSet(null, version)) return
        val app = context.applicationContext as AnmicanApplication
        scope.launch {
            val job = checkNotNull(coroutineContext[Job])
            val task = app.tasks.startTemporary("安装 $title · ${selected.id}") { job.cancel() }
            try {
                install(target, version, includeRequired, task)
                task.succeed()
                Toast.makeText(app, "$title 已安装", Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                task.cancelled()
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message ?: "无法安装 $title"
                task.fail(message)
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                current.value = null
            }
        }
    }

    private suspend fun install(target: ModTarget, version: ModVersion, includeRequired: Boolean, task: TaskHandle) =
        edit(taskId = task.id) { files, instance ->
            check(instance.modTarget() == target) { "实例的游戏版本或加载器已变更，请重新打开下载页面" }
            check(version.supports(target)) { "所选模组版本与此实例不兼容" }
            task.update("核对本地模组")
            val installed = identifyFiles(files)
            val plan = modInstallPlan(version, target, installed, includeRequired) { id ->
                task.update("查找必需前置 · $id")
                Modrinth.versions(target, id)
            }
            val names = plan.map { checkNotNull(it.jar).filename }
            check(names.distinctBy { it.lowercase() }.size == names.size) { "模组文件名重复" }
            names.forEach { files.destination(it) }
            val job = currentCoroutineContext()
            files.stageDownload { stage ->
                val staged = plan.mapIndexed { index, mod ->
                    val jar = checkNotNull(mod.jar)
                    val item = jar.downloadTo(stage.resolve("$index.jar"))
                    val sources = item.modSources(Settings.data.first().download.useMcim)
                    val label = "${index + 1}/${plan.size} · ${jar.filename}"
                    var result = transfer(sources.first(), task, label)
                    if (!result.ok && sources.size > 1) {
                        job.ensureActive()
                        result = transfer(item, task, label)
                    }
                    check(result.ok) {
                        result.items.firstNotNullOfOrNull { it.error } ?: result.error ?: "模组下载失败"
                    }
                    jar.filename to item.destination
                }
                job.ensureActive()
                staged.forEach { [name, path] ->
                    java.util.zip.ZipFile(path.toFile()).use { check(it.size() > 0) { "空的 JAR 文件：$name" } }
                }
                job.ensureActive()
                staged.forEach { [name, path] -> files.publish(name, path) }
                listings.remove(selected.directory)
            }
        }

    private suspend fun identifyFiles(files: InstanceModFiles): Map<LocalMod, ModrinthFileMatch> {
        val byHash = files.list().groupBy { mod -> hash(files.path(mod)) }
        return Modrinth.identify(byHash.keys).flatMap { (hash, match) ->
            byHash[hash].orEmpty().map { it to match }
        }.toMap()
    }

    private suspend fun hash(file: Path): String {
        val job = currentCoroutineContext()
        return HashAlgorithm.SHA1.ofFile(file.toFile(), checkActive = { job.ensureActive() })
    }

    private suspend fun instance(): GameInstance {
        val root = GameDirectory.resolve(context, Settings.data.first().version.gameDirectory)
        return root.manager().get(selected.id).also {
            check(it.directory == selected.directory.toAbsolutePath().normalize()) {
                "游戏目录已变更，请重新打开实例"
            }
        }
    }

    private suspend fun <T> edit(
        taskId: TaskId? = null,
        action: suspend (InstanceModFiles, GameInstance) -> T,
    ): T =
        (context.applicationContext as AnmicanApplication).instanceOperations
            .withLock(selected.id, labelRes = R.string.instance_lock_managing_mods, taskId = taskId) {
                withContext(Dispatchers.IO) {
                    val instance = instance()
                    action(InstanceModFiles(instance.directory), instance)
                }
            }
}

private fun GameInstance.modTarget(): ModTarget? {
    val game = minecraftVersion ?: return null
    val loader = modLoader ?: return null
    return ModTarget(game, loader.id)
}

private fun ModDownload.downloadTo(destination: Path): DownloadItem {
    val source = url.toHttpUrlOrNull()
    check(source != null && source.isHttps && source.host == "cdn.modrinth.com") {
        "Modrinth 返回了无效的下载地址：$filename"
    }
    val sha512 = hashes["sha512"]
    val hash = if (sha512 != null) ExpectedHash(HashAlgorithm.SHA512, sha512)
        else ExpectedHash.sha1(checkNotNull(hashes["sha1"]) { "缺少模组文件校验值：$filename" })
    return DownloadItem(source.toString(), destination, hash, size)
}

internal fun DownloadItem.modSources(useMcim: Boolean): List<DownloadItem> {
    val official = url.toHttpUrlOrNull()
    if (!useMcim || expectedHash == null || official == null || !official.isHttps ||
        official.host != "cdn.modrinth.com" || !official.encodedPath.startsWith("/data/")) return listOf(this)
    val mirror = official.newBuilder().host("mod.mcimirror.top").build()
    return listOf(copy(url = mirror.toString()), this)
}

private suspend fun transfer(item: DownloadItem, task: TaskHandle, label: String) = coroutineScope {
    val handle = DownloadEngine.shared.submit(DownloadTask(listOf(item)))
    val monitor = launch {
        handle.progress.collect { progress ->
            val fraction = progress.bytesTotal?.takeIf { it > 0 }?.let {
                (progress.bytesDone.toFloat() / it).coerceIn(0f, 1f)
            }
            task.update("$label · ${formatTransferRate(progress.bytesPerSecond)}", fraction)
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
