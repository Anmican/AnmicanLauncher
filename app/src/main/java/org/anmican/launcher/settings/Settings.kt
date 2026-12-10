/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import kotlinx.coroutines.flow.Flow

internal object Settings {
    private lateinit var dataStore: DataStore<SettingsData>
    val data: Flow<SettingsData> get() = dataStore.data

    fun initialize(application: Application) {
        check(!::dataStore.isInitialized)
        val file = application.filesDir.resolve("settings.json")
        dataStore = DataStoreFactory.create(
            serializer = SettingsSerializer,
            produceFile = { file },
        )
    }

    suspend fun updateData(transform: suspend (SettingsData) -> SettingsData): SettingsData =
        dataStore.updateData(transform)
}
