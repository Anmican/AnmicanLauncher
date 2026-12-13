/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.VersionFiles
import org.anmican.launcher.version.metadata.VersionJson

@Serializable
data class LoaderBuild(val version: String, val stable: Boolean)

/** File resolution still consumes the full document, including loader-specific extensions. */
data class LoaderProfile(
    val fileMetadata: JsonObject,
    val vanilla: VersionJson,
    val mainClass: String?,
    val arguments: VersionJson.Arguments?,
)

/** Each loader resolves its own profile and prepares loader-specific files. */
interface ModLoader {
    val id: String
    val configFileName: String get() = "$id.json"
    val displayName: String
    fun matches(version: VersionJson): Boolean
    fun version(version: VersionJson): String?

    fun parseProfile(vanilla: JsonObject, bytes: ByteArray): LoaderProfile {
        val profile = VersionJson.parseRaw(bytes.decodeToString(throwOnInvalidSequence = true))
        val base = VersionJson.fromJsonObject(vanilla)
        val overlay = VersionJson.fromJsonObject(profile)
        require(base.id != null && overlay.inheritsFrom == base.id) { "加载器配置与原版版本不匹配" }
        require(matches(overlay)) { "加载器配置与文件名不匹配" }
        val merged = VersionJsonMerge.merge(vanilla, profile)
        val vanillaClient = (vanilla["downloads"] as? JsonObject)?.get("client")
        require((merged["downloads"] as? JsonObject)?.get("client") == vanillaClient) {
            "加载器配置不能覆盖原版客户端"
        }
        return LoaderProfile(merged, base, overlay.mainClass, overlay.arguments)
    }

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
