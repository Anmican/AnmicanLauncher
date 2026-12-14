/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import android.app.Application
import android.content.res.Resources
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import org.anmican.launcher.version.VersionSettingsData
import org.anmican.launcher.version.initialGameLanguage
import java.io.File
import java.util.Locale

internal object Settings {
    private lateinit var dataStore: DataStore<SettingsData>
    val data: Flow<SettingsData> get() = dataStore.data

    fun initialize(application: Application) {
        check(!::dataStore.isInitialized)
        dataStore = createSettingsStore(application.filesDir.resolve("settings.json")) {
            Resources.getSystem().configuration.locales[0] ?: Locale.ENGLISH
        }
    }

    suspend fun updateData(transform: suspend (SettingsData) -> SettingsData): SettingsData =
        dataStore.updateData(transform)
}

internal fun createSettingsStore(
    file: File,
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    systemLocale: () -> Locale,
): DataStore<SettingsData> {
    // DataStore only persists a changed value. Start new files with an unset language
    // so the first read saves the system choice even if no other setting changes.
    val serializer = object : Serializer<SettingsData> by SettingsSerializer {
        override val defaultValue = SettingsData(version = VersionSettingsData(defaultGameLanguage = ""))
    }
    val initializeLanguage = object : DataMigration<SettingsData> {
        override suspend fun shouldMigrate(currentData: SettingsData) = !file.exists()

        override suspend fun migrate(currentData: SettingsData) = currentData.copy(
            version = currentData.version.copy(defaultGameLanguage = initialGameLanguage(systemLocale())),
        )

        override suspend fun cleanUp() = Unit
    }
    return DataStoreFactory.create(
        serializer = serializer,
        scope = scope,
        migrations = listOf(initializeLanguage),
        produceFile = { file },
    )
}
