/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.InstanceGameSettingsData
import org.anmican.launcher.utils.SidePadding

internal val GameSettingsData.sidePadding: SidePadding
    get() = sidePaddingPx?.let { SidePadding.Fixed(it.coerceAtLeast(0)) } ?: SidePadding.Auto

/** Effective game settings for a single instance. */
internal class GameSettings(instance: InstanceSettings) {
    val data: Flow<GameSettingsData> = combine(
        instance.data.map { it.game }.distinctUntilChanged(),
        Settings.data.map { it.game }.distinctUntilChanged(),
        ::resolve,
    ).distinctUntilChanged()

    companion object {
        fun resolve(overrides: InstanceGameSettingsData, defaults: GameSettingsData) = defaults.copy(
            memory = overrides.memory ?: defaults.memory,
            garbageCollector = overrides.garbageCollector ?: defaults.garbageCollector,
            preTouch = overrides.preTouch ?: defaults.preTouch,
        )
    }
}
