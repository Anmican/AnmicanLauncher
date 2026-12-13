/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.LocalMod
import org.anmican.launcher.version.mods.ModTarget
import org.anmican.launcher.version.mods.ModVersion
import org.anmican.launcher.version.mods.Modrinth
import org.anmican.launcher.version.mods.ModrinthFileMatch
import org.anmican.launcher.version.mods.ModrinthProject

private data class ResolvedMod(val project: ModrinthProject, val installed: ModrinthFileMatch? = null)

private data class CompatibleVersions(val target: ModTarget, val versions: List<ModVersion>)

@Composable
internal fun ModDetailPage(instance: InstalledInstance, manager: InstanceMods, source: ModDetailSource) {
    val local = (source as? ModDetailSource.Local)?.let { LocalMod(it.filename) }
    val scope = rememberCoroutineScope()
    var details by remember(manager, source) { mutableStateOf<Result<ResolvedMod?>?>(null) }
    var compatible by remember(manager, source) { mutableStateOf<Result<CompatibleVersions?>?>(null) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var versionRetry by remember { mutableIntStateOf(0) }
    var installation by remember { mutableStateOf<Job?>(null) }
    var installingVersion by remember { mutableStateOf<ModVersion?>(null) }
    var installError by remember { mutableStateOf<String?>(null) }
    var installedVersion by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(manager, source, detailRetry) {
        details = null
        details = try {
            Result.success(
                when (source) {
                    is ModDetailSource.Online -> ResolvedMod(Modrinth.project(source.projectId))
                    is ModDetailSource.Local -> manager.identify(checkNotNull(local))?.let { match ->
                        ResolvedMod(Modrinth.project(match.projectId), match)
                    }
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    val resolved = details?.getOrNull()
    val project = resolved?.project
    val entry = if (project == null) null else rememberMcmodEntry(project)
    val projectId = project?.id
    LaunchedEffect(manager, projectId, versionRetry) {
        compatible = null
        if (projectId != null) {
            compatible = try {
                Result.success(manager.target()?.let { target ->
                    CompatibleVersions(target, Modrinth.versions(target, projectId))
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
    }

    fun install(target: ModTarget, version: ModVersion) {
        if (installingVersion != null) return
        installingVersion = version
        installError = null
        installation = scope.launch {
            try {
                manager.install(target, version)
                installedVersion = version.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                installError = failure.message ?: "无法安装此版本"
            } finally {
                installingVersion = null
                installation = null
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModPageHeader("模组详情")
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Panel {
                    if (project != null) {
                        val title = entry?.title?.takeIf { it.isNotBlank() } ?: project.title
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (title != project.title) Text(project.title, style = MaterialTheme.typography.bodyMedium)
                        if (project.description.isNotBlank()) Text(project.description)
                        ModWebsiteLinks(project, entry)
                    }
                    if (local != null) {
                        Text(local.jarName, style = MaterialTheme.typography.titleSmall)
                        val status = if (local.enabled) "已启用" else "已停用"
                        val number = resolved?.installed?.number
                        Text(if (number == null) status else "$number · $status")
                    }
                    Text("${instance.id} · ${instance.subtitle()}", style = MaterialTheme.typography.bodySmall)
                }
            }

            val detailsError = details?.exceptionOrNull()
            if (details == null || detailsError != null || project == null) item {
                val loading = if (local == null) "正在读取 Modrinth 项目…" else "正在通过 Modrinth 查询此文件的哈希…"
                ModPageStatus(
                    loading.takeIf { details == null },
                    detailsError?.let { it.message ?: "无法读取模组详情" },
                )
                if (detailsError != null) TextButton(onClick = { detailRetry++ }) { Text("重试") }
                else if (details != null && project == null) Text("Modrinth 暂无此文件的匹配记录。")
            }

            if (project != null) {
                item { Text("兼容版本", style = MaterialTheme.typography.titleMedium) }
                val versionError = compatible?.exceptionOrNull()
                val available = compatible?.getOrNull()
                if (available == null || available.versions.isEmpty()) item {
                    ModPageStatus(
                        "正在读取兼容版本…".takeIf { compatible == null },
                        versionError?.let { it.message ?: "无法读取兼容版本" },
                    )
                    if (versionError != null) TextButton(onClick = { versionRetry++ }) { Text("重试版本列表") }
                    else if (compatible != null) {
                        Text(if (available == null) "该实例需要 Fabric 或 NeoForge 才能下载模组。"
                            else "没有适用于此实例的模组版本。")
                    }
                }
                if (available != null && available.versions.isNotEmpty()) {
                    if (local == null) item {
                        Text(
                            "安装前会通过 Modrinth 核对已有 JAR 的哈希，避免重复安装。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        ModPageStatus(installingVersion?.let { "正在下载并校验 ${it.number}…" }, installError)
                        if (installingVersion != null) {
                            TextButton(onClick = { installation?.cancel() }) { Text("取消安装") }
                        }
                    }
                    items(available.versions, key = { it.id }) { version ->
                        Panel {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(version.number, style = MaterialTheme.typography.titleSmall)
                                    val channel = when (version.channel) {
                                        "release" -> "正式版"
                                        "beta" -> "测试版"
                                        else -> "预览版"
                                    }
                                    Text(
                                        "$channel · ${formatByteCount(checkNotNull(version.jar).size)}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (version.id == resolved.installed?.id || version.id == installedVersion) {
                                    Text("已安装", color = MaterialTheme.colorScheme.primary)
                                } else if (local == null) {
                                    TextButton(
                                        enabled = installingVersion == null && installedVersion == null,
                                        onClick = { install(available.target, version) },
                                    ) { Text("安装") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
