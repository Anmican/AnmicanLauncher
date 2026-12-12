/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.operation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.FileState
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.utils.FileLeaseBusyException
import org.anmican.launcher.components.common.storage.ComponentStore

internal class ComponentOperations<D : ComponentDetails>(private val store: ComponentStore<D>) {
    // Caller holds the domain-specific lease through inspection, probing and selection.
    suspend fun check(
        checked: ComponentRecord<D>,
        environment: String,
        selectAfter: Boolean,
        probe: suspend () -> JsonObject,
    ) {
        check(checked.operation == null) { "组件有未完成的操作" }
        if (checked.files == FileState.MISSING) {
            store.replace(checked)
            error(checked.fileProblem ?: "组件文件缺失")
        }
        val untested = checked.copy(probe = null)
        store.replace(untested.copy(operation = ComponentOperation.CHECKING))
        try {
            val result = ProbeRecord(environment, probe())
            check(checked.details.isProbeCurrent(result)) { "检测结果无效" }
            store.replace(checked.copy(probe = result))
        } catch (error: Throwable) {
            try {
                withContext(NonCancellable) { store.replace(untested) }
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
        if (selectAfter) store.select(checked.id, environment)
    }

    suspend fun recoverPending(
        removeFiles: (ComponentRecord<D>) -> Unit,
        onFailure: (ComponentRecord<D>, Exception) -> Unit,
    ) {
        for (record in store.read().records) {
            if (record.operation == null) continue
            try {
                recover(record) { removeFiles(record) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(record, error)
            }
        }
    }

    suspend fun recover(record: ComponentRecord<D>, removeFiles: () -> Unit) {
        when (record.operation) {
            ComponentOperation.IMPORTING, ComponentOperation.DELETING -> {
                removeFiles()
                store.remove(record.id)
            }

            ComponentOperation.CHECKING -> store.replace(record.copy(operation = null, probe = null))
            null -> Unit
        }
    }

    suspend fun install(
        record: ComponentRecord<D>,
        removeFiles: () -> Unit,
        writeAndInspect: suspend () -> ComponentRecord<D>,
    ) {
        store.replace(record.copy(operation = ComponentOperation.IMPORTING))
        try {
            val installed = writeAndInspect()
            check(installed.files != FileState.MISSING) { installed.fileProblem ?: "组件文件缺失" }
            store.replace(installed.copy(operation = null))
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                try {
                    removeFiles()
                    store.remove(record.id)
                } catch (cleanup: Throwable) {
                    error.addSuppressed(cleanup)
                }
            }
            throw error
        }
    }

    suspend fun delete(record: ComponentRecord<D>, removeFiles: () -> Unit) {
        check(record.removable)
        store.replace(record.copy(operation = ComponentOperation.DELETING))
        try {
            removeFiles()
            store.remove(record.id)
        } catch (error: FileLeaseBusyException) {
            withContext(NonCancellable) { store.replace(record) }
            throw error
        }
    }
}
