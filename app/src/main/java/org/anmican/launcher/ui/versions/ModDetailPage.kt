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
import androidx.compose.runtime.collectAsState
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.SceneAlertDialog
import androidx.compose.foundation.clickable
import org.anmican.launcher.version.mods.ModDependency
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.tasks.TaskOriginHandle
import org.anmican.launcher.ui.tasks.rememberTaskOrigin
import org.anmican.launcher.ui.tasks.taskOrigin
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
internal fun ModDetailPage(manager: InstanceMods, instanceId: String, source: ModDetailSource) {
    val navigator = LocalNavigator.current
    val local = (source as? ModDetailSource.Local)?.let { LocalMod(it.filename) }
    var details by remember(manager, source) { mutableStateOf<Result<ResolvedMod?>?>(null) }
    var compatible by remember(manager, source) { mutableStateOf<Result<CompatibleVersions?>?>(null) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var versionRetry by remember { mutableIntStateOf(0) }
    val installingVersion by manager.installing.collectAsState()
    var pending by remember(source) { mutableStateOf<ModVersion?>(null) }
    var installedIds by remember(manager) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(manager, installingVersion, compatible) {
        val versions = compatible?.getOrNull()?.versions ?: return@LaunchedEffect
        if (installingVersion == null) {
            try {
                installedIds = manager.installedIds(versions)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                installedIds = emptySet()
            }
        }
    }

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
    val projectId = (source as? ModDetailSource.Online)?.projectId ?: project?.id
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

    val available = compatible?.getOrNull()
    var projects by remember(source) { mutableStateOf(emptyMap<String, ModrinthProject>()) }
    LaunchedEffect(available) {
        val dependencies = available?.versions.orEmpty().flatMap { it.dependencies }
            .filter { it.type == "required" || it.type == "optional" }
        try {
            projects = Modrinth.dependencyProjects(dependencies)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Project IDs still link to the correct page if the names are unavailable.
        }
    }

    pending?.let { version ->
        if (project != null && available != null) {
            val depOrigin = rememberTaskOrigin()
            val onlyOrigin = rememberTaskOrigin()
            fun start(includeRequired: Boolean, origin: TaskOriginHandle) {
                origin.capture()
                pending = null
                if (manager.startInstall(available.target, version, project.title, includeRequired, project.iconUrl)) {
                    navigator.dismissForTask()
                }
            }
            SceneAlertDialog(
                onDismissRequest = { pending = null },
                title = { Text("安装 ${project.title}") },
                text = {
                    val names = version.dependencies.filter { it.type == "required" }
                        .joinToString("、") { it.label(projects) }
                    Text("必需前置：$names。将递归下载缺少的必需前置，保留已启用的兼容版本。")
                },
                confirmButton = {
                    TextButton(onClick = { start(true, depOrigin) }, modifier = Modifier.taskOrigin(depOrigin)) {
                        Text("连同前置安装")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pending = null }) { Text("取消") }
                    TextButton(onClick = { start(false, onlyOrigin) }, modifier = Modifier.taskOrigin(onlyOrigin)) {
                        Text("仅安装本体")
                    }
                },
            )
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModPageHeader("模组详情")
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (project != null || local != null) item {
                Panel {
                    if (project != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ModIcon(project.title, project.iconUrl, size = 52.dp)
                            ModTitle(project.title, entry?.title)
                        }
                        if (project.description.isNotBlank()) Text(project.description)
                        ModWebsiteLinks(project, entry)
                    }
                    if (local != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (project == null) ModIcon(local.jarName, local = { manager.icon(local) })
                            Text(local.jarName, style = MaterialTheme.typography.titleSmall)
                        }
                        val status = if (local.enabled) "已启用" else "已停用"
                        val number = resolved?.installed?.number
                        Text(if (number == null) status else "$number · $status")
                    }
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
                                if (version.id == resolved.installed?.id || version.id in installedIds) {
                                    Text("已安装", color = MaterialTheme.colorScheme.primary)
                                } else if (local == null) {
                                    val modOrigin = rememberTaskOrigin()
                                    TextButton(
                                        enabled = installingVersion == null,
                                        modifier = Modifier.taskOrigin(modOrigin),
                                        onClick = {
                                            if (version.dependencies.any { it.type == "required" }) pending = version
                                            else {
                                                modOrigin.capture()
                                                if (manager.startInstall(available.target, version, project.title, false, project.iconUrl)) {
                                                    navigator.dismissForTask()
                                                }
                                            }
                                        },
                                    ) { Text("安装") }
                                }
                            }
                            val dependencies = version.dependencies.filter { it.type == "required" || it.type == "optional" }
                            if (dependencies.none { it.type == "required" }) {
                                Text("未声明必需前置", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            for (dependency in dependencies) {
                                val id = dependency.projectId
                                val prefix = if (dependency.type == "required") "必需前置" else "可选前置"
                                val pin = dependency.versionId?.let { " · $it" }.orEmpty()
                                val linked = id != null && id != project.id
                                Text(
                                    "$prefix · ${dependency.label(projects)}$pin",
                                    modifier = if (linked) Modifier.clickable {
                                        navigator.open(VersionRoute.ModDetail(instanceId, ModDetailSource.Online(checkNotNull(id))))
                                    } else Modifier,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (linked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ModDependency.label(projects: Map<String, ModrinthProject>): String =
    projects[projectId]?.title ?: fileName ?: projectId ?: versionId ?: "未知项目"
