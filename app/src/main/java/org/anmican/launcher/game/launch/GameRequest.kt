/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import org.anmican.launcher.game.GameSettingsData
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
internal data class GameRequest(
    val instanceId: String,
    val gameRoot: String,
    val playerName: String,
    val playerUuid: String,
    val components: RuntimeComponents,
    val gameSettings: GameSettingsData,
    val onlineSession: OnlineGameSession? = null,
    val versionsRoot: String = "$gameRoot/versions",
    val customJvmArgs: List<String> = emptyList(),
    val sessionId: String = "",
    val curtain: GameCurtainAppearance? = null,
) : Parcelable

@Parcelize
internal data class GameCurtainAppearance(
    val minecraftVersion: String?,
    val loaderName: String?,
    val loaderVersion: String?,
    val imageId: String?,
    val darkTheme: Boolean,
) : Parcelable

@Parcelize
internal data class RuntimeComponents(
    val jreId: String,
    val driverId: String,
    val vulkanDriverPath: String?,
    val nativePackageIds: List<String> = emptyList(),
) : Parcelable

@Parcelize
internal class OnlineGameSession(
    val accessToken: String,
    val xuid: String,
) : Parcelable
