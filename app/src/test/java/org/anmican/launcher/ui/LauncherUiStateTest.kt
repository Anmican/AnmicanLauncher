package org.anmican.launcher.ui

import org.anmican.launcher.components.vulkan.collectedVulkan
import org.anmican.launcher.components.vulkan.toProbeResult
import org.anmican.launcher.components.common.*
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.JreState
import org.anmican.launcher.ui.versions.VersionInstallTaskState
import org.anmican.launcher.ui.versions.VersionInstallUiState
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanRecord
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.VulkanState
import org.junit.Assert.*
import org.junit.Test

class LauncherUiStateTest {
    @Test fun launchRequiresAnExplicitSelectionOfAnExistingUsableJre() {
        val driver = ComponentRecord("driver", "Turnip", VulkanDetails(VulkanSource.BUNDLED),
            probe = ProbeRecord(ProbeOutcome.PASSED, environment = "device", payload = collectedVulkan.toProbeResult().payload))
        val jre = ComponentRecord("java25", "Java 25", JreDetails(),
            probe = ProbeRecord(ProbeOutcome.PASSED, environment = "device"))
        val state = LauncherUiState(settingsReady = true, selectedInstanceId = "26.3",
            versionDirectory = InstanceDirectorySnapshot(listOf(InstalledInstance("26.3", "26.3", java.nio.file.Path.of("26.3")))), gameSidePaddingPx = 0)
        val java = JreState(loaded = true, initializing = false, environment = "device",
            catalog = JreSettingsData(listOf(jre), selectedId = jre.id))
        val graphics = VulkanState(loaded = true, initializing = false, environment = "device",
            catalog = VulkanSettingsData(listOf(driver), selectedId = driver.id))
        val ready = java.idle && java.usable && graphics.idle && graphics.usable
        assertTrue(state.canLaunch(ready, true, false))
        assertFalse(state.canLaunch(ready, false, false))
        assertFalse(state.canLaunch(ready, true, true))
        assertFalse(state.canLaunch(false, true, false))
        assertEquals("Java 25", java.selected?.name)
        assertFalse(java.copy(catalog = java.catalog.copy(selectedId = null)).usable)
        assertFalse(java.copy(catalog = java.catalog.copy(records = emptyList())).usable)
        assertFalse(java.copy(environment = "changed-device").usable)
        assertFalse(java.copy(operating = true).idle)
        assertFalse(graphics.copy(loaded = false).idle)
        assertFalse(JreState().idle)
        for (outcome in listOf(ProbeOutcome.UNTESTED, ProbeOutcome.FAILED)) {
            val invalid = jre.copy(probe = jre.probe.copy(outcome = outcome))
            assertFalse(java.copy(catalog = java.catalog.copy(records = listOf(invalid))).usable)
        }
    }

    @Test fun driverReadinessDependsOnSelectionAndProbeForEverySource() {
        for (source in VulkanSource.entries) {
            val digest = "a".repeat(64).takeUnless { source == VulkanSource.SYSTEM }
            val driver = ComponentRecord("driver", "Vulkan", VulkanDetails(source), sha256 = digest,
                probe = ProbeRecord(ProbeOutcome.PASSED, contentDigest = digest, environment = "device", payload = collectedVulkan.toProbeResult().payload))
            fun ready(record: VulkanRecord, id: String? = driver.id, environment: String = "device") =
                VulkanState(loaded = true, environment = environment, catalog = VulkanSettingsData(listOf(record), selectedId = id)).usable
            assertFalse(ready(driver, null))
            assertTrue(ready(driver))
            assertFalse(ready(driver.copy(probe = ProbeRecord())))
            assertFalse(ready(driver.copy(probe = driver.probe.copy(outcome = ProbeOutcome.FAILED))))
            assertFalse(ready(driver.copy(files = FileState.MISSING)))
            assertFalse(ready(driver.copy(operation = ComponentOperation.DELETING)))
            assertFalse(ready(driver, environment = "changed-device"))
        }
    }

    @Test fun downloadTasksHaveIndependentBusyState() {
        val launcher = LauncherUiState(settingsReady = true)
        val loading = VersionInstallUiState(settingsReady = true, task = VersionInstallTaskState.LoadingVersions)
        assertFalse(launcher.busy)
        assertTrue(loading.versionBusy)
        val installing = loading.copy(task = VersionInstallTaskState.Installing())
        assertTrue(installing.busy)
        assertFalse(launcher.busy)
    }

    @Test fun savedSelectionRequiresLocallyInstalledVersion() {
        val state = LauncherUiState(settingsReady = true, selectedInstanceId = "26.3")
        assertNull(state.launchVersionId)
        val installed = state.copy(versionDirectory = InstanceDirectorySnapshot(listOf(InstalledInstance("26.3", "26.3", java.nio.file.Path.of("26.3")))))
        assertEquals("26.3", installed.launchVersionId)
        assertNull(installed.copy(versionDirectory = InstanceDirectorySnapshot()).launchVersionId)
        assertNull(installed.copy(versionDirectory = InstanceDirectorySnapshot(listOf(InstalledInstance("26.3", "26.3", java.nio.file.Path.of("26.3"), configurationError = "缺少版本 JSON")))).launchVersionId)
    }

    @Test fun downloadSelectionNeverBecomesLaunchSelection() {
        val launcher = LauncherUiState(settingsReady = true, selectedInstanceId = "26.3",
            versionDirectory = InstanceDirectorySnapshot(listOf(InstalledInstance("26.3", "26.3", java.nio.file.Path.of("26.3")))))
        val downloads = VersionInstallUiState(settingsReady = true,
            installTarget = VersionManifest.VersionSummary(id = "26.4"))
        assertEquals("26.4", downloads.installTarget?.id)
        assertEquals("26.3", launcher.launchVersionId)
        assertNull(launcher.copy(versionDirectory = InstanceDirectorySnapshot()).launchVersionId)
    }
}
