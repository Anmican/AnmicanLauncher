/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.settings.InstanceSettings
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
        val directory = manager().instanceDir(instance.id).toAbsolutePath().normalize()
        check(directory == instance.directory) { app.getString(R.string.reopen_instance_management) }
        InstanceSettings.get(directory).updateData { it.copy(autoCheckVanillaUpdates = enabled) }
    }

    suspend fun rename(old: String, name: String) = withContext(Dispatchers.IO) {
        manager().rename(old, name)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        manager().delete(id)
    }
}
