/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.tasks

import androidx.annotation.DrawableRes
import org.anmican.launcher.R

@JvmInline
value class TaskId(val value: Long)

sealed interface TaskState {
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

sealed interface TaskIcon {
    data class Version(val loaderName: String?) : TaskIcon
    data class Mod(val title: String, val iconUrl: String? = null) : TaskIcon
    data class Drawable(@param:DrawableRes val resId: Int) : TaskIcon
}

data class TaskLaunchEvent(val id: TaskId, val icon: TaskIcon)

interface TaskLogSource {
    val revision: Int
    val failures: Map<String, List<String>>
    fun lines(): List<String>
}

data class TaskSnapshot(
    val id: TaskId,
    val title: String,
    val state: TaskState,
    val createdAt: Long,
    val cancellable: Boolean,
    val stage: String? = null,
    val completedStages: List<String> = emptyList(),
    val log: TaskLogSource? = null,
    val icon: TaskIcon = TaskIcon.Drawable(R.drawable.ic_list_alt),
) {
    val finished: Boolean get() = state is TaskState.Finished
}
