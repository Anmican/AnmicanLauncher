package org.anmican.launcher.ui

import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.*
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.JreState
import org.anmican.launcher.components.jre.launchReadiness
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.natives.InstalledLibraryRecord
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanRecord
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.components.vulkan.VulkanState
import org.anmican.launcher.components.vulkan.collectedVulkan
import org.anmican.launcher.components.vulkan.launchReadiness
import org.anmican.launcher.components.vulkan.toPayload
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionInstallUiState
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.InstanceLock
import org.anmican.launcher.version.VersionInstallTaskState
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.vulkan.VulkanProbe
import org.junit.Assert.*
import org.junit.Test

class LauncherUiStateTest : StringResourceTest() {
    private val driver = ComponentRecord("driver", "Turnip", VulkanDetails(VulkanSource.BUNDLED),
        probe = ProbeRecord("device", collectedVulkan.toPayload()))
    private val jre = ComponentRecord("java25", "Java 25", JreDetails(),
        probe = ProbeRecord("device", JvmProbeResult("25").toPayload()))
    private val readyState = LauncherUiState(
        settingsReady = true,
        installedVersionsReady = true,
        selectedInstanceId = "26.3",
        versionDirectory = InstanceDirectorySnapshot(listOf(InstalledInstance("26.3", "26.3", java.nio.file.Path.of("26.3")))),
        gameSidePaddingPx = 0,
    )
    private val readyJava = JreState(loaded = true, initializing = false, environment = "device",
        catalog = JreSettingsData(listOf(jre)))
    private val readyVulkan = VulkanState(loaded = true, initializing = false, environment = "device",
        catalog = VulkanSettingsData(listOf(driver)))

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
        storageAccess: Boolean = true,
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
        storageAccess = storageAccess,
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
                )
            ),
        )
        val compatibleVulkan = VulkanState(
            loaded = true,
            initializing = false,
            environment = "device",
            catalog = VulkanSettingsData(
                listOf(
                    ComponentRecord(
                        "good-driver",
                        "Good Turnip",
                        VulkanDetails(VulkanSource.BUNDLED),
                        probe = ProbeRecord("device", compatibleCaps.toPayload()),
                    )
                ),
            ),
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
            loaded = true,
            initializing = false,
            environment = "device",
            catalog = JreSettingsData(
                listOf(
                    ComponentRecord(
                        "java17",
                        "Java 17",
                        JreDetails("17.0.1", 17),
                        probe = ProbeRecord("device", JvmProbeResult("17").toPayload()),
                    )
                ),
            ),
        ).launchReadiness(req.minJavaMajor) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.jre_version_too_low, 25, 17), javaTooLow.summary)
        assertFalse(javaTooLow.isError)

        val badVulkan = readyVulkan.launchReadiness(req.minecraftVersion) as ComponentReadiness.Unavailable
        assertEquals(appString(R.string.check_driver), badVulkan.summary)
        assertTrue(badVulkan.detail.orEmpty().contains("26.3"))
        assertFalse(badVulkan.isError)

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

        val probingJre = readyJava.copy(operating = true, probeId = jre.id, progress = "检测中")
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

        // Unrelated instance lock must not block launching the selected instance.
        val unrelatedLocked = gate(
            instanceLocks = mapOf("1.21.4" to InstanceLock("1.21.4", R.string.instance_lock_installing)),
        )
        assertTrue(unrelatedLocked.canLaunch)

        // Multiple blockers from distinct sources are all surfaced without short-circuiting,
        // and orderedItems places blockers before ready items.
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
                )
            ),
            accountName = "Steve",
            java = readyJava.copy(operating = true, probeId = jre.id, progress = "检测中").launchReadiness(null),
            vulkan = readyVulkan.copy(loaded = false, initializing = false, initializationProblem = "disk error")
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

        // Blockers come before the ready Account card in orderedItems.
        assertFalse(multi.orderedItems.first().ready)
        assertTrue(multi.orderedItems.last().ready)
        assertEquals(appString(R.string.accounts), multi.orderedItems.last().title)
    }

    @Test fun launchGateHandlesInitializationAndActiveLaunchProgress() {
        val jreInitFailed = gate(
            java = JreState(loaded = false, initializing = false, initializationProblem = "corrupt catalog")
                .launchReadiness(null),
        )
        assertFalse(jreInitFailed.canLaunch)
        val primaryJre = jreInitFailed.primaryBlocker?.status as LaunchCheckStatus.Blocked
        assertTrue(primaryJre.isError)
        assertEquals("corrupt catalog", primaryJre.detail)

        val vulkanInitializing = gate(
            vulkan = VulkanState(loaded = false, initializing = true, progress = "Loading")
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

        // Deleted manual pin routes its fix button directly to instance launch settings.
        val missingPinnedJreGate = evaluateLaunchGate(
            ui = readyState,
            storageAccess = true,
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

        assertTrue(readyJava.copy(catalog = readyJava.catalog.copy(records = emptyList())).launchReadiness(null) is ComponentReadiness.Unavailable)
        assertTrue(readyJava.copy(environment = "changed-device").launchReadiness(null) is ComponentReadiness.Unavailable)
        assertFalse(readyJava.copy(operating = true).idle)
        assertFalse(readyVulkan.copy(loaded = false).idle)
        assertFalse(JreState().idle)
        val invalid = jre.copy(probe = null)
        assertTrue(readyJava.copy(catalog = readyJava.catalog.copy(records = listOf(invalid))).launchReadiness(null) is ComponentReadiness.Unavailable)
    }

    @Test fun driverReadinessDependsOnProbeAndLifecycleForEverySource() {
        for (source in VulkanSource.entries) {
            val digest = "a".repeat(64).takeUnless { source == VulkanSource.SYSTEM }
            val driver = ComponentRecord("driver", "Vulkan", VulkanDetails(source), sha256 = digest,
                probe = ProbeRecord("device", collectedVulkan.toPayload()))
            fun ready(record: VulkanRecord, environment: String = "device") =
                VulkanState(
                    loaded = true,
                    initializing = false,
                    environment = environment,
                    catalog = VulkanSettingsData(listOf(record)),
                ).launchReadiness(null) is ComponentReadiness.Ready
            assertTrue(ready(driver))
            assertFalse(ready(driver.copy(probe = null)))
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
