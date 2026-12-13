package org.anmican.launcher.components.vulkan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.components.common.CheckState
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class VulkanOutcomeTest {
    @Test fun collectionStatusDoesNotDependOnMinecraftRequirements() {
        val caps = collectedVulkan
        val probe = ProbeRecord("env", caps.toPayload())
        assertEquals(caps, Json.decodeFromString<ProbeRecord>(Json.encodeToString(probe)).vulkanCapabilities)
        assertTrue(VulkanDetails(VulkanSource.SYSTEM).isProbeCurrent(probe))
    }

    @Test fun incompleteCapabilitiesCannotBeUsed() {
        val details = VulkanDetails(VulkanSource.SYSTEM)
        val device = collectedVulkan.devices.single().copy(failure = VulkanProbe.Failure("vkGetPhysicalDeviceFeatures2"))
        for (caps in listOf(
            collectedVulkan.copy(error = "无法读取"),
            collectedVulkan.copy(devices = emptyList()),
            collectedVulkan.copy(devices = listOf(device)),
        )) {
            assertFalse(details.isProbeCurrent(ProbeRecord("env", caps.toPayload())))
        }
    }

    @Test fun malformedCapabilitiesRequireAnotherProbe() {
        val record = ComponentRecord("system", "系统", VulkanDetails(VulkanSource.SYSTEM),
            probe = ProbeRecord("A", JsonObject(emptyMap())))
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
