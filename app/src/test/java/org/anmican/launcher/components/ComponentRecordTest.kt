package org.anmican.launcher.components

import kotlinx.coroutines.runBlocking
import org.anmican.launcher.components.common.*
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.jre.JvmProbeResult
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ComponentRecordTest {
    private val passed = ComponentRecord("java", "Java", JreDetails("25", 25), sha256 = "digest",
        probe = ProbeRecord("env", JvmProbeResult("25").toPayload()))

    @Test fun onlyImportedDriversAreRemovable() {
        assertEquals("25", passed.details.version)
        for (source in VulkanSource.entries) {
            val driver = ComponentRecord("driver", "Driver", VulkanDetails(source))
            assertEquals(source, driver.details.source)
            assertEquals(source == VulkanSource.IMPORTED, driver.removable)
        }
    }

    @Test fun operationsAndMissingFilesBlockUseWithoutDiscardingProbe() {
        for (operation in ComponentOperation.entries) {
            val busy = passed.copy(operation = operation)
            assertFalse(busy.canUse("env"))
            assertEquals(passed.probe, busy.probe)
            assertTrue(busy.copy(operation = null).canUse("env"))
        }
        assertFalse(passed.copy(files = FileState.MISSING).canUse("env"))
    }
    @Test fun probeIsBoundToContentAndEnvironment() {
        assertTrue(passed.canUse("env"))
        assertFalse(passed.canUse("new"))
        assertEquals(passed.probe, passed.readFiles { passed }.probe)
        val changed = passed.readFiles { passed.copy(sha256 = "changed") }
        assertNull(changed.probe)
        assertFalse(changed.canUse("env"))
        assertNull(passed.readFiles { error("missing") }.probe)
        assertEquals(CheckState.UNTESTED, changed.effectiveState("env"))
        assertEquals(CheckState.STALE, passed.effectiveState("new"))
    }
    @Test fun typedRecordsAndJournalRoundTrip() = runBlocking {
        val records = ComponentOperation.entries.map { passed.copy(id = it.name, operation = it) }
        val driver = ComponentRecord("system", "System", VulkanDetails(VulkanSource.SYSTEM))
        val settings = ComponentSettingsData(jre = JreSettingsData(records, records.first().id),
            vulkan = VulkanSettingsData(listOf(driver), "system"))
        val output = ByteArrayOutputStream()
        ComponentSettingsSerializer.writeTo(settings, output)
        assertEquals(settings, ComponentSettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray())))
    }
}
