package org.anmican.launcher.components

import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.FileState
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.ComponentRecord

import org.anmican.launcher.game.launch.LaunchComponents
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.vulkan.VulkanDetails

import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.components.vulkan.VulkanSource

import org.junit.Assert.*
import org.junit.Test

class LaunchComponentsTest {
    private val jre = ComponentRecord("java", "Java", JreDetails(), probe = ProbeRecord(ProbeOutcome.PASSED, environment = "env"))
    private val driver = ComponentRecord("driver", "Driver", VulkanDetails(VulkanSource.IMPORTED),
        sha256 = "hash", probe = ProbeRecord(ProbeOutcome.PASSED, "hash", "env"))
    private val settings = SettingsData(jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver), selectedId = driver.id))

    @Test fun resolvesOnlyTheExplicitSelections() {
        assertEquals(LaunchComponents.Selection(jre, driver), LaunchComponents.selected(settings, jre.id, "env"))
        rejects(settings.copy(jre = settings.jre.copy(selectedId = null)))
        rejects(settings.copy(vulkan = settings.vulkan.copy(selectedId = null)))
        rejects(settings.copy(vulkan = settings.vulkan.copy(selectedId = jre.id)))
        rejects(settings.copy(jre = settings.jre.copy(records = emptyList())))
    }
    @Test fun rejectsAnOperationOrChangedContentInEitherSelectedComponent() {
        for (operation in ComponentOperation.entries) {
            rejects(settings.copy(jre = settings.jre.copy(records = listOf(jre.copy(operation = operation)))))
            rejects(settings.copy(vulkan = settings.vulkan.copy(records = listOf(driver.copy(operation = operation)))))
        }
        rejects(settings.copy(vulkan = settings.vulkan.copy(records = listOf(driver.copy(sha256 = "changed")))))
        rejects(settings.copy(jre = settings.jre.copy(records = listOf(jre.copy(files = FileState.MISSING)))))
    }
    private fun rejects(value: SettingsData) {
        try { LaunchComponents.selected(value, jre.id, "env"); fail("Expected launch to be rejected") }
        catch (_: IllegalStateException) { }
    }
}
