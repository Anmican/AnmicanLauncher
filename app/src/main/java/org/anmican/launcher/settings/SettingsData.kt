/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import kotlinx.serialization.Serializable
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.download.DownloadSource
import org.anmican.launcher.download.DownloadSources
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.InstanceGameSettingsData
import org.anmican.launcher.version.VersionSettingsData

@Serializable
data class SettingsData(
    val account: AccountCatalog = AccountCatalog(),
    val download: DownloadSources = DownloadSources(
        game = DownloadSource.DEFAULT,
        fabric = DownloadSource.DEFAULT,
        neoForge = DownloadSource.BMCLAPI,
    ),
    val version: VersionSettingsData = VersionSettingsData(),
    val jre: JreSettingsData = JreSettingsData(),
    val vulkan: VulkanSettingsData = VulkanSettingsData(),
    val game: GameSettingsData = GameSettingsData(),
)

@Serializable
data class InstanceSettingsData(
    val game: InstanceGameSettingsData = InstanceGameSettingsData(),
    val autoCheckVanillaUpdates: Boolean = true,
)
