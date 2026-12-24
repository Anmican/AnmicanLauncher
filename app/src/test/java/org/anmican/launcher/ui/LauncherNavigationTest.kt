package org.anmican.launcher.ui

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import kotlinx.serialization.json.Json
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.ModDetailSource
import org.anmican.launcher.ui.versions.VersionRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNavigationTest {
    private val routeJson = Json { serializersModule = launcherRouteSerializers }

    @Test fun openingInstallPreparesOnceAndBackDismissesTasksFirst() {
        val stack = NavBackStack<Destination>(HomeRoute.Overview)
        var prepared = 0
        val navigator = LauncherNavigator(stack, mutableStateOf(false)) { prepared++ }
        navigator.open(VersionRoute.Install)
        navigator.open(VersionRoute.Install)
        assertEquals(1, prepared)
        navigator.openTasks(TaskId(7))
        assertEquals(true, navigator.showTasks)
        assertEquals(TaskId(7), navigator.selectedTaskId)
        navigator.back()
        assertEquals(true, navigator.showTasks)
        assertEquals(null, navigator.selectedTaskId)
        navigator.back()
        assertEquals(false, navigator.showTasks)
        assertEquals(VersionRoute.Install, stack.last())
        navigator.back()
        assertEquals(HomeRoute.Overview, stack.last())
    }

    @Test fun closingTasksClearsSelectionAndReopeningStartsCollapsed() {
        val stack = NavBackStack<Destination>(HomeRoute.Overview)
        val navigator = LauncherNavigator(stack, mutableStateOf(false)) {}
        navigator.openTasks(TaskId(3))
        assertEquals(TaskId(3), navigator.selectedTaskId)
        navigator.closeTasks()
        assertEquals(false, navigator.showTasks)
        assertEquals(null, navigator.selectedTaskId)
        navigator.openTasks()
        assertEquals(true, navigator.showTasks)
        assertEquals(null, navigator.selectedTaskId)
    }

    @Test fun dismissForTaskPopsChildAndResetsFlagOnSubsequentNavigation() {
        val stack = NavBackStack<Destination>(HomeRoute.Overview)
        val navigator = LauncherNavigator(stack, mutableStateOf(false)) {}

        navigator.dismissForTask()
        assertEquals(HomeRoute.Overview, stack.last())
        assertFalse(navigator.isTaskDismissPop)

        navigator.open(VersionRoute.Install)
        navigator.dismissForTask()
        assertEquals(HomeRoute.Overview, stack.last())
        assertTrue(navigator.isTaskDismissPop)

        navigator.clearTaskDismissPop()
        assertFalse(navigator.isTaskDismissPop)

        navigator.open(VersionRoute.Install)
        navigator.dismissForTask()
        assertTrue(navigator.isTaskDismissPop)
        navigator.open(VersionRoute.Overview)
        assertFalse(navigator.isTaskDismissPop)

        navigator.open(VersionRoute.Install)
        navigator.dismissForTask()
        assertTrue(navigator.isTaskDismissPop)
        navigator.back()
        assertFalse(navigator.isTaskDismissPop)

        navigator.open(VersionRoute.Install)
        navigator.dismissForTask()
        assertTrue(navigator.isTaskDismissPop)
        navigator.selectPrimaryPage(LauncherPages.VERSIONS)
        assertFalse(navigator.isTaskDismissPop)
    }

    @Test fun delayedDeleteOnlyClosesTheMatchingPage() {
        val manage = VersionRoute.Manage("World")
        val stack = NavBackStack<Destination>(HomeRoute.Overview, manage)
        val navigator = LauncherNavigator(stack, mutableStateOf(false)) {}
        navigator.open(SettingsRoute.GameDefaults)
        navigator.popIfCurrent(manage)
        assertEquals(SettingsRoute.GameDefaults, stack.last())
        navigator.back()
        navigator.popIfCurrent(manage)
        assertEquals(HomeRoute.Overview, stack.last())
    }

    @Test fun switchingSectionsPreservesHistoryAndHomeStillReturnsToRoot() {
        val backStack = NavBackStack<Destination>(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install)

        backStack.selectPrimaryPage(LauncherPages.SETTINGS)
        backStack.selectPrimaryPage(LauncherPages.SETTINGS)
        backStack.back()
        assertEquals(VersionRoute.Install, backStack.last())
        backStack.selectPrimaryPage(LauncherPages.VERSIONS)
        assertEquals(listOf(HomeRoute.Overview, VersionRoute.Overview), backStack.toList())

        backStack.selectPrimaryPage(LauncherPages.HOME)
        assertEquals(listOf(HomeRoute.Overview), backStack.toList())

        backStack.back()
        assertEquals(listOf(HomeRoute.Overview), backStack.toList())
    }

    @Test fun settingsReturnsToModrinthDetailAndThenToDownloads() {
        val downloads = VersionRoute.ModDownloads("World")
        val detail = VersionRoute.ModDetail("World", ModDetailSource.Online("AANobbMI"))
        val stack = NavBackStack<Destination>(
            HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Manage("World"),
            VersionRoute.Mods("World"), downloads, detail,
        )
        stack.selectPrimaryPage(LauncherPages.SETTINGS)
        assertEquals(SettingsRoute.Overview, stack.last())
        stack.back()
        assertEquals(detail, stack.last())
        stack.back()
        assertEquals(downloads, stack.last())
    }

    @Test fun reopeningSettingsFromADetailKeepsTheCallerWithoutDuplicatingSettings() {
        val detail = VersionRoute.ModDetail("World", ModDetailSource.Online("AANobbMI"))
        val stack = NavBackStack<Destination>(
            HomeRoute.Overview, SettingsRoute.Overview, VersionRoute.Overview, detail,
        )
        stack.selectPrimaryPage(LauncherPages.SETTINGS)
        assertEquals(1, stack.count { it == SettingsRoute.Overview })
        stack.back()
        assertEquals(detail, stack.last())
    }

    @Test fun openPageDeduplicatesTopAndBackPops() {
        val backStack = NavBackStack<Destination>(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install)

        backStack.openPage(SettingsRoute.GameDefaults)
        backStack.openPage(SettingsRoute.GameDefaults)
        assertEquals(
            listOf(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install, SettingsRoute.GameDefaults),
            backStack.toList(),
        )

        backStack.back()
        assertEquals(VersionRoute.Install, backStack.last())
    }

    @Test fun backStackSurvivesSerialization() {
        val backStack = NavBackStack<Destination>(
            HomeRoute.Overview,
            HomeRoute.Accounts,
            VersionRoute.Manage("Fabric 1.21"),
            SettingsRoute.GameDefaults,
        )

        val restored = routeJson.decodeFromString<NavBackStack<Destination>>(routeJson.encodeToString(backStack))
        assertEquals(backStack.toList(), restored.toList())
    }

    @Test fun modDetailsRestoreAndReturnToTheirOriginatingList() {
        val instanceId = "Fabric 1.21"
        val localList = VersionRoute.Mods(instanceId)
        val onlineList = VersionRoute.ModDownloads(instanceId)
        val localDetail = VersionRoute.ModDetail(instanceId, ModDetailSource.Local("sodium.jar.disabled"))
        val onlineDetail = VersionRoute.ModDetail(instanceId, ModDetailSource.Online("AANobbMI"))
        val paths = listOf(
            listOf(VersionRoute.Manage(instanceId), onlineDetail),
            listOf(localList, localDetail),
            listOf(localList, onlineList, onlineDetail),
        )

        for (path in paths) {
            val backStack = NavBackStack<Destination>(HomeRoute.Overview)
            path.forEach(backStack::openPage)
            val restored = routeJson.decodeFromString<NavBackStack<Destination>>(routeJson.encodeToString(backStack))
            assertEquals(path.last(), restored.last())
            restored.back()
            assertEquals(path[path.lastIndex - 1], restored.last())
        }
    }
}
