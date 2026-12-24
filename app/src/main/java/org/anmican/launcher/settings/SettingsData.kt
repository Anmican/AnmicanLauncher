/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import kotlinx.serialization.Serializable
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.download.DownloadSettings
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.InstanceGameSettingsData
import org.anmican.launcher.version.VersionSettingsData

@Serializable
data class SettingsData(
    val account: AccountCatalog = AccountCatalog(),
    val download: DownloadSettings = DownloadSettings(),
    val version: VersionSettingsData = VersionSettingsData(),
    val game: GameSettingsData = GameSettingsData(),
)

@Serializable
data class InstanceSettingsData(
    val game: InstanceGameSettingsData = InstanceGameSettingsData(),
    val gameBridgeEnabled: Boolean = false,
    val touchPassthrough: Boolean = false,
    val autoCheckVanillaUpdates: Boolean = true,
    val jreId: String? = null,
    val vulkanId: String? = null,
    val landscapeImageId: String? = null,
)
