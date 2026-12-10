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

internal class ComposeTaskModal(
    val content: @Composable (task: TaskSnapshot, onCancel: () -> Unit, onDismiss: () -> Unit) -> Unit,
) : TaskModal

@Composable
internal fun TaskModalHost(tasks: List<TaskSnapshot>, registry: TaskRegistry) {
    val task = tasks.nextModalTask() ?: return
    val modal = task.modal as? ComposeTaskModal ?: return
    key(task.id) {
        modal.content(
            task,
            { registry.requestCancel(task.id) },
            { registry.minimizeModal(task.id) },
        )
    }
}
