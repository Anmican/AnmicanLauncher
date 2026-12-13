/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.LocalMod

@Composable
internal fun InstanceModsPage(
    instance: InstalledInstance,
    manager: InstanceMods,
    onDownload: () -> Unit,
    onOpenMod: (LocalMod) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var files by remember(manager) { mutableStateOf<List<LocalMod>?>(null) }
    var busy by remember(manager) { mutableStateOf<String?>(null) }
    var error by remember(manager) { mutableStateOf<String?>(null) }
    var removing by remember(manager) { mutableStateOf<LocalMod?>(null) }

    fun update(status: String, action: suspend () -> Unit = {}) {
        if (busy != null) return
        busy = status
        error = null
        scope.launch {
            try {
                action()
                files = manager.list()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "无法完成模组操作"
            } finally {
                busy = null
            }
        }
    }

    LaunchedEffect(manager) { update("正在读取实例模组…") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { update("正在导入模组…") { manager.importJar(it) } }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModPageHeader("模组管理") {
            IconButton(onClick = { update("正在读取实例模组…") }, enabled = busy == null) {
                Icon(painterResource(R.drawable.ic_refresh), "刷新模组")
            }
        }
        ModPageStatus(busy, error)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            item {
                Panel {
                    Text(instance.id, style = MaterialTheme.typography.titleMedium)
                    Text(instance.subtitle(), style = MaterialTheme.typography.bodyMedium)
                    if (instance.loaderName != null && instance.minecraftVersion != null) {
                        Button(onClick = onDownload, enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
                            Text("从 Modrinth 下载")
                        }
                    } else {
                        Text("安装 Fabric 或 NeoForge 后即可下载适用于该实例的模组。")
                    }
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("*/*")) },
                        enabled = busy == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("导入本地 JAR") }
                }
            }
            if (files?.isEmpty() == true) item { Text("此实例的 mods 文件夹中没有模组。") }
            items(files.orEmpty(), key = { it.filename }) { mod ->
                Panel(
                    Modifier.clip(MaterialTheme.shapes.medium)
                        .clickable(enabled = busy == null, onClickLabel = "打开模组详情") { onOpenMod(mod) },
                ) {
                    Text(mod.jarName, style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (mod.enabled) "已启用" else "已停用",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = mod.enabled,
                            enabled = busy == null,
                            onCheckedChange = { enabled ->
                                update("正在更改模组状态…") { manager.setEnabled(mod, enabled) }
                            },
                            modifier = Modifier.semantics { contentDescription = mod.jarName },
                        )
                        IconButton(onClick = { removing = mod }, enabled = busy == null) {
                            Icon(painterResource(R.drawable.ic_delete), "删除 ${mod.jarName}")
                        }
                    }
                }
            }
        }
    }

    removing?.let { mod ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除模组？") },
            text = { Text("将从 ${instance.id} 删除 ${mod.jarName}。") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    update("正在删除模组…") { manager.remove(mod) }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}
