/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.tasks

@JvmInline
value class TaskId(val value: Long)

sealed interface TaskState {
    data class PendingConfirmation(val message: String? = null) : TaskState
    data class Running(val message: String? = null, val fraction: Float? = null) : TaskState
    data class Paused(val message: String? = null, val fraction: Float? = null) : TaskState
    data class Cancelling(val message: String? = null, val fraction: Float? = null) : TaskState
    sealed interface Finished : TaskState {
        val message: String
        val finishedAt: Long
    }

    data class Succeeded(override val message: String, override val finishedAt: Long) : Finished
    data class Failed(override val message: String, override val finishedAt: Long) : Finished
    data class Cancelled(override val message: String, override val finishedAt: Long) : Finished
}

internal fun List<TaskSnapshot>.nextModalTask(): TaskSnapshot? =
    filter { it.modalVisible }.minByOrNull { it.id.value }

interface TaskDetails

interface TaskModal

data class TaskSnapshot(
    val id: TaskId,
    val title: String,
    val state: TaskState,
    val createdAt: Long,
    val cancellable: Boolean,
    val stage: String? = null,
    val completedStages: List<String> = emptyList(),
    val details: TaskDetails? = null,
    val modalVisible: Boolean = false,
    val modal: TaskModal? = null,
) {
    val finished: Boolean get() = state is TaskState.Finished
}
