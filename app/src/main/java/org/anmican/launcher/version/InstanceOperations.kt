/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.tasks.TaskId

data class InstanceLock(
    val instanceId: String,
    @StringRes val labelRes: Int,
    val taskId: TaskId? = null,
)

internal fun Map<String, InstanceLock>.activeLock(name: String): InstanceLock? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

internal fun Map<String, InstanceLock>.isBusy(name: String): Boolean = activeLock(name) != null

internal class InstanceOperations {
    private val monitor = Any()
    private val mutableLocks = MutableStateFlow<Map<String, InstanceLock>>(emptyMap())
    private val mutableRevision = MutableStateFlow(0L)

    val locks = mutableLocks.asStateFlow()
    val revision = mutableRevision.asStateFlow()

    fun activeLock(name: String): InstanceLock? = mutableLocks.value.activeLock(name)

    fun isBusy(name: String): Boolean = activeLock(name) != null

    fun tryAcquire(
        vararg names: String,
        @StringRes labelRes: Int,
        taskId: TaskId? = null,
    ): Boolean = synchronized(monitor) {
        if (names.any(::isBusy)) return@synchronized false
        mutableLocks.update { current ->
            val additions = names.associateWith { InstanceLock(it, labelRes, taskId) }
            current + additions
        }
        true
    }

    fun bindTask(name: String, taskId: TaskId) = synchronized(monitor) {
        mutableLocks.update { current ->
            val existing = current[name] ?: return@update current
            current + (name to existing.copy(taskId = taskId))
        }
    }

    fun release(vararg names: String) = synchronized(monitor) {
        mutableLocks.update { current -> current - names.toSet() }
    }

    fun notifyChanged() {
        mutableRevision.update { it + 1 }
    }

    suspend fun <T> withLock(
        vararg names: String,
        @StringRes labelRes: Int,
        taskId: TaskId? = null,
        action: suspend () -> T,
    ): T {
        check(tryAcquire(*names, labelRes = labelRes, taskId = taskId)) {
            appString(R.string.instance_busy_try_again_later)
        }
        try {
            return action()
        } finally {
            release(*names)
        }
    }
}
