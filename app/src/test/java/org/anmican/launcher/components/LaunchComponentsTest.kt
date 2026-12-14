package org.anmican.launcher.components

import kotlinx.serialization.json.Json
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.common.ComponentOperation
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.FileState
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.readFiles
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.MinecraftVulkanRequirements
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.components.vulkan.vulkanCapabilities
import org.anmican.launcher.components.jre.requireSelected
import org.anmican.launcher.components.vulkan.requireSelected
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class LaunchComponentsTest : StringResourceTest() {
    private val jre = ComponentRecord("java", "Java", JreDetails(), probe = ProbeRecord("env", JvmProbeResult("25").toPayload()))
    private val api12 = (1 shl 22) or (2 shl 12)
    private val caps = VulkanProbe.Caps(
        api12,
        listOf("VK_KHR_surface", "VK_KHR_android_surface"),
        listOf(VulkanProbe.Device(
            "GPU", api12, 0, true,
            listOf("VK_KHR_swapchain", "VK_KHR_synchronization2", "VK_EXT_vertex_attribute_divisor"),
            listOf(
                "multiDrawIndirect", "drawIndirectFirstInstance", "samplerAnisotropy",
                "shaderDrawParameters", "timelineSemaphore", "hostQueryReset",
                "synchronization2", "vertexAttributeInstanceRateDivisor",
            ),
        )),
    )
    private val driver = ComponentRecord("driver", "Driver", VulkanDetails(VulkanSource.IMPORTED),
        sha256 = "hash", probe = ProbeRecord("env", caps.toPayload()))
    private val settings = ComponentSettingsData(jre = JreSettingsData(listOf(jre), selectedId = jre.id), vulkan = VulkanSettingsData(listOf(driver), selectedId = driver.id))

    @Test fun resolvesOnlyTheExplicitSelections() {
        assertEquals(jre, settings.jre.requireSelected("env"))
        assertEquals(driver, settings.vulkan.requireSelected("env"))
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
        rejects(settings.copy(vulkan = settings.vulkan.copy(records = listOf(driver.readFiles { driver.copy(sha256 = "changed") }))))
        rejects(settings.copy(jre = settings.jre.copy(records = listOf(jre.copy(files = FileState.MISSING)))))
    }
    private fun rejects(value: ComponentSettingsData) {
        try { value.jre.requireSelected("env"); value.vulkan.requireSelected("env"); fail("Expected launch to be rejected") }
        catch (_: IllegalStateException) { }
    }

    @Test fun legacyRequirementsEndAtFirst26_4Snapshot() {
        for (id in listOf("26.3-snapshot-4", "26.3-rc-1", "26.3")) {
            val failure = assertThrows(IllegalStateException::class.java) {
                MinecraftVulkanRequirements.check(requireNotNull(MinecraftVersion.parse(id)), caps)
            }
            assertTrue(failure.message.orEmpty().contains("VK_KHR_dynamic_rendering"))
            assertTrue(failure.message.orEmpty().contains("VK_KHR_push_descriptor"))
            assertTrue(failure.message.orEmpty().contains("dynamicRendering"))
        }
        for (id in listOf("26.4-snapshot-1", "26.4-pre-1", "26.4-rc-1", "26.4")) {
            MinecraftVulkanRequirements.check(requireNotNull(MinecraftVersion.parse(id)), caps)
        }
    }

    @Test fun requiredCapabilitiesMustBelongToTheSameDevice() {
        val first = caps.devices.single()
        val mismatched = caps.copy(devices = listOf(
            first.copy(apiVersion = api12 - (1 shl 12)),
            first.copy(name = "Other GPU", extensions = emptyList()),
        ))
        assertThrows(IllegalStateException::class.java) {
            MinecraftVulkanRequirements.check(MinecraftVersion(26, 4), mismatched)
        }
    }

    @Test fun probeReplyAndStoredRecordPreserveCapabilities() {
        val result = caps.toPayload()
        assertEquals(result, Json.parseToJsonElement(result.toString()))
        val restored = Json.decodeFromString<ProbeRecord>(Json.encodeToString(driver.probe))
        assertEquals(caps, restored.vulkanCapabilities)
        assertEquals(driver.probe, restored)
    }
}
