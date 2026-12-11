/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.components.layout.ControlLayoutManager
import org.anmican.launcher.components.layout.ExportFormat
import org.anmican.launcher.components.layout.StoredControlLayout

private enum class LayoutDialog { Detail, Rename, Delete }

@Composable
internal fun rememberControlLayoutImporter(manager: ControlLayoutManager): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) manager.import(uri)
    }
    return {
        picker.launch(
            arrayOf(
                "application/json",
                "application/zip",
                "application/octet-stream",
                "text/plain",
                "*/*",
            ),
        )
    }
}

@Composable
internal fun ControlLayoutManagementPage(manager: ControlLayoutManager? = null) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val layoutManager = manager ?: remember(app) { ControlLayoutManager.get(app) }
    val state by layoutManager.state.collectAsState()
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }

    val jsonExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            layoutManager.export(id, uri, ExportFormat.JSON)
        }
    }
    val zipExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            layoutManager.export(id, uri, ExportFormat.ZIP)
        }
    }

    ComponentManagementLayout(
        busy = state.busy,
        progress = "正在处理控制布局…",
        message = state.message,
    ) {
        items(state.layouts, key = { it.id }) { item ->
            val selected = (item.builtIn && state.selectedId == null) || state.selectedId == item.id
            ControlLayoutItem(
                item = item,
                selected = selected,
                enabled = !state.busy,
                onSelect = { layoutManager.select(item.id) },
                onRename = { layoutManager.rename(item.id, it) },
                onDelete = { layoutManager.delete(item.id) },
                onExport = {
                    val spec = runCatching { layoutManager.inspectExport(item.id) }.getOrNull()
                    if (spec != null) {
                        pendingExportId = item.id
                        when (spec.format) {
                            ExportFormat.JSON -> jsonExporter.launch(spec.suggestedFileName)
                            ExportFormat.ZIP -> zipExporter.launch(spec.suggestedFileName)
                        }
                    }
                },
            )
        }
        item(key = "layout-tip") {
            val layoutDirHint = "Android/data/${context.packageName}/files/control-layouts/"
            Text(
                buildString {
                    appendLine("• 暂未内置可视化布局编辑器，开箱可使用内置「基岩极简」布局。")
                    appendLine("• 如需自定义按键，可导入 .json 或含外部 SVG/PNG/WebP 图标的 .zip 控制布局包（兼容 Zalith Launcher 2 v12），也可点右上角详情导出当前布局作为模板修改。")
                    append("• 布局保存在 $layoutDirHint，选中后在下次启动游戏时生效；游戏内可通过触控设置按钮实时调整灵敏度与长按时长。")
                },
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlLayoutItem(
    item: StoredControlLayout,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<LayoutDialog?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    val dismiss = { dialog = null }

    val status = if (!item.valid) {
        "文件不可用"
    } else {
        buildList {
            add(if (item.builtIn) "内置" else "v12")
            add("${item.layerCount} 图层")
            add("${item.buttonCount} 按钮")
            if (item.joystickCount > 0) add("${item.joystickCount} 摇杆")
            if (item.resourceFileCount > 0) add("${item.resourceFileCount} 资源")
        }.joinToString(" · ")
    }

    ComponentRecordCard(
        name = item.displayName,
        status = status,
        reason = item.errorMessage,
        selected = selected,
        enabled = enabled,
        showUnavailable = selected && !item.valid,
        onSelect = {
            if (item.valid) onSelect() else dialog = LayoutDialog.Detail
        },
    ) {
        IconButton(onClick = { dialog = LayoutDialog.Detail }) {
            Icon(painterResource(R.drawable.ic_info), contentDescription = "详情")
        }
        if (!item.builtIn) {
            if (item.valid) {
                IconButton(
                    onClick = {
                        renameText = item.displayName
                        dialog = LayoutDialog.Rename
                    },
                    enabled = enabled,
                ) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = "改名")
                }
            }
            IconButton(
                onClick = { dialog = LayoutDialog.Delete },
                enabled = enabled,
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = "删除",
                    tint = if (enabled) MaterialTheme.colorScheme.error else LocalContentColor.current,
                )
            }
        }
    }

    if (dialog == LayoutDialog.Detail) {
        val detailBody = if (!item.valid) {
            item.errorMessage ?: "布局文件读取失败"
        } else {
            buildString {
                appendLine("来源：${if (item.builtIn) "内置默认布局" else "外部目录 v12 布局"}")
                if (item.internalName.isNotEmpty() && item.internalName != item.displayName) {
                    appendLine("内部名称：${item.internalName}")
                }
                if (item.author.isNotEmpty()) appendLine("作者：${item.author}")
                if (item.versionName.isNotEmpty()) appendLine("版本：${item.versionName}")
                appendLine("组件：${item.layerCount} 图层 · ${item.buttonCount} 按钮 · ${item.textBoxCount} 文本框 · ${item.joystickCount} 摇杆 · ${item.resourceFileCount} 额外资源")
                if (item.description.isNotEmpty()) {
                    appendLine()
                    append(item.description)
                }
            }.trim()
        }
        val exportLabel = if (item.builtIn || item.resourceFileCount > 0) "导出 ZIP 包" else "导出 JSON"
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(item.displayName) },
            text = {
                Text(detailBody, Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = dismiss) { Text("关闭") }
            },
            dismissButton = if (item.valid) {
                {
                    TextButton(enabled = enabled, onClick = {
                        dismiss()
                        onExport()
                    }) { Text(exportLabel) }
                }
            } else {
                null
            },
        )
    }

    if (dialog == LayoutDialog.Rename) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("修改布局目录名称") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank() && renameText.length <= 64 && enabled,
                    onClick = {
                        onRename(renameText)
                        dismiss()
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
    }

    if (dialog == LayoutDialog.Delete) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("删除控制布局？") },
            text = { Text("将移除布局目录「${item.displayName}」及其中的图标资源。若当前正在使用它，会自动切回内置默认布局。") },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onDelete()
                        dismiss()
                    },
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
    }
}
