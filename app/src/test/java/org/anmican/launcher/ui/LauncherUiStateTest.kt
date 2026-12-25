package org.anmican.launcher.ui

import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.appString
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.jre.JreItem
import org.anmican.launcher.components.jre.JreSource
import org.anmican.launcher.components.jre.JreState
import org.anmican.launcher.components.jre.launchReadiness
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.natives.InstalledLibraryRecord
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.components.vulkan.VulkanItem
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.VulkanState
import org.anmican.launcher.components.vulkan.launchReadiness
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionInstallUiState
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.InstanceLock
import org.anmican.launcher.version.instanceFixture
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherUiStateTest : StringResourceTest() {
    private val collectedVulkan = VulkanProbe.Caps(
        loaderApiVersion = (1 shl 22) or (1 shl 12),
        instanceExtensions = listOf("VK_KHR_surface"),
        devices = listOf(
            VulkanProbe.Device(
                name = "GPU",
                apiVersion = (1 shl 22) or (1 shl 12),
                driverId = 0,
                graphicsComputeQueue = true,
                extensions = emptyList(),
                features = emptyList(),
            ),
        ),
    )
    private val driver = VulkanItem(
        id = "bundled:turnip",
        name = "Turnip",
        source = VulkanSource.BUNDLED,
        assetPath = "libvulkan_freedreno.so",
        probeState = ProbeState.Ready(collectedVulkan.toPayload()),
    )
    private val jre = JreItem(
        id = "bundled:jre25",
        name = "Java 25",
        source = JreSource.BUNDLED,
        probeState = ProbeState.Ready(JvmProbeResult("25").toPayload()),
    )
    private val readyState = LauncherUiState(
        settingsReady = true,
        installedVersionsReady = true,
        selectedInstanceId = "26.3",
        versionDirectory = InstanceDirectorySnapshot(listOf(instanceFixture("26.3"))),
        gameSidePaddingPx = 0,
    )
    private val readyJava = JreState(items = listOf(jre), loaded = true, syncing = false)
    private val readyVulkan = VulkanState(items = listOf(driver), loaded = true, syncing = false)

    @Test fun initialInstanceSelectionWaitsForSettingsAndTheFirstScan() {
        val initial = LauncherUiState()
        assertFalse(initial.instanceSelectionReady)
        assertFalse(initial.copy(settingsReady = true).instanceSelectionReady)
        assertFalse(initial.copy(installedVersionsReady = true).instanceSelectionReady)
        assertTrue(initial.copy(settingsReady = true, installedVersionsReady = true).instanceSelectionReady)
        assertTrue(readyState.copy(scanningInstalled = true).instanceSelectionReady)
    }

    private fun gate(
        ui: LauncherUiState = readyState,
        instanceLocks: Map<String, InstanceLock> = emptyMap(),
        tasks: List<TaskSnapshot> = emptyList(),
        hasAccountCatalog: Boolean = true,
        accountName: String? = "Steve",
        accountOperation: AccountManager.Operation = AccountManager.Operation.Idle,
        java: ComponentReadiness = readyJava.launchReadiness(null),
        vulkan: ComponentReadiness = readyVulkan.launchReadiness(null),
        natives: ComponentReadiness = RuntimeNativePackages.launchReadiness(false, emptyList(), null),
    ) = evaluateLaunchGate(
        ui = ui,
        instanceLocks = instanceLocks,
        tasks = tasks,
        hasAccountCatalog = hasAccountCatalog,
        accountName = accountName,
        accountOperation = accountOperation,
        java = java,
        vulkan = vulkan,
        natives = natives,
    )

    @Test fun componentLaunchReadinessChecksPerInstanceJavaVulkanAndNativesCompatibility() {
        val req = InstanceLaunchRequirements(
            instanceId = "26.3",
            minJavaMajor = 25,
            minecraftVersion = MinecraftVersion(26, 3),
            nativeRequirements = VersionJson(
                libraries = listOf(VersionJson.Library(name = "org.lwjgl:lwjgl:3.3.3:natives-linux")),
            ).nativeRequirements,
        )
        val lwjgl = RuntimeNativePackages.InstalledLibrary(
            id = "a".repeat(64),
            directory = java.nio.file.Path.of("natives"),
            record = InstalledLibraryRecord(
                schemaVersion = NativePackageManifest.SCHEMA_VERSION,
                abi = NativePackageManifest.ABI,
                minAndroidApi = NativePackageManifest.MIN_API,
                name = "LWJGL",
                artifact = "org.lwjgl:lwjgl",
                filename = "liblwjgl.so",
                compatibleVersions = listOf("3.3.3"),
                size = 1L,
                sha256 = "a".repeat(64),
                installedAt = 1L,
            ),
        )
        val compatibleCaps = VulkanProbe.Caps(
            loaderApiVersion = (1 shl 22) or (1 shl 12),
            instanceExtensions = listOf("VK_KHR_surface", "VK_KHR_android_surface"),
            devices = listOf(
                VulkanProbe.Device(
                    name = "GPU",
                    apiVersion = (1 shl 22) or (2 shl 12),
                    driverId = 0,
                    graphicsComputeQueue = true,
                    extensions = listOf(
                        "VK_KHR_swapchain",
                        "VK_KHR_synchronization2",
                        "VK_EXT_vertex_attribute_divisor",
                        "VK_KHR_dynamic_rendering",
                        "VK_KHR_push_descriptor",
                    ),
                    features = listOf(
                        "multiDrawIndirect",
                        "drawIndirectFirstInstance",
                        "samplerAnisotropy",
                        "shaderDrawParameters",
                        "timelineSemaphore",
                        "hostQueryReset",
                        "synchronization2",
                        "vertexAttributeInstanceRateDivisor",
                        "dynamicRendering",
                    ),
                ),
            ),
        )
        val compatibleVulkan = VulkanState(
            items = listOf(
                VulkanItem(
                    id = "bundled:turnip",
                    name = "Good Turnip",
                    source = VulkanSource.BUNDLED,
                    assetPath = "libvulkan_freedreno.so",
                    probeState = ProbeState.Ready(compatibleCaps.toPayload()),
                ),
            ),
            loaded = true,
            syncing = false,
        )

        val readyJavaReadiness = readyJava.launchReadiness(req.minJavaMajor) as ComponentReadiness.Ready
        val readyVulkanReadiness = compatibleVulkan.launchReadiness(req.minecraftVersion) as ComponentReadiness.Ready
        val readyNativesReadiness = RuntimeNativePackages.launchReadiness(
            busy = false,
            installed = listOf(lwjgl),
            requirements = req.nativeRequirements,
        )
        assertEquals(appString(R.string.auto_selected_component, "Java 25"), readyJavaReadiness.summary)
        assertEquals(appString(R.string.auto_selected_component, "Good Turnip"), readyVulkanReadiness.summary)
        assertTrue(readyNativesReadiness is ComponentReadiness.Ready)

        // Manual override keeps exact label without "Auto" prefix.
        val pinnedJavaReadiness = readyJava.launchReadiness(req.minJavaMajor, preferredId = jre.id)
            as ComponentReadiness.Ready
        assertEquals("Java 25", pinnedJavaReadiness.summary)

        val javaTooLow = JreState(
            items = listOf(
                JreItem(
                    id = "java17",
                    name = "Java 17",
                    source = JreSource.IMPORTED,
                    version = "17.0.1",
                    majorVersion = 17,
                    probeState = ProbeState.Ready(JvmProbeResult("17").toPayload()),
                ),
            ),
            loaded = true,
            syncing = false,
        ).launchReadiness(req.minJavaMajor) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.jre_version_too_low, 25, 17), javaTooLow.summary)
        assertFalse(javaTooLow.isError)

        val badVulkan = readyVulkan.launchReadiness(req.minecraftVersion) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.driver_incompatible), badVulkan.summary)
        assertTrue(badVulkan.detail.orEmpty().contains("26.3"))
        assertFalse(badVulkan.isError)

        val pinnedBadVulkan = readyVulkan.launchReadiness(req.minecraftVersion, preferredId = driver.id)
            as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.driver_incompatible), pinnedBadVulkan.summary)
        assertTrue(pinnedBadVulkan.detail.orEmpty().contains("26.3"))
        assertFalse(pinnedBadVulkan.isError)

        val failedDriver = driver.copy(probeState = ProbeState.Failed("boom"))
        val unavailablePinnedVulkan = VulkanState(
            items = listOf(failedDriver),
            loaded = true,
            syncing = false,
        ).launchReadiness(req.minecraftVersion, preferredId = failedDriver.id) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.driver_unavailable), unavailablePinnedVulkan.summary)
        assertEquals("boom", unavailablePinnedVulkan.detail)

        val noUsableVulkan = VulkanState(
            items = listOf(failedDriver),
            loaded = true,
            syncing = false,
        ).launchReadiness(req.minecraftVersion) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.no_usable_driver), noUsableVulkan.summary)
        assertEquals(appString(R.string.select_a_verified_vulkan_driver), noUsableVulkan.detail)

        val missingNatives = RuntimeNativePackages.launchReadiness(
            busy = false,
            installed = emptyList(),
            requirements = req.nativeRequirements,
        ) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.missing_native_libraries_count, 1), missingNatives.summary)
        assertEquals("org.lwjgl:lwjgl:3.3.3", missingNatives.detail)
        assertFalse(missingNatives.isError)

        val configFailed = RuntimeNativePackages.launchReadiness(
            busy = false,
            installed = emptyList(),
            requirements = null,
            requirementsError = "bad json",
        ) as ComponentReadiness.Unavailable
        assertTrue(configFailed.isError)
        assertEquals("bad json", configFailed.detail)

        val probingJre = readyJava.copy(probingId = jre.id, progress = "检测中")
            .launchReadiness(req.minJavaMajor) as ComponentReadiness.Busy
        assertEquals(appString(R.string.blocker_jre_probing), probingJre.summary)
        assertEquals("检测中", probingJre.detail)
    }

    @Test fun launchGateAllowsReadyStateAndCollectsAllSimultaneousBlockers() {
        val ready = gate()
        assertTrue(ready.canLaunch)
        assertEquals("26.3", ready.targetInstanceId)
        assertTrue(ready.blockers.isEmpty())
        assertEquals(5, ready.items.size)
        assertTrue(ready.items.all { it.ready })

        val unrelatedLocked = gate(
            instanceLocks = mapOf("1.21.4" to InstanceLock("1.21.4", R.string.instance_lock_installing)),
        )
        assertTrue(unrelatedLocked.canLaunch)

        val taskId = TaskId(7L)
        val multi = gate(
            instanceLocks = mapOf(
                "26.3" to InstanceLock("26.3", R.string.instance_lock_repairing, taskId),
            ),
            tasks = listOf(
                TaskSnapshot(
                    id = taskId,
                    title = "Repair",
                    state = TaskState.Paused("等待 Wi-Fi"),
                    createdAt = 1L,
                    cancellable = true,
                ),
            ),
            accountName = "Steve",
            java = readyJava.copy(probingId = jre.id, progress = "检测中").launchReadiness(null),
            vulkan = readyVulkan.copy(loaded = false, syncing = false, error = "disk error")
                .launchReadiness(null),
            natives = RuntimeNativePackages.launchReadiness(busy = true, installed = emptyList(), requirements = null),
        )
        assertFalse(multi.canLaunch)
        assertEquals(5, multi.items.size)
        assertEquals(4, multi.blockers.size)

        val instanceBlocker = multi.blockers[0]
        assertEquals(appString(R.string.instance_lock_repairing), instanceBlocker.status.summary)
        assertEquals("等待 Wi-Fi", instanceBlocker.status.detail)
        assertEquals(LaunchFixAction.OpenTasks, instanceBlocker.action)

        val jreBlocker = multi.blockers[1]
        assertTrue(jreBlocker.status is LaunchCheckStatus.Busy)
        assertEquals(appString(R.string.blocker_jre_probing), jreBlocker.status.summary)
        assertEquals("检测中", jreBlocker.status.detail)
        assertEquals(LaunchFixAction.Navigate(SettingsRoute.Java), jreBlocker.action)

        val vulkanBlocker = multi.blockers[2]
        val vulkanStatus = vulkanBlocker.status as LaunchCheckStatus.Blocked
        assertTrue(vulkanStatus.isError)
        assertEquals(appString(R.string.blocker_vulkan_init_failed), vulkanStatus.summary)
        assertEquals("disk error", vulkanStatus.detail)
        assertEquals(LaunchFixAction.Navigate(SettingsRoute.Vulkan), vulkanBlocker.action)

        val nativesBlocker = multi.blockers[3]
        assertTrue(nativesBlocker.status is LaunchCheckStatus.Busy)
        assertEquals(LaunchFixAction.Navigate(SettingsRoute.Natives), nativesBlocker.action)

        assertFalse(multi.orderedItems.first().ready)
        assertTrue(multi.orderedItems.last().ready)
        assertEquals(appString(R.string.accounts), multi.orderedItems.last().title)
    }

    @Test fun launchGateHandlesInitializationAndActiveLaunchProgress() {
        val jreInitFailed = gate(
            java = JreState(loaded = false, syncing = false, error = "corrupt catalog")
                .launchReadiness(null),
        )
        assertFalse(jreInitFailed.canLaunch)
        val primaryJre = jreInitFailed.primaryBlocker?.status as LaunchCheckStatus.Blocked
        assertTrue(primaryJre.isError)
        assertEquals("corrupt catalog", primaryJre.detail)

        val vulkanInitializing = gate(
            vulkan = VulkanState(loaded = false, syncing = true, progress = "Loading")
                .launchReadiness(null),
        )
        assertFalse(vulkanInitializing.canLaunch)
        assertTrue(vulkanInitializing.primaryBlocker?.status is LaunchCheckStatus.Busy)
        assertEquals(
            appString(R.string.blocker_vulkan_initializing),
            vulkanInitializing.primaryBlocker?.status?.summary,
        )

        val launching = readyState.copy(
            runState = LauncherRunState.Preparing("26.3", R.string.checking_environment),
        )
        val launchingGate = gate(ui = launching)
        assertFalse(launchingGate.canLaunch)
        assertEquals(appString(R.string.launching), launchingGate.primaryBlocker?.status?.summary)
        assertTrue(launching.busy)

        val running = readyState.copy(runState = LauncherRunState.Running("26.3"))
        val runningGate = gate(ui = running)
        assertFalse(runningGate.canLaunch)
        assertEquals(appString(R.string.game_running), runningGate.primaryBlocker?.status?.summary)
        assertTrue(running.busy)

        val missingPinnedJreGate = evaluateLaunchGate(
            ui = readyState,
            instanceLocks = emptyMap(),
            tasks = emptyList(),
            hasAccountCatalog = true,
            accountName = "Steve",
            accountOperation = AccountManager.Operation.Idle,
            java = readyJava.launchReadiness(null, preferredId = "deleted-jre"),
            vulkan = readyVulkan.launchReadiness(null),
            natives = RuntimeNativePackages.launchReadiness(false, emptyList(), null),
            javaDestination = VersionRoute.LaunchSettings("26.3"),
            javaFixLabel = appString(R.string.change_instance_settings),
        )
        assertFalse(missingPinnedJreGate.canLaunch)
        val missingPinBlocker = missingPinnedJreGate.primaryBlocker!!
        assertEquals(appString(R.string.pinned_jre_missing), missingPinBlocker.status.summary)
        assertEquals(LaunchFixAction.Navigate(VersionRoute.LaunchSettings("26.3")), missingPinBlocker.action)
        assertEquals(appString(R.string.change_instance_settings), missingPinBlocker.actionLabel)

        assertTrue(readyJava.copy(items = emptyList()).launchReadiness(null) is ComponentReadiness.Unavailable)
        assertTrue(
            readyJava.copy(items = listOf(jre.copy(probeState = ProbeState.Pending)))
                .launchReadiness(null) is ComponentReadiness.Busy,
        )
        assertTrue(
            readyJava.copy(items = listOf(jre.copy(probeState = ProbeState.Failed("boom"))))
                .launchReadiness(null) is ComponentReadiness.Unavailable,
        )
        assertFalse(readyJava.copy(operating = true).idle)
        assertFalse(readyVulkan.copy(loaded = false).idle)
        assertFalse(JreState().idle)
    }

    @Test fun driverReadinessReflectsProbeStateForEverySource() {
        for (source in VulkanSource.entries) {
            val item = VulkanItem(
                id = "driver",
                name = "Vulkan",
                source = source,
                assetPath = "libvulkan_freedreno.so".takeIf { source == VulkanSource.BUNDLED },
                sha256 = "a".repeat(64).takeIf { source == VulkanSource.IMPORTED },
                probeState = ProbeState.Ready(collectedVulkan.toPayload()),
            )
            fun readiness(target: VulkanItem) =
                VulkanState(items = listOf(target), loaded = true, syncing = false).launchReadiness(null)

            assertTrue(readiness(item) is ComponentReadiness.Ready)
            assertTrue(readiness(item.copy(probeState = ProbeState.Pending)) is ComponentReadiness.Busy)
            assertTrue(readiness(item.copy(probeState = ProbeState.Failed("err"))) is ComponentReadiness.Unavailable)
            assertTrue(readiness(item.copy(probeState = ProbeState.Missing("gone"))) is ComponentReadiness.Unavailable)
        }
    }

    @Test fun downloadTasksHaveIndependentBusyState() {
        val launcher = LauncherUiState(settingsReady = true)
        val loading = VersionInstallUiState(settingsReady = true, loadingVersions = true)
        assertFalse(launcher.busy)
        assertTrue(loading.versionBusy)
        val installing = VersionInstallUiState(settingsReady = true, installerBusy = true)
        assertTrue(installing.busy)
        assertFalse(launcher.busy)
    }

    @Test fun savedSelectionRequiresLocallyInstalledVersion() {
        val state = LauncherUiState(settingsReady = true, selectedInstanceId = "26.3")
        assertNull(state.launchVersionId)
        val installed = state.copy(versionDirectory = InstanceDirectorySnapshot(listOf(instanceFixture("26.3"))))
        assertEquals("26.3", installed.launchVersionId)
        assertNull(installed.copy(versionDirectory = InstanceDirectorySnapshot()).launchVersionId)
        assertNull(installed.copy(versionDirectory = InstanceDirectorySnapshot(listOf(instanceFixture("26.3", false)))).launchVersionId)
    }

    @Test fun downloadSelectionNeverBecomesLaunchSelection() {
        val launcher = LauncherUiState(
            settingsReady = true,
            selectedInstanceId = "26.3",
            versionDirectory = InstanceDirectorySnapshot(listOf(instanceFixture("26.3"))),
        )
        val downloads = VersionInstallUiState(
            settingsReady = true,
            installTarget = VersionManifest.VersionSummary(id = "26.4"),
        )
        assertEquals("26.4", downloads.installTarget?.id)
        assertEquals("26.3", launcher.launchVersionId)
        assertNull(launcher.copy(versionDirectory = InstanceDirectorySnapshot()).launchVersionId)
    }
}
