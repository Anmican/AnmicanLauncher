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
import org.anmican.launcher.components.jre.requireForLaunch
import org.anmican.launcher.components.jre.resolveForLaunch
import org.anmican.launcher.components.jre.JreResolution
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.MinecraftVulkanRequirements
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanResolution
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.requireForLaunch
import org.anmican.launcher.components.vulkan.resolveForLaunch
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.components.vulkan.vulkanCapabilities
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class LaunchComponentsTest : StringResourceTest() {
    private val jre17 = ComponentRecord(
        "java17", "Java 17", JreDetails("17.0.1", 17),
        probe = ProbeRecord("env", JvmProbeResult("17.0.1").toPayload()),
    )
    private val jre21 = ComponentRecord(
        "java21", "Java 21", JreDetails("21.0.2", 21),
        probe = ProbeRecord("env", JvmProbeResult("21.0.2").toPayload()),
    )
    private val jre25 = ComponentRecord(
        "java25", "Java 25", JreDetails("25", 25),
        probe = ProbeRecord("env", JvmProbeResult("25").toPayload()),
    )
    private val api12 = (1 shl 22) or (2 shl 12)
    private val api13 = (1 shl 22) or (3 shl 12)
    private fun compatibleCaps(deviceApiVersion: Int) = VulkanProbe.Caps(
        api12,
        listOf("VK_KHR_surface", "VK_KHR_android_surface"),
        listOf(VulkanProbe.Device(
            "GPU", deviceApiVersion, 0, true,
            listOf("VK_KHR_swapchain", "VK_KHR_synchronization2", "VK_EXT_vertex_attribute_divisor"),
            listOf(
                "multiDrawIndirect", "drawIndirectFirstInstance", "samplerAnisotropy",
                "shaderDrawParameters", "timelineSemaphore", "hostQueryReset",
                "synchronization2", "vertexAttributeInstanceRateDivisor",
            ),
        )),
    )
    private val caps = compatibleCaps(api12)
    private val driverSystem13 = ComponentRecord(
        "vulkan:system", "System", VulkanDetails(VulkanSource.SYSTEM),
        probe = ProbeRecord("env", compatibleCaps(api13).toPayload()),
    )
    private val driverBundled13 = ComponentRecord(
        "vulkan:bundled", "Bundled", VulkanDetails(VulkanSource.BUNDLED),
        sha256 = "bundled", probe = ProbeRecord("env", compatibleCaps(api13).toPayload()),
    )
    private val driverImported12 = ComponentRecord(
        "driver-12", "Turnip 1.2", VulkanDetails(VulkanSource.IMPORTED),
        sha256 = "hash", probe = ProbeRecord("env", caps.toPayload()),
    )
    private val driverImported13 = ComponentRecord(
        "driver-13", "Turnip 1.3", VulkanDetails(VulkanSource.IMPORTED),
        sha256 = "hash13", probe = ProbeRecord("env", compatibleCaps(api13).toPayload()),
    )

    @Test fun jreAutoSelectsHighestCompatibleAndHonorsManualPinWithoutFallback() {
        val catalog = JreSettingsData(listOf(jre17, jre21, jre25))
        val auto21 = catalog.resolveForLaunch("env", minimumJavaMajor = 21) as JreResolution.Matched
        assertTrue(auto21.automatic)
        assertEquals(jre25, auto21.record)

        // Manual pin keeps Java 21 even when Java 25 is installed.
        val pinned21 = catalog.resolveForLaunch("env", minimumJavaMajor = 21, preferredId = jre21.id)
            as JreResolution.Matched
        assertFalse(pinned21.automatic)
        assertEquals(jre21, pinned21.record)

        // Below minimum major version is rejected in both auto and manual modes.
        assertThrows(IllegalStateException::class.java) {
            JreSettingsData(listOf(jre17)).requireForLaunch("env", minimumJavaMajor = 21)
        }
        assertThrows(IllegalStateException::class.java) {
            catalog.requireForLaunch("env", minimumJavaMajor = 21, preferredId = jre17.id)
        }

        // Deleted / invalid manual pin never silently falls back to automatic selection.
        assertThrows(IllegalStateException::class.java) {
            catalog.requireForLaunch("env", minimumJavaMajor = 21, preferredId = "deleted-jre")
        }
        assertThrows(IllegalStateException::class.java) {
            JreSettingsData(listOf(jre21, jre25.copy(files = FileState.MISSING)))
                .requireForLaunch("env", minimumJavaMajor = 21, preferredId = jre25.id)
        }
    }

    @Test fun vulkanAutoSelectsHighestApiVersionWithSourcePriorityAndHonorsManualPin() {
        val mc26_4 = MinecraftVersion(26, 4)
        // Picks 1.3 over 1.2, and among equal 1.3 prefers IMPORTED > BUNDLED > SYSTEM.
        val allEqualSources = VulkanSettingsData(listOf(driverImported12, driverSystem13, driverBundled13, driverImported13))
        val bestImported = allEqualSources.resolveForLaunch("env", mc26_4) as VulkanResolution.Matched
        assertTrue(bestImported.automatic)
        assertEquals(driverImported13, bestImported.record)

        val bundledOverSystem = VulkanSettingsData(listOf(driverSystem13, driverBundled13))
            .resolveForLaunch("env", mc26_4) as VulkanResolution.Matched
        assertEquals(driverBundled13, bundledOverSystem.record)

        // Skips incompatible unprobed/unusable or feature-lacking drivers automatically.
        val legacyMc26_3 = MinecraftVersion(26, 3)
        val unverified13 = driverImported13.copy(probe = null)
        assertThrows(IllegalStateException::class.java) {
            VulkanSettingsData(listOf(driverImported12, unverified13)).requireForLaunch("env", legacyMc26_3)
        }

        // Manual pin keeps 1.2 even when 1.3 is installed.
        val pinned12 = allEqualSources.resolveForLaunch("env", mc26_4, preferredId = driverImported12.id)
            as VulkanResolution.Matched
        assertFalse(pinned12.automatic)
        assertEquals(driverImported12, pinned12.record)

        // Deleted or compromised manual pin never falls back to auto selection.
        assertThrows(IllegalStateException::class.java) {
            allEqualSources.requireForLaunch("env", mc26_4, preferredId = "deleted-driver")
        }
        assertThrows(IllegalStateException::class.java) {
            allEqualSources.requireForLaunch("env", legacyMc26_3, preferredId = driverImported12.id)
        }
        for (operation in ComponentOperation.entries) {
            assertThrows(IllegalStateException::class.java) {
                VulkanSettingsData(listOf(driverBundled13, driverImported12.copy(operation = operation)))
                    .requireForLaunch("env", mc26_4, preferredId = driverImported12.id)
            }
        }
        assertThrows(IllegalStateException::class.java) {
            VulkanSettingsData(listOf(driverBundled13, driverImported12.readFiles { driverImported12.copy(sha256 = "changed") }))
                .requireForLaunch("env", mc26_4, preferredId = driverImported12.id)
        }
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
        val restored = Json.decodeFromString<ProbeRecord>(Json.encodeToString(driverImported12.probe))
        assertEquals(caps, restored.vulkanCapabilities)
        assertEquals(driverImported12.probe, restored)
    }
}
