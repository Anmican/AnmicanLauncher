/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

internal class InstanceSettings(private val store: DataStore<InstanceSettingsData>) {
    val data: Flow<InstanceSettingsData> get() = store.data

    suspend fun updateData(transform: suspend (InstanceSettingsData) -> InstanceSettingsData): InstanceSettingsData =
        store.updateData(transform)

    // One active store per canonical directory in each process.
    companion object {
        private const val DIRECTORY = ".anmican"
        private const val FILE_NAME = "settings.json"
        private const val README = """这里保存 Anmican 启动器的实例设置。
如果改用其他启动器，可以删除整个 .anmican 文件夹。

This folder stores instance settings for Anmican Launcher.
If you switch to another launcher, you can delete the entire .anmican folder.
"""

        internal fun prepareSettingsFile(directory: Path): Path {
            val folder = Files.createDirectories(directory.resolve(DIRECTORY))
            val readme = folder.resolve("README.txt")
            if (Files.notExists(readme)) {
                try {
                    Files.write(readme, README.toByteArray(), CREATE_NEW)
                } catch (_: FileAlreadyExistsException) {
                    // The other process created it first.
                }
            }
            return folder.resolve(FILE_NAME)
        }

        // Read the current file so a manually edited option applies to the next check.
        suspend fun autoCheckVanillaUpdates(directory: Path): Boolean = try {
            Files.newInputStream(directory.resolve(DIRECTORY).resolve(FILE_NAME)).use {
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
            return stores.getOrPut(path) {
                val file = prepareSettingsFile(path).toFile()
                val job = SupervisorJob()
                val store = MultiProcessDataStoreFactory.create(
                    serializer = InstanceSerializer,
                    scope = CoroutineScope(Dispatchers.IO + job),
                ) { file }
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
