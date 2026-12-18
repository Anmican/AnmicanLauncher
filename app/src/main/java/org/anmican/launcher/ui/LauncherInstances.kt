/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.net.Uri
import android.os.Environment
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.LandscapeImages
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot

internal class LauncherInstances(private val app: Application) {
    private suspend fun manager() =
        GameDirectory.resolve(app, Settings.data.first().version.gameDirectory).manager()

    suspend fun scan(directory: String?) = withContext(Dispatchers.IO) {
        if (directory.isNullOrBlank() || Environment.isExternalStorageManager())
            GameDirectory.resolve(app, directory).manager().scan()
        else InstanceDirectorySnapshot()
    }

    suspend fun setAutoCheck(instance: InstalledInstance, enabled: Boolean) = withContext(Dispatchers.IO) {
        InstanceSettings.get(currentDirectory(instance)).updateData { it.copy(autoCheckVanillaUpdates = enabled) }
    }

    suspend fun setLandscape(instance: InstalledInstance, uri: Uri?) = withContext(Dispatchers.IO) {
        LandscapeImages.update(app, currentDirectory(instance), uri)
    }

    private suspend fun currentDirectory(instance: InstalledInstance): Path {
        val directory = manager().instanceDir(instance.id).toAbsolutePath().normalize()
        check(directory == instance.directory) { app.getString(R.string.reopen_instance_management) }
        return directory
    }

    suspend fun rename(old: String, name: String) = withContext(Dispatchers.IO) {
        manager().rename(old, name)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val manager = manager()
        val directory = manager.instanceDir(id).toAbsolutePath().normalize()
        val imageId = if (Files.isDirectory(directory)) {
            try {
                InstanceSettings.get(directory).data.first().landscapeImageId
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        manager.delete(id)
        LandscapeImages.removeForDeletedInstance(app, directory, imageId)
    }
}
