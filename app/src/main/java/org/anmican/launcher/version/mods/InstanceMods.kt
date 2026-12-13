/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import android.content.Context
import android.net.Uri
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
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.acquireInstanceLock

internal class InstanceMods(private val context: Context, private val selected: InstalledInstance) {
    suspend fun list(): List<LocalMod> = withContext(Dispatchers.IO) {
        InstanceModFiles(instance().directory).list()
    }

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

    suspend fun install(target: ModTarget, version: ModVersion): Boolean =
        edit { files, instance ->
            check(instance.modTarget() == target) { "实例的游戏版本或加载器已变更，请重新打开下载页面" }
            check(version.supports(target)) { "所选模组版本与此实例不兼容" }
            val jar = checkNotNull(version.jar)
            val installed = identifyFiles(files).filterValues { it.projectId == version.projectId }
            if (installed.isNotEmpty()) {
                check(installed.size == 1 && installed.values.single().id == version.id) {
                    "实例已有此模组的其他版本或重复文件：${installed.keys.joinToString { it.jarName }}"
                }
                val local = installed.keys.single()
                check(local.enabled) { "请在模组管理中启用 ${local.jarName}" }
                return@edit false
            }
            files.destination(jar.filename)
            val job = currentCoroutineContext()
            files.stageDownload { stage ->
                val item = jar.downloadTo(stage.resolve("mod.jar"))
                val handle = DownloadEngine.shared.submit(DownloadTask(listOf(item)))
                handle.start()
                val result = try {
                    handle.awaitResult()
                } catch (cancelled: CancellationException) {
                    handle.cancel()
                    withContext(NonCancellable) { handle.awaitResult() }
                    throw cancelled
                }
                check(result.ok) {
                    result.items.firstNotNullOfOrNull { it.error } ?: result.error ?: "模组下载失败"
                }
                job.ensureActive()
                files.publish(jar.filename, item.destination)
            }
            true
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

    private suspend fun <T> edit(action: suspend (InstanceModFiles, GameInstance) -> T): T =
        withContext(Dispatchers.IO) {
            acquireInstanceLock(context.noBackupFilesDir.toPath(), selected.id).use {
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
