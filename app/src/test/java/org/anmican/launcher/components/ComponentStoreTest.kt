package org.anmican.launcher.components

import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.collectedVulkan
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.jre.JvmProbeResult
import org.junit.Assert.*
import org.junit.Test

class ComponentStoreTest : StringResourceTest() {
    private val jre = ComponentRecord("java", "Java", JreDetails(), probe = ProbeRecord("env", JvmProbeResult("25").toPayload()))
    private val driver = ComponentRecord("driver", "Driver", VulkanDetails(VulkanSource.IMPORTED),
        probe = ProbeRecord("env", collectedVulkan.toPayload()))

    @Test fun registeringBuiltInDriverPreservesItsProbeAndSelection() {
        val builtIn = driver.copy(id = "vulkan:system", details = VulkanDetails(VulkanSource.SYSTEM))
        val existing = VulkanSettingsData(listOf(builtIn), selectedId = builtIn.id)
        val discovered = builtIn.copy(probe = null)
        assertEquals(existing, existing.register(discovered))
        assertEquals(listOf(discovered), VulkanSettingsData().register(discovered).records)
    }

    @Test fun identicalIdsAreScopedToTheirModule() {
        val settings = ComponentSettingsData(
            jre = JreSettingsData(listOf(jre), jre.id),
            vulkan = VulkanSettingsData(listOf(driver.copy(id = jre.id)), jre.id),
        )
        val removed = settings.let { it.copy(vulkan = it.vulkan.remove(jre.id)) }
        assertEquals(settings.jre, removed.jre)
        assertTrue(removed.vulkan.records.isEmpty())
        assertNull(removed.vulkan.selectedId)
    }

    @Test fun selectingDriverPreservesJreAndDriverRecord() {
        val original = ComponentSettingsData(jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver)))
        val selected = original.let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
        assertEquals(jre.id, selected.jre.selectedId)
        assertEquals(driver.id, selected.vulkan.selectedId)
        assertEquals(driver, selected.vulkan.selected)
    }

    @Test fun deletingSelectedDriverClearsItsSelectionAndReportOnly() {
        val selected = ComponentSettingsData(
            jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver))).let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
        val removed = selected.let { it.copy(vulkan = it.vulkan.remove(driver.id)) }
        assertEquals(listOf(jre), (removed.jre.records + removed.vulkan.records))
        assertEquals(jre.id, removed.jre.selectedId)
        assertNull(removed.vulkan.selectedId)
        assertNull(removed.vulkan.selected)
    }

    @Test(expected = IllegalStateException::class)
    fun selectionRejectsAnActiveOperationEvenWithAPassedProbe() {
        ComponentSettingsData(vulkan = VulkanSettingsData(listOf(
            driver.copy(operation = ComponentOperation.DELETING)))).let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
    }
}
