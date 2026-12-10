/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.anmican.launcher.R
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot

@Composable
internal fun InstallVersionPage(
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
    storageAccess: Boolean,
    onStoragePermission: () -> Unit,
    vm: VersionInstallViewModel = viewModel(),
    onDownloadSettings: () -> Unit,
    onOpenTasks: () -> Unit
) {
    val state by vm.state.collectAsState()
    val nameError = when {
        !snapshotReady -> "正在读取已有版本名称"
        else -> GameInstance.validateName(state.instanceName)?.message()
            ?: INSTANCE_NAME_OCCUPIED_MESSAGE.takeIf { directory.isNameOccupied(state.instanceName) }
    }
    val onInstall: () -> Unit = { if (storageAccess) vm.install() else onStoragePermission() }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val tasks by vm.tasks.collectAsState()
    val latest = tasks.lastOrNull { it.details is InstallTaskLog }
    var showLog by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = { choosing = true },
                        enabled = !state.versionBusy && state.versions.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            Modifier
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VersionIcon(null, 32.dp)
                            Text(state.installTarget?.id?.let { "Minecraft $it" } ?: "选择游戏版本",
                                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(painterResource(R.drawable.ic_down), null)
                        }
                    }
                    TextButton(onClick = onDownloadSettings) { Text("下载源") }
                    FilledTonalIconButton(
                        onClick = vm::refreshVersions,
                        enabled = !state.versionBusy
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            contentDescription = "刷新版本"
                        )
                    }
                }
            }
            VersionInstallStatus(state, vm::cancelInstall, onOpenTasks)
            if (state.installTarget != null) {
                Panel {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (loader in listOf(null) + org.anmican.launcher.version.loader.ModLoaders.adapters) {
                            FilterChip(
                                selected = state.loader == loader,
                                onClick = { vm.selectLoader(loader) },
                                enabled = !state.versionBusy,
                                leadingIcon = { VersionIcon(loader?.displayName, 20.dp) },
                                label = { Text(loader?.displayName ?: "原版") }
                            )
                        }
                        if (state.loader != null) Column { LoaderBuildPicker(state, vm) }
                    }
                    OutlinedTextField(
                        value = state.instanceName,
                        onValueChange = vm::setInstanceName,
                        label = { Text("实例名称") },
                        singleLine = true,
                        enabled = !state.versionBusy,
                        isError = snapshotReady && nameError != null,
                        supportingText = if (nameError != null) ({ Text(nameError) }) else null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (!state.versionBusy && state.versions.isEmpty() && state.task == VersionInstallTaskState.Idle) {
                Text("暂无可安装的版本，请刷新或检查下载源。")
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (latest != null) TextButton(onClick = { vm.reopenModal(latest.id) }) { Text("任务日志") }
            if (state.log.isNotEmpty()) TextButton(onClick = {
                showLog = true
            }) { Text("版本查询日志") }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onInstall,
                enabled = state.canInstall && nameError == null,
                modifier = Modifier
                    .widthIn(min = 168.dp)
                    .heightIn(min = 48.dp)
            ) { Text(if (storageAccess) "安装此版本" else "授予文件访问权限") }
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("选择 Minecraft 版本", style = MaterialTheme.typography.titleMedium) },
        text = {
            val index =
                state.versions.indexOfFirst { it.id == state.installTarget?.id }.coerceAtLeast(0)
            LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = index)) {
                items(state.versions, key = { it.id.orEmpty() }) { version ->
                    val selected = state.installTarget?.id == version.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected, enabled = !state.versionBusy,
                                role = Role.RadioButton
                            ) {
                                vm.selectInstallTarget(version)
                                choosing = false
                            }
                            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(version.id.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("取消") } }
    )
    if (showLog) AlertDialog(
        onDismissRequest = { showLog = false },
        title = { Text("版本查询日志", style = MaterialTheme.typography.titleMedium) },
        text = {
            LazyColumn {
                items(state.log) {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { showLog = false }) { Text("关闭") } }
    )
}

@Composable
private fun LoaderBuildPicker(state: VersionInstallUiState, vm: VersionInstallViewModel) {
    when (val catalogue = state.loaderCatalogue) {
        LoaderCatalogue.Loading -> {
            Text("正在读取 ${state.loader?.displayName} 版本")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        is LoaderCatalogue.Failed -> {
            Text(
                "读取 ${state.loader?.displayName} 版本失败：${catalogue.message}",
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = vm::refreshLoader, enabled = !state.versionBusy) { Text("重试") }
        }

        is LoaderCatalogue.Available -> if (catalogue.builds.isEmpty()) {
            Text("${state.loader?.displayName} 暂无此 Minecraft 版本的 Loader")
            TextButton(
                onClick = vm::refreshLoader,
                enabled = !state.versionBusy
            ) { Text("刷新 Loader") }
        } else {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }, enabled = !state.versionBusy) {
                    Text("${state.loader?.displayName} ${state.loaderBuild?.version.orEmpty()}")
                    Icon(painterResource(R.drawable.ic_down), null)
                }
                DropdownMenu(
                    expanded = expanded, onDismissRequest = { expanded = false },
                    modifier = Modifier.heightIn(max = 240.dp)
                ) {
                    catalogue.builds.forEach { build ->
                        DropdownMenuItem(
                            text = { Text("${build.version} · ${if (build.stable) "稳定" else "预览"}") },
                            onClick = { vm.selectLoaderBuild(build); expanded = false })
                    }
                }
            }
        }

        null -> Unit
    }
}

@Composable
internal fun VersionInstallStatus(
    state: VersionInstallUiState,
    onCancel: () -> Unit,
    onOpenTasks: () -> Unit
) {
    when (val task = state.task) {
        VersionInstallTaskState.LoadingVersions -> {
            Text("正在读取版本清单", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        is VersionInstallTaskState.Installing -> {
            Text(task.description, style = MaterialTheme.typography.bodySmall)
            val fraction = task.fraction
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth()
            )
            Text("任务在后台继续，可从侧栏查看进度。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOpenTasks) { Text("查看后台任务") }
                TextButton(onClick = onCancel) { Text("取消任务") }
            }
        }

        is VersionInstallTaskState.Failed -> Text(
            task.message, color = MaterialTheme.colorScheme.error,
            maxLines = 2, style = MaterialTheme.typography.bodySmall
        )

        VersionInstallTaskState.Idle -> Unit
    }
    state.downloadMessage?.let {
        Text(
            it,
            maxLines = 2,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
