/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord

private enum class RecordDialog { Select, Test, Rename, Delete, Detail }

@Composable
internal fun ComponentRecordItem(
    record: ComponentRecord<*>,
    environment: String,
    selected: Boolean,
    enabled: Boolean,
    probing: Boolean,
    probeError: String?,
    versionLabel: String? = null,
    passedLabel: String = "检测通过",
    probeSummary: String? = null,
    probeReport: (() -> String)? = null,
    onSelect: () -> Unit,
    onTest: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<RecordDialog?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    val dismiss = { dialog = null }
    val check = record.effectiveState(environment)
    val issue =
        check == CheckState.INCOMPATIBLE || check == CheckState.FAILED || check == CheckState.MISSING
    val status = if (probing) "检测中…" else when (record.operation) {
        ComponentOperation.IMPORTING -> "导入中"
        ComponentOperation.CHECKING -> "检测中"
        ComponentOperation.DELETING -> "删除中"
        null -> when (check) {
            CheckState.UNTESTED -> "未检测"
            CheckState.PASSED -> passedLabel
            CheckState.INCOMPATIBLE -> "不满足要求"
            CheckState.FAILED -> "检测失败"
            CheckState.STALE -> "需要重新检测"
            CheckState.MISSING -> "文件缺失"
        }
    }
    ComponentRecordCard(
        name = record.name,
        reason = if (probing) null else probeError ?: if (issue) {
            record.fileProblem ?: probeSummary ?: record.report.substringBefore('\n')
        } else null,
        status = listOfNotNull(status, versionLabel).joinToString(" · "),
        selected = selected,
        enabled = enabled,
        showUnavailable = !probing && selected && !record.canUse(environment),
        onSelect = {
            if (record.canUse(environment)) onSelect() else dialog = RecordDialog.Select
        },
    ) {
        IconButton(onClick = { dialog = RecordDialog.Test }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_probe), contentDescription = "检测")
        }
        IconButton(onClick = { dialog = RecordDialog.Detail }) {
            Icon(painterResource(R.drawable.ic_info), contentDescription = "详情")
        }
        if (record.removable) {
            IconButton(
                onClick = {
                    renameText = record.name
                    dialog = RecordDialog.Rename
                },
                enabled = enabled,
            ) {
                Icon(painterResource(R.drawable.ic_edit), contentDescription = "改名")
            }
            IconButton(
                onClick = { dialog = RecordDialog.Delete },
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
    if (dialog == RecordDialog.Test || dialog == RecordDialog.Select) {
        val selectAfter = dialog == RecordDialog.Select
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (selectAfter) "需要检测" else "检测组件") },
            text = {
                Text(
                    record.name + "\n\n" + if (selectAfter)
                        "该项目尚未通过有效检测，不能选择。检测通过后将完成本次选择。\n\n检测会实际加载并运行组件，请确认外部文件来源可信。"
                    else "检测会实际加载并运行组件，请确认外部文件来源可信。检测期间该项目不可用于新的启动，失败后需重新检测通过才能使用。"
                )
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    onTest(selectAfter)
                    dismiss()
                }) { Text("开始检测") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
    }
    if (dialog == RecordDialog.Rename) {
        AlertDialog(
            onDismissRequest = dismiss, title = { Text("修改名称") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank() && renameText.length <= 160 && enabled,
                    onClick = { onRename(renameText); dismiss() }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
    }
    if (dialog == RecordDialog.Delete) {
        AlertDialog(
            onDismissRequest = dismiss, title = { Text("删除组件？") },
            text = { Text("删除后需要重新导入和检测；游戏文件会保留。") },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { onRemove(); dismiss() }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
    }
    if (dialog == RecordDialog.Detail) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(record.name) },
            text = {
                Text(
                    probeError ?: record.fileProblem ?: probeReport?.invoke() ?: record.report,
                    Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
    }
}

@Composable
internal fun ComponentRecordCard(
    name: String,
    status: String,
    reason: String?,
    selected: Boolean,
    enabled: Boolean,
    showUnavailable: Boolean,
    onSelect: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .widthIn(min = 200.dp)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                        onSelect()
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (reason == null) MaterialTheme.colorScheme.surfaceContainerHigh
                        else MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            status,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (reason != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            reason,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showUnavailable) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "当前选择不可用，请检测或选择其他项目",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}
