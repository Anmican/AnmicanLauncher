/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.tasks

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.anmican.launcher.R
import org.anmican.launcher.appString

/** In-memory reporting only. Business owners retain execution and recovery responsibility. */
class TaskRegistry(
    private val historyLimit: Int = 100,
    private val now: () -> Long = System::currentTimeMillis
) {
    init {
        require(historyLimit >= 0)
    }

    private val lock = Any()
    private var nextId = 0L
    private val cancellations = mutableMapOf<TaskId, () -> Unit>()
    private val mutable = MutableStateFlow<List<TaskSnapshot>>(emptyList())
    val tasks = mutable.asStateFlow()

    fun start(title: String, onCancel: (() -> Unit)? = null): TaskHandle =
        start(title, null, onCancel)

    fun start(
        title: String,
        details: TaskDetails?,
        onCancel: (() -> Unit)?,
        modal: TaskModal? = null,
    ): TaskHandle = register(title, details, TaskState.Running(), onCancel, modal)

    fun startTemporary(title: String, onCancel: () -> Unit): TaskHandle =
        register(title, null, TaskState.Running(), onCancel, null, temporary = true)

    fun requestConfirmation(
        title: String,
        details: TaskDetails?,
        modal: TaskModal,
        message: String? = null,
    ): TaskHandle = register(title, details, TaskState.PendingConfirmation(message), null, modal)

    private fun register(
        title: String,
        details: TaskDetails?,
        state: TaskState,
        onCancel: (() -> Unit)?,
        modal: TaskModal?,
        temporary: Boolean = false,
    ): TaskHandle = synchronized(lock) {
        require(title.isNotBlank())
        val id = TaskId(++nextId)
        if (onCancel != null) cancellations[id] = onCancel
        mutable.value += TaskSnapshot(
            id, title, state, now(), onCancel != null, details = details, modalVisible = modal != null, modal = modal,
        )
        TaskHandle(this, id, temporary)
    }

    internal fun beginRunning(id: TaskId, onCancel: (() -> Unit)?): Boolean = synchronized(lock) {
        val current = mutable.value.firstOrNull { it.id == id } ?: return@synchronized false
        if (current.state !is TaskState.PendingConfirmation) return@synchronized false
        if (onCancel != null) cancellations[id] = onCancel
        mutable.value = mutable.value.map {
            if (it.id == id) it.copy(state = TaskState.Running(), cancellable = onCancel != null)
            else it
        }
        true
    }

    fun minimizeModal(id: TaskId) = setModalVisible(id, false)

    fun reopenModal(id: TaskId) = setModalVisible(id, true)

    private fun setModalVisible(id: TaskId, visible: Boolean) = synchronized(lock) {
        mutable.value = mutable.value.map {
            if (it.id == id && it.modal != null) it.copy(modalVisible = visible) else it
        }
    }

    internal fun update(id: TaskId, message: String?, fraction: Float?, stage: String?) =
        synchronized(lock) {
            require(fraction == null || fraction.isFinite() && fraction in 0f..1f)
            mutable.value = mutable.value.map { task ->
                if (task.id != id || (task.state !is TaskState.Running && task.state !is TaskState.Cancelling)) task else {
                    val nextState = if (task.state is TaskState.Cancelling) {
                        TaskState.Cancelling(message, fraction)
                    } else {
                        TaskState.Running(message, fraction)
                    }
                    val completed =
                        if (stage != null && task.stage != null && stage != task.stage) {
                            task.completedStages + task.stage
                        } else task.completedStages
                    task.copy(
                        state = nextState,
                        stage = stage ?: task.stage,
                        completedStages = completed
                    )
                }
            }
        }

    internal fun pause(
        id: TaskId,
        message: String? = null,
        fraction: Float? = null,
        reopenModal: Boolean = false,
    ): Boolean = synchronized(lock) {
        require(fraction == null || fraction.isFinite() && fraction in 0f..1f)
        var reopened = false
        mutable.value = mutable.value.map { task ->
            if (task.id != id) task else {
                val (prevMessage, prevFraction) = when (val current = task.state) {
                    is TaskState.Running -> current.message to current.fraction
                    is TaskState.Paused -> current.message to current.fraction
                    else -> return@map task
                }
                val nextVisible = if (reopenModal && task.modal != null) true else task.modalVisible
                reopened = nextVisible && !task.modalVisible
                task.copy(
                    state = TaskState.Paused(message ?: prevMessage, fraction ?: prevFraction),
                    modalVisible = nextVisible,
                )
            }
        }
        reopened
    }

    internal fun resume(id: TaskId, message: String? = null, fraction: Float? = null) =
        synchronized(lock) {
            require(fraction == null || fraction.isFinite() && fraction in 0f..1f)
            mutable.value = mutable.value.map { task ->
                val paused = task.state as? TaskState.Paused
                if (task.id != id || paused == null) task else {
                    task.copy(
                        state = TaskState.Running(
                            message ?: paused.message,
                            fraction ?: paused.fraction,
                        )
                    )
                }
            }
        }

    internal fun finish(id: TaskId, temporary: Boolean, result: (Long) -> TaskState.Finished) = synchronized(lock) {
        val current = mutable.value.firstOrNull { it.id == id } ?: return@synchronized
        if (current.finished) return@synchronized
        cancellations.remove(id)
        if (temporary) {
            mutable.value = mutable.value.filterNot { it.id == id }
            return@synchronized
        }
        val updated = mutable.value.filterNot { it.id == id } + current.copy(
            state = result(now()),
            cancellable = false,
            modalVisible = false,
        )
        val retained = updated.filter { it.finished }.takeLast(historyLimit).map { it.id }.toSet()
        mutable.value = updated.filter { !it.finished || it.id in retained }
    }

    fun requestCancel(id: TaskId) {
        val (cancel, wasPaused) = synchronized(lock) {
            val task = mutable.value.firstOrNull { it.id == id } ?: return
            val (message, fraction, paused) = when (val current = task.state) {
                is TaskState.Running -> Triple(current.message, current.fraction, false)
                is TaskState.Paused -> Triple(current.message, current.fraction, true)
                else -> return
            }
            val callback = cancellations.remove(id) ?: return
            mutable.value = mutable.value.map {
                if (it.id == id) it.copy(
                    state = TaskState.Cancelling(
                        message,
                        fraction
                    ), cancellable = false
                ) else it
            }
            callback to paused
        }
        // Never call business code under the registry lock. The owner reports its actual terminal result.
        try {
            cancel()
        } catch (error: Exception) {
            synchronized(lock) {
                val task = mutable.value.firstOrNull { it.id == id } ?: return
                val cancelling = task.state as? TaskState.Cancelling ?: return
                cancellations[id] = cancel
                mutable.value = mutable.value.map {
                    if (it.id == id) it.copy(
                        state = if (wasPaused) {
                            TaskState.Paused(
                                appString(R.string.cancellation_failed, error.message),
                                cancelling.fraction
                            )
                        } else {
                            TaskState.Running(
                                appString(R.string.cancellation_failed, error.message),
                                cancelling.fraction
                            )
                        },
                        cancellable = true
                    ) else it
                }
            }
        }
    }

    /** Only IDs observed as finished by the UI may be acknowledged. */
    fun acknowledge(finishedIds: Set<TaskId>) = synchronized(lock) {
        mutable.value = mutable.value.filterNot { it.finished && it.id in finishedIds }
    }
}

class TaskHandle internal constructor(private val registry: TaskRegistry, val id: TaskId, private val temporary: Boolean = false) {
    fun beginRunning(onCancel: (() -> Unit)? = null): Boolean = registry.beginRunning(id, onCancel)

    fun update(message: String? = null, fraction: Float? = null, stage: String? = null) =
        registry.update(id, message, fraction, stage)

    fun pause(
        message: String? = null,
        fraction: Float? = null,
        reopenModal: Boolean = false,
    ): Boolean = registry.pause(id, message, fraction, reopenModal)

    fun resume(message: String? = null, fraction: Float? = null) =
        registry.resume(id, message, fraction)

    fun succeed(message: String = appString(R.string.done)) =
        registry.finish(id, temporary) { TaskState.Succeeded(message, it) }

    fun fail(message: String) = registry.finish(id, temporary) { TaskState.Failed(message, it) }
    fun cancelled(message: String = appString(R.string.canceled)) =
        registry.finish(id, temporary) { TaskState.Cancelled(message, it) }
}
