/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import org.anmican.launcher.tasks.TaskModal
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.nextModalTask
import org.anmican.launcher.ui.versions.InstallTaskModalDialog
import org.anmican.launcher.ui.versions.VanillaUpdateModalDialog
import org.anmican.launcher.version.InstallTaskModal
import org.anmican.launcher.version.VanillaUpdateModal

internal class ComposeTaskModal(
    val content: @Composable (task: TaskSnapshot, onCancel: () -> Unit, onDismiss: () -> Unit) -> Unit,
) : TaskModal

@Composable
internal fun TaskModalHost(tasks: List<TaskSnapshot>, registry: TaskRegistry) {
    val task = tasks.nextModalTask() ?: return
    val onCancel = { registry.requestCancel(task.id) }
    val onDismiss = { registry.minimizeModal(task.id) }
    when (val modal = task.modal) {
        is ComposeTaskModal -> key(task.id) { modal.content(task, onCancel, onDismiss) }
        is InstallTaskModal -> key(task.id) { InstallTaskModalDialog(task, modal, onCancel, onDismiss) }
        is VanillaUpdateModal -> key(task.id) { VanillaUpdateModalDialog(task, modal, onCancel, onDismiss) }
        null -> Unit
    }
}
