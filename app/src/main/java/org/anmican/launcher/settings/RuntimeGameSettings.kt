/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import kotlinx.coroutines.flow.Flow
import org.anmican.launcher.game.RuntimeGameSettingsData

internal object RuntimeGameSettings {
    private lateinit var dataStore: DataStore<RuntimeGameSettingsData>
    val data: Flow<RuntimeGameSettingsData> get() = dataStore.data

    fun initialize(application: Application) {
        check(!::dataStore.isInitialized)
        val file = application.filesDir.resolve("game-runtime-settings.json")
        dataStore = MultiProcessDataStoreFactory.create(
            serializer = RuntimeGameSettingsSerializer,
            produceFile = { file },
        )
    }

    suspend fun updateData(transform: (RuntimeGameSettingsData) -> RuntimeGameSettingsData): RuntimeGameSettingsData =
        dataStore.updateData(transform)
}

internal val RuntimeGameSettingsSerializer =
    JsonSettingsSerializer(RuntimeGameSettingsData(), RuntimeGameSettingsData.serializer())
