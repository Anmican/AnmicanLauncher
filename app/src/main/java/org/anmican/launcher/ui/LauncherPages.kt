/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.annotation.DrawableRes
import org.anmican.launcher.R
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionRoute

internal enum class LauncherPages(
    val destination: Destination,
    val title: String,
    @DrawableRes val icon: Int,
) {
    HOME(HomeRoute.Overview, "首页", R.drawable.ic_play_arrow),
    VERSIONS(VersionRoute.Overview, "版本库", R.drawable.ic_layers),
    SETTINGS(SettingsRoute.Overview, "设置", R.drawable.ic_tune);

    companion object {
        fun forDestination(destination: Destination): LauncherPages =
            entries.first { it.destination == destination.primaryDestination }
    }
}
