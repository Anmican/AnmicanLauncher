/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson

object Fabric : ModLoaderProvider {
    override val id = "fabric"
    override val displayName = "Fabric"
    private val endpoint = "https://meta.fabricmc.net/v2/versions/loader".toHttpUrl()
    override fun matches(version: VersionJson): Boolean = version.mainClass in setOf(
        "net.fabricmc.loader.impl.launch.knot.KnotClient",
        "net.fabricmc.loader.launch.knot.KnotClient"
    )

    override fun version(version: VersionJson): String? = if (!matches(version)) null else
        version.libraries.orEmpty().firstNotNullOfOrNull {
            it.name?.takeIf { name -> name.startsWith("net.fabricmc:fabric-loader:") }?.split(':')
                ?.getOrNull(2)
        }

    @Serializable
    private data class Entry(val loader: LoaderBuild)

    override suspend fun builds(
        gameVersion: String,
        operation: DownloadSession,
        refresh: Boolean,
        onUpdate: (suspend (List<LoaderBuild>) -> Unit)?,
    ): List<LoaderBuild> {
        val url = endpoint.newBuilder().addPathSegment(gameVersion).build().toString()
        val text = operation.metadata(
            url = url,
            refresh = refresh,
            validate = { bytes ->
                runCatching {
                    MinecraftJson.decodeFromString<List<Entry>>(bytes.decodeToString(throwOnInvalidSequence = true))
                    true
                }.getOrDefault(false)
            },
            onUpdate = onUpdate?.let { callback ->
                { updatedText ->
                    callback(MinecraftJson.decodeFromString<List<Entry>>(updatedText).map { it.loader })
                }
            },
        )
        return MinecraftJson.decodeFromString<List<Entry>>(text).map { it.loader }
    }

    override suspend fun resolveProfile(
        gameVersion: String,
        loaderVersion: String,
        operation: DownloadSession
    ): ByteArray {
        operation.onPhase(InstallPhase.LOADER_METADATA)
        val url = endpoint.newBuilder().addPathSegment(gameVersion).addPathSegment(loaderVersion)
            .addPathSegments("profile/json").build().toString()
        val bytes = operation.metadataBytes(url, refresh = false)
        val profile = VersionJson.parse(bytes.decodeToString(throwOnInvalidSequence = true))
        check(profile.inheritsFrom == gameVersion && matches(profile) && version(profile) == loaderVersion) {
            appString(R.string.fabric_version_mismatch)
        }
        (profile.libraries ?: throw InvalidState(R.string.fabric_profile_missing_dependencies)).forEach { it.artifact() }
        return bytes
    }
}
