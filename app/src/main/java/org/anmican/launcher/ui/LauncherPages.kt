/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.annotation.DrawableRes
import org.anmican.launcher.Messages
import org.anmican.launcher.R
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionRoute

internal enum class LauncherPages(
    val destination: Destination,
    private val titleProvider: () -> String,
    @DrawableRes val icon: Int,
) {
    HOME(HomeRoute.Overview, { Messages.home }, R.drawable.ic_play_arrow),
    VERSIONS(VersionRoute.Overview, { Messages.versions }, R.drawable.ic_layers),
    SETTINGS(SettingsRoute.Overview, { Messages.settings }, R.drawable.ic_tune);

    val title get() = titleProvider()

    companion object {
        fun forDestination(destination: Destination): LauncherPages =
            entries.first { it.destination == destination.primaryDestination }
    }
}
