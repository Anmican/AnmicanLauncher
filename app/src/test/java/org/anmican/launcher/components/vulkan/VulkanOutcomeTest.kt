package org.anmican.launcher.components.vulkan

import kotlinx.serialization.json.Json
import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class VulkanOutcomeTest {
    @Test fun collectionStatusDoesNotDependOnMinecraftRequirements() {
        val caps = collectedVulkan
        assertEquals(ProbeOutcome.PASSED, caps.toProbeResult().outcome)
        assertEquals(caps, ProbeRecord(payload = caps.toProbeResult().payload).vulkanCapabilities)
        assertEquals("", caps.toProbeResult().report)
        assertEquals(ProbeOutcome.FAILED, caps.copy(error = "无法读取").toProbeResult().outcome)
        assertEquals(ProbeOutcome.FAILED, caps.copy(devices = emptyList()).toProbeResult().outcome)
    }

    @Test fun nativeFailureRemainsStructuredInSettings() {
        val failure = VulkanProbe.Failure("vkGetPhysicalDeviceFeatures2")
        val caps = collectedVulkan.copy(devices = listOf(
            collectedVulkan.devices.single().copy(failure = failure),
        ))
        val probe = ProbeRecord(outcome = caps.toProbeResult().outcome, payload = caps.toProbeResult().payload)
        val restored = Json.decodeFromString<ProbeRecord>(Json.encodeToString(probe))
        assertEquals(ProbeOutcome.FAILED, restored.outcome)
        assertEquals(failure, restored.vulkanCapabilities?.devices?.single()?.failure)
        assertFalse(restored.vulkanCapabilities!!.collected)
    }

    @Test fun oldSuccessfulReportNeedsAFullCapabilityProbe() {
        val record = ComponentRecord("system", "系统", VulkanDetails(VulkanSource.SYSTEM),
            probe = ProbeRecord(ProbeOutcome.PASSED, environment = "A"))
        assertEquals(CheckState.STALE, record.effectiveState("A"))
        assertFalse(record.canUse("A"))
    }
}

// Capability collection can succeed on a device that is too old for Minecraft.
internal val collectedVulkan = VulkanProbe.Caps(
    loaderApiVersion = 1 shl 22,
    instanceExtensions = emptyList(),
    devices = listOf(VulkanProbe.Device("GPU", 1 shl 22, 0, false, emptyList(), emptyList())),
)
