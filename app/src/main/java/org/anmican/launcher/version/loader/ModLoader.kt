/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.launcher.version.metadata.VersionJson

@Serializable
data class LoaderBuild(val version: String, val stable: Boolean)

/** Loader selected by one instance. Providers remain stateless across instances. */
data class ModLoader(val provider: ModLoaderProvider, val version: String?) {
    val id get() = provider.id
    val displayName get() = provider.displayName
    val label get() = provider.displayText(version)
}

/** Each loader resolves its own profile and prepares loader-specific files. */
interface ModLoaderProvider {
    val id: String
    val configFileName: String get() = "$id.json"
    val displayName: String
    fun displayText(version: String?): String =
        if (version.isNullOrBlank()) displayName else "$displayName $version"

    fun matches(version: VersionJson): Boolean
    fun version(version: VersionJson): String?

    fun parseProfile(vanilla: JsonObject, bytes: ByteArray): JsonObject {
        val profile = VersionJson.parseRaw(bytes.decodeToString(throwOnInvalidSequence = true))
        val base = VersionJson.fromJsonObject(vanilla)
        val overlay = VersionJson.fromJsonObject(profile)
        if (base.id == null || overlay.inheritsFrom != base.id)
            throw InvalidInput(R.string.loader_version_mismatch)
        if (!matches(overlay)) throw InvalidInput(R.string.loader_file_name_mismatch)
        val merged = VersionJsonMerge.merge(vanilla, profile)
        val vanillaClient = (vanilla["downloads"] as? JsonObject)?.get("client")
        require((merged["downloads"] as? JsonObject)?.get("client") == vanillaClient) {
            appString(R.string.vanilla_client_override)
        }
        return merged
    }

    suspend fun builds(
        gameVersion: String,
        operation: DownloadSession,
        refresh: Boolean = false,
        onUpdate: (suspend (List<LoaderBuild>) -> Unit)? = null,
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
    val adapters: List<ModLoaderProvider> = listOf(Fabric, NeoForge)
    fun detect(version: VersionJson): ModLoaderProvider? = adapters.firstOrNull { it.matches(version) }
}
