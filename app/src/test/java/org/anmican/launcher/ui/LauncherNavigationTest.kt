package org.anmican.launcher.ui

import androidx.navigation3.runtime.NavBackStack
import kotlinx.serialization.json.Json
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.ModDetailSource
import org.anmican.launcher.ui.versions.VersionRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherNavigationTest {
    private val routeJson = Json { serializersModule = launcherRouteSerializers }

    @Test fun selectingPrimaryPageReplacesHistoryAndKeepsHomeRoot() {
        val backStack = NavBackStack<Destination>(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install)

        backStack.selectPrimaryPage(LauncherPages.SETTINGS)
        assertEquals(listOf(HomeRoute.Overview, SettingsRoute.Overview), backStack.toList())

        backStack.selectPrimaryPage(LauncherPages.HOME)
        assertEquals(listOf(HomeRoute.Overview), backStack.toList())

        backStack.back()
        assertEquals(listOf(HomeRoute.Overview), backStack.toList())
    }

    @Test fun openPageDeduplicatesTopAndBackPops() {
        val backStack = NavBackStack<Destination>(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install)

        backStack.openPage(SettingsRoute.Downloads)
        backStack.openPage(SettingsRoute.Downloads)
        assertEquals(
            listOf(HomeRoute.Overview, VersionRoute.Overview, VersionRoute.Install, SettingsRoute.Downloads),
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
            SettingsRoute.Downloads,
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
