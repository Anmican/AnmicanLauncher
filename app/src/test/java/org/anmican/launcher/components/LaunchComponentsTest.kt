package org.anmican.launcher.components

import kotlinx.serialization.json.Json
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.components.jre.JreItem
import org.anmican.launcher.components.jre.JreResolution
import org.anmican.launcher.components.jre.JreSource
import org.anmican.launcher.components.jre.requireForLaunch
import org.anmican.launcher.components.jre.resolveForLaunch
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.components.vulkan.MinecraftVulkanRequirements
import org.anmican.launcher.components.vulkan.VulkanItem
import org.anmican.launcher.components.vulkan.VulkanResolution
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.requireForLaunch
import org.anmican.launcher.components.vulkan.resolveForLaunch
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.components.vulkan.vulkanCapabilities
import org.anmican.launcher.components.jre.JreState
import org.anmican.launcher.components.vulkan.VulkanState
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchComponentsTest : StringResourceTest() {
    private val jre17 = JreItem(
        id = "java17", name = "Java 17", source = JreSource.IMPORTED,
        version = "17.0.1", majorVersion = 17,
        probeState = ProbeState.Ready(JvmProbeResult("17.0.1").toPayload()),
    )
    private val jre21 = JreItem(
        id = "java21", name = "Java 21", source = JreSource.IMPORTED,
        version = "21.0.2", majorVersion = 21,
        probeState = ProbeState.Ready(JvmProbeResult("21.0.2").toPayload()),
    )
    private val jre25 = JreItem(
        id = "java25", name = "Java 25", source = JreSource.BUNDLED,
        version = "25", majorVersion = 25,
        probeState = ProbeState.Ready(JvmProbeResult("25").toPayload()),
    )
    private val api12 = (1 shl 22) or (2 shl 12)
    private val api13 = (1 shl 22) or (3 shl 12)
    private fun compatibleCaps(deviceApiVersion: Int) = VulkanProbe.Caps(
        api12,
        listOf("VK_KHR_surface", "VK_KHR_android_surface"),
        listOf(
            VulkanProbe.Device(
                "GPU", deviceApiVersion, 0, true,
                listOf("VK_KHR_swapchain", "VK_KHR_synchronization2", "VK_EXT_vertex_attribute_divisor"),
                listOf(
                    "multiDrawIndirect", "drawIndirectFirstInstance", "samplerAnisotropy",
                    "shaderDrawParameters", "timelineSemaphore", "hostQueryReset",
                    "synchronization2", "vertexAttributeInstanceRateDivisor",
                ),
            ),
        ),
    )
    private val caps = compatibleCaps(api12)
    private val driverSystem13 = VulkanItem(
        id = "system", name = "System", source = VulkanSource.SYSTEM,
        probeState = ProbeState.Ready(compatibleCaps(api13).toPayload()),
    )
    private val driverBundled13 = VulkanItem(
        id = "bundled:turnip", name = "Bundled", source = VulkanSource.BUNDLED,
        assetPath = "libvulkan_freedreno.so",
        probeState = ProbeState.Ready(compatibleCaps(api13).toPayload()),
    )
    private val driverImported12 = VulkanItem(
        id = "driver-12", name = "Turnip 1.2", source = VulkanSource.IMPORTED,
        sha256 = "hash",
        probeState = ProbeState.Ready(caps.toPayload()),
    )
    private val driverImported13 = VulkanItem(
        id = "driver-13", name = "Turnip 1.3", source = VulkanSource.IMPORTED,
        sha256 = "hash13",
        probeState = ProbeState.Ready(compatibleCaps(api13).toPayload()),
    )

    @Test fun jreAutoSelectsClosestCompatibleAndHonorsManualPinWithoutFallback() {
        val state = JreState(items = listOf(jre17, jre21, jre25), loaded = true, syncing = false)
        val auto21 = state.resolveForLaunch(minimumJavaMajor = 21) as JreResolution.Matched
        assertTrue(auto21.automatic)
        assertEquals(jre21, auto21.item)
        assertEquals(jre17, state.requireForLaunch(17))
        assertEquals(jre21, state.requireForLaunch(18))
        assertEquals(jre25, state.requireForLaunch(21, jre25.id))
        assertEquals(jre25, state.copy(items = listOf(jre25)).requireForLaunch(17))

        // Manual pin keeps Java 21 even when Java 25 is installed.
        val pinned21 = state.resolveForLaunch(minimumJavaMajor = 21, preferredId = jre21.id)
            as JreResolution.Matched
        assertFalse(pinned21.automatic)
        assertEquals(jre21, pinned21.item)

        // Below minimum major version is rejected in both auto and manual modes.
        assertThrows(IllegalStateException::class.java) {
            JreState(items = listOf(jre17), loaded = true, syncing = false)
                .requireForLaunch(minimumJavaMajor = 21)
        }
        assertThrows(IllegalStateException::class.java) {
            state.requireForLaunch(minimumJavaMajor = 21, preferredId = jre17.id)
        }

        // Deleted / invalid manual pin never silently falls back to automatic selection.
        assertThrows(IllegalStateException::class.java) {
            state.requireForLaunch(minimumJavaMajor = 21, preferredId = "deleted-jre")
        }
        assertThrows(IllegalStateException::class.java) {
            JreState(
                items = listOf(jre21, jre25.copy(probeState = ProbeState.Missing("gone"))),
                loaded = true,
                syncing = false,
            ).requireForLaunch(minimumJavaMajor = 21, preferredId = jre25.id)
        }
    }

    @Test fun vulkanAutoSelectsHighestApiVersionWithSourcePriorityAndHonorsManualPin() {
        val mc26_4 = MinecraftVersion(26, 4)
        // Picks 1.3 over 1.2, and among equal 1.3 prefers IMPORTED > BUNDLED > SYSTEM.
        val allEqualSources = VulkanState(
            items = listOf(driverImported12, driverSystem13, driverBundled13, driverImported13),
            loaded = true,
            syncing = false,
        )
        val bestImported = allEqualSources.resolveForLaunch(mc26_4) as VulkanResolution.Matched
        assertTrue(bestImported.automatic)
        assertEquals(driverImported13, bestImported.item)

        val bundledOverSystem = VulkanState(
            items = listOf(driverSystem13, driverBundled13),
            loaded = true,
            syncing = false,
        ).resolveForLaunch(mc26_4) as VulkanResolution.Matched
        assertEquals(driverBundled13, bundledOverSystem.item)

        // Skips unprobed / incompatible drivers automatically.
        val legacyMc26_3 = MinecraftVersion(26, 3)
        val unverified13 = driverImported13.copy(probeState = ProbeState.Pending)
        assertThrows(IllegalStateException::class.java) {
            VulkanState(items = listOf(driverImported12, unverified13), loaded = true, syncing = false)
                .requireForLaunch(legacyMc26_3)
        }

        // Manual pin keeps 1.2 even when 1.3 is installed.
        val pinned12 = allEqualSources.resolveForLaunch(mc26_4, preferredId = driverImported12.id)
            as VulkanResolution.Matched
        assertFalse(pinned12.automatic)
        assertEquals(driverImported12, pinned12.item)

        // Deleted, failed, or missing manual pin never falls back to auto selection.
        assertThrows(IllegalStateException::class.java) {
            allEqualSources.requireForLaunch(mc26_4, preferredId = "deleted-driver")
        }
        assertThrows(IllegalStateException::class.java) {
            allEqualSources.requireForLaunch(legacyMc26_3, preferredId = driverImported12.id)
        }
        assertThrows(IllegalStateException::class.java) {
            VulkanState(
                items = listOf(driverBundled13, driverImported12.copy(probeState = ProbeState.Failed("boom"))),
                loaded = true,
                syncing = false,
            ).requireForLaunch(mc26_4, preferredId = driverImported12.id)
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
        val mismatched = caps.copy(
            devices = listOf(
                first.copy(apiVersion = api12 - (1 shl 12)),
                first.copy(name = "Other GPU", extensions = emptyList()),
            ),
        )
        assertThrows(IllegalStateException::class.java) {
            MinecraftVulkanRequirements.check(MinecraftVersion(26, 4), mismatched)
        }
    }

    @Test fun probePayloadPreservesCapabilitiesAcrossJsonRoundTrip() {
        val result = caps.toPayload()
        assertEquals(result, Json.parseToJsonElement(result.toString()))
        assertEquals(caps, result.vulkanCapabilities)
    }
}
