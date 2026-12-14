/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.metadata.VersionManifest

/** This menu has its own state and lifetime; it never holds another menu's ViewModel. */
class VersionInstallViewModel(app: Application) : AndroidViewModel(app) {
    private val downloads = VersionInstallRepository.get(app)
    val tasks = downloads.taskHistory
    fun repair(name: String, directory: java.nio.file.Path) = downloads.repair(name, directory)
    val state = downloads.state
    internal fun reopenModal(id: TaskId) = downloads.reopenModal(id)
    fun refreshVersions() = downloads.refreshVersions()
    fun selectInstallTarget(version: VersionManifest.VersionSummary) =
        downloads.selectInstallTarget(version)

    fun selectLoader(loader: org.anmican.launcher.version.loader.ModLoader?) =
        downloads.selectLoader(loader)

    fun selectLoaderBuild(build: LoaderBuild) = downloads.selectLoaderBuild(build)
    fun refreshLoader() = downloads.refreshLoader()
    fun prepareInstallForm() = downloads.prepareInstallForm()
    fun setInstanceName(name: String) = downloads.setInstanceName(name)
    fun install() = downloads.install()
    fun cancelInstall() = downloads.cancelInstall()
    internal fun canContinueOnMetered(id: TaskId) = downloads.canContinueOnMetered(id)
    internal fun continueOnMetered(id: TaskId) = downloads.continueOnMetered(id)
    fun continueActiveOnMetered() = downloads.continueActiveOnMetered()
    fun clearLog() = downloads.clearLog()
}
