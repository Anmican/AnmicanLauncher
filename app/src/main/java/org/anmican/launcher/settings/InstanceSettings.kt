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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class InstanceSettings private constructor(
    private val directory: Path?,
    private var store: DataStore<InstanceSettingsData>?,
) {
    constructor(directory: Path) : this(directory, null)
    internal constructor(store: DataStore<InstanceSettingsData>) : this(null, store)

    private val gate = Mutex()
    private var job: Job? = null
    private var closed = false

    private suspend fun open(): DataStore<InstanceSettingsData> {
        check(!closed) { "Instance has been closed" }
        return store ?: withContext(Dispatchers.IO) {
            val path = checkNotNull(directory)
            check(Files.isDirectory(path)) { "Missing instance directory: $path" }
            val file = prepareSettingsFile(path).toFile()
            val owner = SupervisorJob()
            job = owner
            MultiProcessDataStoreFactory.create(
                serializer = InstanceSerializer,
                scope = CoroutineScope(Dispatchers.IO + owner),
            ) { file }.also { store = it }
        }
    }

    val data: Flow<InstanceSettingsData> = flow {
        emitAll(gate.withLock { open() }.data)
    }

    suspend fun updateData(transform: suspend (InstanceSettingsData) -> InstanceSettingsData): InstanceSettingsData =
        gate.withLock { open().updateData(transform) }

    // Serialize the entire cover commit (including cache and file cleanup) with disposal.
    internal suspend fun <T> commitCover(action: suspend (DataStore<InstanceSettingsData>) -> T): T =
        gate.withLock { action(open()) }

    internal suspend fun close(): Unit = withContext(NonCancellable) {
        gate.withLock {
            closed = true
            job?.cancelAndJoin()
            job = null
            store = null
        }
    }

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
    }
}
