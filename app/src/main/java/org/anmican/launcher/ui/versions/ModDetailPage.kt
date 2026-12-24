/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.tasks.TaskOriginHandle
import org.anmican.launcher.ui.tasks.rememberTaskOrigin
import org.anmican.launcher.ui.tasks.taskOrigin
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.LocalMod
import org.anmican.launcher.version.mods.McimTranslate
import org.anmican.launcher.version.mods.ModDependency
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
    val localMeta = remember(manager, local) { local?.let(manager::readLocalMetadata) }
    var details by remember(manager, source) { mutableStateOf<Result<ResolvedMod?>?>(null) }
    var compatible by remember(manager, source) { mutableStateOf<Result<CompatibleVersions?>?>(null) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var versionRetry by remember { mutableIntStateOf(0) }
    val installingVersion by manager.installing.collectAsState()
    var pending by remember(source) { mutableStateOf<ModVersion?>(null) }
    var installedStates by remember(manager) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var translatedDesc by remember(source) { mutableStateOf<String?>(null) }

    LaunchedEffect(manager, installingVersion, compatible) {
        val versions = compatible?.getOrNull()?.versions ?: return@LaunchedEffect
        if (installingVersion == null) {
            try {
                installedStates = manager.installedVersionStates(versions)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                installedStates = emptyMap()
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
    LaunchedEffect(project?.id) {
        val id = project?.id ?: return@LaunchedEffect
        translatedDesc = McimTranslate.cached(id)
        if (McimTranslate.isChineseLocale()) {
            translatedDesc = McimTranslate.translate(id) ?: translatedDesc
        }
    }

    val projectId = (source as? ModDetailSource.Online)?.projectId ?: project?.id
    LaunchedEffect(manager, projectId, versionRetry) {
        compatible = null
        if (projectId != null) {
            compatible = try {
                Result.success(manager.target()?.let { target ->
                    CompatibleVersions(target, Modrinth.versions(target, projectId, refresh = versionRetry > 0))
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
            // Project IDs still link to the correct page if names are unavailable.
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
                title = { Text(stringResource(R.string.mod_install_dialog_title, project.title)) },
                text = {
                    val names = version.dependencies.filter { it.type == "required" }
                        .joinToString("、") { it.label(projects) }
                    Text(stringResource(R.string.mod_install_dialog_message, names))
                },
                confirmButton = {
                    TextButton(onClick = { start(true, depOrigin) }, modifier = Modifier.taskOrigin(depOrigin)) {
                        Text(stringResource(R.string.mod_install_with_deps))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { start(false, onlyOrigin) }, modifier = Modifier.taskOrigin(onlyOrigin)) {
                        Text(stringResource(R.string.mod_install_only_main))
                    }
                },
            )
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModPageHeader(stringResource(R.string.mod_detail_title))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (project != null || local != null) {
                item {
                    Panel {
                        if (project != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ModIcon(project.title, project.iconUrl, size = 52.dp)
                                ModTitle(project.title, entry?.title)
                            }
                            val description = translatedDesc ?: project.description
                            if (description.isNotBlank()) Text(description)
                            ModWebsiteLinks(project, entry)
                        }
                        if (local != null) {
                            val title = localMeta?.name?.takeIf { it.isNotBlank() } ?: local.jarName
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (project == null) ModIcon(title, local = { manager.icon(local) })
                                Column {
                                    Text(title, style = MaterialTheme.typography.titleSmall)
                                    if (title != local.jarName) {
                                        Text(
                                            local.jarName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            val status = stringResource(
                                if (local.enabled) R.string.mod_status_enabled else R.string.mod_status_disabled
                            )
                            val number = resolved?.installed?.number ?: localMeta?.version
                            val metaLine = listOfNotNull(
                                number?.takeIf { it.isNotBlank() },
                                localMeta?.modId?.takeIf { it.isNotBlank() },
                                status,
                            ).joinToString(" · ")
                            Text(metaLine, style = MaterialTheme.typography.bodySmall)
                            if (project == null && !localMeta?.description.isNullOrBlank()) {
                                Text(localMeta.description, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            val detailsError = details?.exceptionOrNull()
            if (details == null || detailsError != null || project == null) {
                item {
                    val loading = stringResource(
                        if (local == null) R.string.mod_loading_project else R.string.mod_identifying_local
                    )
                    ModPageStatus(
                        loading.takeIf { details == null },
                        detailsError?.let { it.message ?: appString(R.string.mod_detail_load_failed) },
                    )
                    if (detailsError != null) {
                        TextButton(onClick = { detailRetry++ }) { Text(stringResource(R.string.retry)) }
                    } else if (details != null && project == null) {
                        Text(stringResource(R.string.mod_no_modrinth_match))
                    }
                }
            }

            if (project != null) {
                item { Text(stringResource(R.string.mod_compatible_versions), style = MaterialTheme.typography.titleMedium) }
                val versionError = compatible?.exceptionOrNull()
                if (available == null || available.versions.isEmpty()) {
                    item {
                        ModPageStatus(
                            stringResource(R.string.mod_loading_versions).takeIf { compatible == null },
                            versionError?.let { it.message ?: appString(R.string.mod_versions_load_failed) },
                        )
                        if (versionError != null) {
                            TextButton(onClick = { versionRetry++ }) {
                                Text(stringResource(R.string.mod_retry_versions))
                            }
                        } else if (compatible != null) {
                            Text(
                                stringResource(
                                    if (available == null) R.string.mod_requires_loader_hint
                                    else R.string.mod_no_compatible_versions
                                )
                            )
                        }
                    }
                }
                if (available != null && available.versions.isNotEmpty()) {
                    val hasAnyInstalled = installedStates.isNotEmpty() || resolved.installed != null
                    items(available.versions, key = { it.id }) { version ->
                        val localState = installedStates[version.id]
                            ?: if (version.id == resolved.installed?.id) local?.enabled else null
                        Panel {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(version.number, style = MaterialTheme.typography.titleSmall)
                                    val channel = stringResource(
                                        when (version.channel) {
                                            "release" -> R.string.mod_channel_release
                                            "beta" -> R.string.mod_channel_beta
                                            else -> R.string.mod_channel_alpha
                                        }
                                    )
                                    Text(
                                        "$channel · ${formatByteCount(checkNotNull(version.jar).size)}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (localState == true) {
                                    Text(
                                        stringResource(R.string.mod_status_installed),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    val actionRes = when {
                                        localState == false -> R.string.mod_action_enable
                                        hasAnyInstalled -> R.string.mod_action_switch
                                        else -> R.string.mod_action_install
                                    }
                                    val modOrigin = rememberTaskOrigin()
                                    TextButton(
                                        enabled = installingVersion == null,
                                        modifier = Modifier.taskOrigin(modOrigin),
                                        onClick = {
                                            if (version.dependencies.any { it.type == "required" }) pending = version
                                            else {
                                                modOrigin.capture()
                                                if (manager.startInstall(
                                                        available.target,
                                                        version,
                                                        project.title,
                                                        false,
                                                        project.iconUrl,
                                                    )
                                                ) {
                                                    navigator.dismissForTask()
                                                }
                                            }
                                        },
                                    ) { Text(stringResource(actionRes)) }
                                }
                            }
                            val dependencies = version.dependencies.filter {
                                it.type == "required" || it.type == "optional"
                            }
                            if (dependencies.none { it.type == "required" }) {
                                Text(
                                    stringResource(R.string.mod_no_required_deps),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            for (dependency in dependencies) {
                                val id = dependency.projectId
                                val prefix = stringResource(
                                    if (dependency.type == "required") R.string.mod_dep_required
                                    else R.string.mod_dep_optional
                                )
                                val pin = dependency.versionId?.let { " · $it" }.orEmpty()
                                val linked = id != null && id != project.id
                                Text(
                                    "$prefix · ${dependency.label(projects)}$pin",
                                    modifier = if (linked) Modifier.clickable {
                                        navigator.open(
                                            VersionRoute.ModDetail(
                                                instanceId,
                                                ModDetailSource.Online(checkNotNull(id)),
                                            )
                                        )
                                    } else Modifier,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (linked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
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
    projects[projectId]?.title ?: fileName ?: projectId ?: versionId ?: appString(R.string.mod_dep_unknown)
