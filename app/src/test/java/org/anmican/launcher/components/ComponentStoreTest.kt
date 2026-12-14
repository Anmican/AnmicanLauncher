package org.anmican.launcher.components

import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.collectedVulkan
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.settings.SettingsData
import org.junit.Assert.*
import org.junit.Test

class ComponentStoreTest : StringResourceTest() {
    private val jre = ComponentRecord("java", "Java", JreDetails(), probe = ProbeRecord("env", JvmProbeResult("25").toPayload()))
    private val driver = ComponentRecord("driver", "Driver", VulkanDetails(VulkanSource.IMPORTED),
        probe = ProbeRecord("env", collectedVulkan.toPayload()))

    @Test fun independentInitializationPreservesBothCatalogsInEitherOrder() {
        for (order in listOf(listOf(jre, driver), listOf(driver, jre))) {
            var settings = SettingsData(jre = JreSettingsData(selectedId = jre.id), vulkan = VulkanSettingsData(selectedId = driver.id))
            for (record in order) settings = if (record === jre) {
                settings.copy(jre = settings.jre.initialize(listOf(jre)))
            } else {
                settings.copy(vulkan = settings.vulkan.initialize(listOf(driver)))
            }
            assertEquals(setOf(jre, driver), (settings.jre.records + settings.vulkan.records).toSet())
            assertTrue(settings.jre.initialized && settings.vulkan.initialized)
            assertEquals(jre.id, settings.jre.selectedId)
            assertEquals(driver.id, settings.vulkan.selectedId)
        }
    }

    @Test fun initializationDoesNotOverwriteExistingProbeOrOperationJournal() {
        val deleting = jre.copy(operation = ComponentOperation.DELETING)
        val original = SettingsData(jre = JreSettingsData(listOf(deleting)), vulkan = VulkanSettingsData(listOf(driver)))
        val initialized = original.let { it.copy(jre = it.jre.initialize(listOf(jre.copy(probe = null)))) }
        assertEquals(listOf(deleting, driver), (initialized.jre.records + initialized.vulkan.records))
        assertTrue(initialized.jre.initialized && !initialized.vulkan.initialized)
        assertEquals(initialized, initialized.let { it.copy(jre = it.jre.initialize(emptyList())) })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongSerializedDiscriminator() {
        JreDetails(type = "vulkan")
    }

    @Test fun identicalIdsAreScopedToTheirModule() {
        val settings = SettingsData(
            jre = JreSettingsData(listOf(jre), true, jre.id),
            vulkan = VulkanSettingsData(listOf(driver.copy(id = jre.id)), true, jre.id),
        )
        val removed = settings.let { it.copy(vulkan = it.vulkan.remove(jre.id)) }
        assertEquals(settings.jre, removed.jre)
        assertTrue(removed.vulkan.records.isEmpty())
        assertNull(removed.vulkan.selectedId)
    }

    @Test fun selectingDriverPreservesJreAndDriverRecord() {
        val original = SettingsData(jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver)))
        val selected = original.let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
        assertEquals(jre.id, selected.jre.selectedId)
        assertEquals(driver.id, selected.vulkan.selectedId)
        assertEquals(driver, selected.vulkan.selected)
    }

    @Test fun deletingSelectedDriverClearsItsSelectionAndReportOnly() {
        val selected = SettingsData(
            jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver))).let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
        val removed = selected.let { it.copy(vulkan = it.vulkan.remove(driver.id)) }
        assertEquals(listOf(jre), (removed.jre.records + removed.vulkan.records))
        assertEquals(jre.id, removed.jre.selectedId)
        assertNull(removed.vulkan.selectedId)
        assertNull(removed.vulkan.selected)
    }

    @Test fun reconcilingDriversAfterApkUpdateClearsMissingSelectionAndRegistersNewFiles() {
        val system = ComponentRecord("vulkan:system", "System", VulkanDetails(VulkanSource.SYSTEM))
        val bundled = ComponentRecord("vulkan:bundled", "Bundled", VulkanDetails(VulkanSource.BUNDLED))
        val added = driver.copy(id = "added", probe = null)
        val settings = SettingsData(jre = JreSettingsData(listOf(jre), selectedId = jre.id),
            vulkan = VulkanSettingsData(listOf(system, bundled, driver), selectedId = bundled.id))

        val reconciled = settings.let { it.copy(vulkan = it.vulkan.reconcile(listOf(system, driver, added))) }
        assertEquals(listOf(jre, system, driver, added), (reconciled.jre.records + reconciled.vulkan.records))
        assertEquals(jre.id, reconciled.jre.selectedId)
        assertNull(reconciled.vulkan.selectedId)

        val withBundle = reconciled.let { it.copy(vulkan = it.vulkan.reconcile(listOf(system, bundled, added))) }
        assertEquals(setOf(jre, system, bundled, added), (withBundle.jre.records + withBundle.vulkan.records).toSet())
        assertNull(withBundle.vulkan.selectedId)
    }

    @Test fun reconciliationKeepsPendingOperationsAndExistingSelection() {
        val deleting = driver.copy(id = "pending", operation = ComponentOperation.DELETING)
        val current = SettingsData(vulkan = VulkanSettingsData(listOf(driver, deleting), selectedId = driver.id))
        val updated = driver.readFiles { driver.copy(sha256 = "new") }
        val reconciled = current.let { it.copy(vulkan = it.vulkan.reconcile(listOf(updated))) }
        assertEquals(listOf(updated, deleting), (reconciled.jre.records + reconciled.vulkan.records))
        assertEquals(driver.id, reconciled.vulkan.selectedId)
        assertFalse(reconciled.vulkan.selected!!.canUse("env"))
    }

    @Test(expected = IllegalStateException::class)
    fun selectionRejectsAnActiveOperationEvenWithAPassedProbe() {
        SettingsData(vulkan = VulkanSettingsData(listOf(
            driver.copy(operation = ComponentOperation.DELETING)))).let { it.copy(vulkan = it.vulkan.select(driver.id, "env")) }
    }
}
