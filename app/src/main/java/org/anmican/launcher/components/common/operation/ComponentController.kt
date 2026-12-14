/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.operation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.tasks.TaskHandle

/** Observes the component catalog and runs one management operation at a time. */
internal class ComponentController<D : ComponentDetails>(
    private val store: ComponentStore<D>,
    environment: String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(ComponentState<D>(environment = environment))
    val state = mutable.asStateFlow()

    fun load(initialize: suspend () -> Unit) {
        mutable.update { it.copy(initializing = true, initializationProblem = null) }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { initialize() }
                store.data.collect { catalog ->
                    mutable.update {
                        it.copy(
                            loaded = true, initializing = false,
                            catalog = catalog,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.update {
                    it.copy(
                        loaded = false, initializing = false,
                        initializationProblem = error.message ?: appString(R.string.component_initialization_failed),
                    )
                }
            }
        }
    }

    fun initializationProblem(message: String?) {
        mutable.update { it.copy(initializationProblem = message) }
    }

    fun run(
        label: String,
        startTask: (() -> TaskHandle)? = null,
        probeId: String? = null,
        action: suspend ((String) -> Unit) -> String
    ): Job? {
        if (!state.value.idle) return null
        val task = startTask?.invoke()
        mutable.update {
            it.copy(
                operating = true,
                progress = label,
                probeId = probeId,
                operationMessage = null
            )
        }
        return scope.launch {
            try {
                task?.update(label)
                val message = withContext(Dispatchers.IO) {
                    action { step ->
                        mutable.update { it.copy(progress = step) }
                        task?.update(step)
                    }
                }
                if (task != null) task.succeed(message)
                else if (probeId == null) mutable.update { it.copy(operationMessage = message) }
            } catch (cancelled: CancellationException) {
                task?.cancelled()
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: appString(R.string.operation_failed)
                if (task != null) task.fail(message)
                else mutable.update { it.copy(operationMessage = appString(R.string.operation_failed_with_reason, message)) }
            } finally {
                mutable.update { it.copy(operating = false, progress = null) }
            }
        }
    }
}
