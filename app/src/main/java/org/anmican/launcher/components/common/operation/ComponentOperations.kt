/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.operation

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.FileState
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.probe.ProbeResult
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.utils.FileLeaseBusyException

internal class ComponentOperations<D : ComponentDetails>(private val store: ComponentStore<D>) {
    // Caller holds the domain-specific lease through inspection, probing and selection.
    suspend fun check(
        checked: ComponentRecord<D>,
        environment: String,
        selectAfter: Boolean,
        probe: suspend () -> ProbeResult,
    ) {
        check(checked.operation == null) { "组件有未完成的操作" }
        if (checked.files == FileState.MISSING) {
            store.replace(checked)
            error(checked.report)
        }
        val result = try {
            store.replace(checked.copy(operation = ComponentOperation.CHECKING))
            probe().also { saveProbe(checked, it, environment) }
        } catch (error: Throwable) {
            try {
                interruptProbe(checked.id, error)
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
        if (selectAfter && result.outcome == ProbeOutcome.PASSED) store.select(checked.id, environment)
    }

    suspend fun recover(record: ComponentRecord<D>, removeFiles: () -> Unit) {
        when (record.operation) {
            ComponentOperation.IMPORTING, ComponentOperation.DELETING -> {
                removeFiles()
                store.remove(record.id)
            }

            ComponentOperation.CHECKING -> failProbe(record, "上次检测中断，请重新检测")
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
            check(installed.files != FileState.MISSING) { installed.report }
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

    private suspend fun saveProbe(
        record: ComponentRecord<D>,
        result: ProbeResult,
        environment: String
    ) {
        store.replace(
            record.copy(
                operation = null, probe = ProbeRecord(
                    outcome = result.outcome,
                    contentDigest = record.sha256, report = result.report, payload = result.payload,
                    checkedAt = System.currentTimeMillis(), environment = environment,
                )
            )
        )
    }

    private suspend fun interruptProbe(id: String, error: Throwable) {
        withContext(NonCancellable) {
            val latest = store.record(id)
            if (latest.operation == ComponentOperation.CHECKING) {
                failProbe(latest, error.message ?: "检测中断")
            }
        }
    }

    private suspend fun failProbe(record: ComponentRecord<D>, message: String) {
        store.replace(
            record.copy(
                operation = null, probe = record.probe.copy(
                    outcome = ProbeOutcome.FAILED, report = message, payload = null,
                )
            )
        )
    }
}
