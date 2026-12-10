package org.anmican.launcher.ui

import androidx.navigation3.runtime.NavBackStack
import kotlinx.serialization.json.Json
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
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
}
