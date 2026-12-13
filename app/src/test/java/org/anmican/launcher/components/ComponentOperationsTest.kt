package org.anmican.launcher.components

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.operation.ComponentOperations
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.probedJavaVersion
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.jre.JvmProbeResult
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
            operations.check(record, "env", false) { JvmProbeResult("25").toPayload() }
            val previous = data.value.records.single()
            assertNotNull(previous.probe)
            operations.check(previous, "env", true) {
                assertNull(data.value.records.single().probe)
                assertEquals(ComponentOperation.CHECKING, data.value.records.single().operation)
                error("interrupted")
            }
        }
        assertEquals("interrupted", failure.exceptionOrNull()?.message)
        assertNull(data.value.records.single().operation)
        assertNull(data.value.records.single().probe)
        assertNull(data.value.selected)
    }

    @Test fun selectionFailurePreservesCompletedProbe() = runBlocking {
        rejectSelection = true
        assertTrue(runCatching {
            operations.check(record, "env", true) { JvmProbeResult("25.0.1").toPayload() }
        }.isFailure)
        assertTrue(data.value.records.single().canUse("env"))
        assertNull(data.value.selected)
    }

    @Test fun onlyPassingProbeSelects() = runBlocking {
        assertTrue(runCatching {
            operations.check(record, "env", true) { JvmProbeResult("").toPayload() }
        }.isFailure)
        assertNull(data.value.selected)
        assertEquals(CheckState.UNTESTED, data.value.records.single().effectiveState("env"))
        operations.check(data.value.records.single(), "env", true) { JvmProbeResult("25.0.1").toPayload() }
        assertEquals(record.id, data.value.selectedId)
        val probe = checkNotNull(data.value.records.single().probe)
        assertEquals("25.0.1", probe.probedJavaVersion)
    }

    @Test fun cleanupFailureKeepsJournalUntilRecovery() = runBlocking {
        assertTrue(runCatching { operations.delete(record) { error("cleanup failed") } }.isFailure)
        val pending = data.value.records.single()
        assertEquals(ComponentOperation.DELETING, pending.operation)
        operations.recover(pending) {}
        assertTrue(data.value.records.isEmpty())
    }
}
