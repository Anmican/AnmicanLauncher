package org.anmican.launcher.components

import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.ComponentRecord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.probe.ProbeResult
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.junit.Assert.*
import org.junit.Test

class ComponentOperationsTest {
    private val record = ComponentRecord("id", "Java", JreDetails())
    private val data = MutableStateFlow(JreSettingsData(listOf(record)))
    private var rejectSelection = false
    private val operations = ComponentOperations(ComponentStore(data) { update ->
        val next = update(data.value)
        check(!rejectSelection || next.selectedId == null)
        data.value = next
    })

    @Test fun failedImportCleansFilesAndRecord() = runBlocking {
        val importing = record.copy(id = "importing")
        var removed = false
        val failure = runCatching {
            operations.install(importing, removeFiles = { removed = true }) {
                assertEquals(
                    ComponentOperation.IMPORTING,
                    data.value.records.single { it.id == importing.id }.operation,
                )
                error("invalid component")
            }
        }
        assertEquals("invalid component", failure.exceptionOrNull()?.message)
        assertTrue(removed)
        assertEquals(listOf(record), data.value.records)
    }

    @Test fun interruptedProbeClearsMarkerAndBlocksSelection() = runBlocking {
        val failure = runCatching {
            operations.check(record, "env", true) {
                assertEquals(ComponentOperation.CHECKING, data.value.records.single().operation)
                error("interrupted")
            }
        }
        assertEquals("interrupted", failure.exceptionOrNull()?.message)
        assertNull(data.value.records.single().operation)
        assertEquals(ProbeOutcome.FAILED, data.value.records.single().probe.outcome)
        assertNull(data.value.selected)
    }

    @Test fun selectionFailurePreservesCompletedProbe() = runBlocking {
        rejectSelection = true
        assertTrue(runCatching {
            operations.check(record, "env", true) { ProbeResult(ProbeOutcome.PASSED, "ok") }
        }.isFailure)
        assertTrue(data.value.records.single().canUse("env"))
        assertNull(data.value.selected)
    }

    @Test fun onlyPassingProbeSelects() = runBlocking {
        operations.check(record, "env", true) { ProbeResult(ProbeOutcome.INCOMPATIBLE, "missing") }
        assertNull(data.value.selected)
        assertEquals(CheckState.INCOMPATIBLE, data.value.records.single().effectiveState("env"))
        operations.check(data.value.records.single(), "env", true) { ProbeResult(ProbeOutcome.PASSED, "ok") }
        assertEquals(record.id, data.value.selectedId)
    }

    @Test fun cleanupFailureKeepsJournalUntilRecovery() = runBlocking {
        assertTrue(runCatching { operations.delete(record) { error("cleanup failed") } }.isFailure)
        val pending = data.value.records.single()
        assertEquals(ComponentOperation.DELETING, pending.operation)
        operations.recover(pending) {}
        assertTrue(data.value.records.isEmpty())
    }
}
