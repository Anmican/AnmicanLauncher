/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import kotlinx.serialization.Serializable
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.launcher.version.metadata.VersionJson

@Serializable
data class LoaderBuild(val version: String, val stable: Boolean)

/** Each loader resolves its own profile and prepares loader-specific files. */
interface ModLoader {
    val id: String
    val configFileName: String get() = "$id.json"
    val displayName: String
    fun matches(version: VersionJson): Boolean
    fun version(version: VersionJson): String?
    suspend fun builds(
        gameVersion: String,
        operation: DownloadSession,
        refresh: Boolean = false
    ): List<LoaderBuild>

    /** Both installation and repair may need loader-specific generated files. */
    suspend fun prepareFiles(files: VersionFiles, operation: DownloadSession) {}

    suspend fun verifyFiles(files: VersionFiles) {}

    suspend fun resolveProfile(
        gameVersion: String,
        loaderVersion: String,
        operation: DownloadSession
    ): ByteArray
}

object ModLoaders {
    val adapters: List<ModLoader> = listOf(Fabric, NeoForge)
    fun detect(version: VersionJson): ModLoader? = adapters.firstOrNull { it.matches(version) }
}
