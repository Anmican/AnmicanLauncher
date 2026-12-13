/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import org.anmican.launcher.R
import org.anmican.launcher.appString

internal class InstanceSettings(private val store: DataStore<InstanceSettingsData>) {
    val data: Flow<InstanceSettingsData> get() = store.data

    suspend fun updateData(transform: suspend (InstanceSettingsData) -> InstanceSettingsData): InstanceSettingsData =
        store.updateData(transform)

    // One active store per canonical directory in the launcher process.
    companion object {
        private const val FILE_NAME = ".anmican.json"

        // Read the current file so a manually edited option applies to the next check.
        suspend fun autoCheckVanillaUpdates(directory: Path): Boolean = try {
            Files.newInputStream(directory.resolve(FILE_NAME)).use {
                InstanceSerializer.readFrom(it).autoCheckVanillaUpdates
            }
        } catch (_: NoSuchFileException) {
            InstanceSerializer.defaultValue.autoCheckVanillaUpdates
        }

        private class Entry(val job: Job, val settings: InstanceSettings)
        private val stores = mutableMapOf<Path, Entry>()

        @Synchronized
        fun get(directory: Path): InstanceSettings {
            val path = directory.toRealPath()
            check(Files.isDirectory(path))
            check(!path.fileName.toString().equals(".anmican", ignoreCase = true)) {
                appString(R.string.instance_name_conflicts_with_configuration_file)
            }
            return stores.getOrPut(path) {
                val job = SupervisorJob()
                val store = DataStoreFactory.create(
                    serializer = InstanceSerializer,
                    scope = CoroutineScope(Dispatchers.IO + job),
                ) { path.resolve(FILE_NAME).toFile() }
                Entry(job, InstanceSettings(store))
            }.settings
        }

        @Synchronized
        fun close(directory: Path) {
            stores.remove(directory.toFile().canonicalFile.toPath())?.let {
                runBlocking { it.job.cancelAndJoin() }
            }
        }
    }
}
