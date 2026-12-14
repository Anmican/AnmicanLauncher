/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import kotlinx.serialization.Serializable
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.version.files.DownloadSession

/** https://piston-meta.mojang.com/mc/game/version_manifest_v2.json */
@Serializable
data class VersionManifest(
    val latest: Latest? = null,
    val versions: List<VersionSummary>? = null,
) {
    fun findVersion(id: String): VersionSummary = versions.orEmpty().firstOrNull { it.id == id }
        ?: throw InvalidState(R.string.manifest_missing_version, id)

    companion object {
        const val URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        fun parse(text: String): VersionManifest =
            MinecraftJson.decodeFromString(serializer(), text)
    }

    @Serializable
    data class Latest(val release: String? = null, val snapshot: String? = null)

    /**
     * `version_manifest_v2.json` 的一个版本条目。
     *
     * 只保留需要的字段；time（元数据更新时间）和 complianceLevel 未使用，由解析器忽略。
     */
    @Serializable
    data class VersionSummary(
        val id: String? = null,
        val type: String? = null,
        val url: String? = null,
        val releaseTime: String? = null,
        val sha1: String? = null,
    )
}


/** Single policy for the catalogue, installation and local launch checks. */
object SupportedVersions {
    const val MIN_YEAR = 26
    const val MIN_MINOR = 3
    const val RANGE = "26.3+"

    enum class Rejection { NOT_RELEASE, INVALID_VERSION_ID, BELOW_MINIMUM }

    fun rejection(id: String?, type: String?): Rejection? {
        if (type != "release") return Rejection.NOT_RELEASE
        val parts = id?.split('.') ?: return Rejection.INVALID_VERSION_ID
        if (parts.size < 2 || parts.any { it.isEmpty() || it.any { c -> c !in '0'..'9' } })
            return Rejection.INVALID_VERSION_ID
        val numbers = parts.map { it.toIntOrNull() ?: return Rejection.INVALID_VERSION_ID }
        return if (numbers[0] < MIN_YEAR || numbers[0] == MIN_YEAR && numbers[1] < MIN_MINOR)
            Rejection.BELOW_MINIMUM else null
    }

    fun isSupported(version: VersionManifest.VersionSummary) =
        rejection(version.id, version.type) == null

    fun isSupported(version: VersionJson) =
        rejection(version.minecraftVersion, version.type) == null

    fun unsupportedReason(version: VersionManifest.VersionSummary) =
        reason(version.id, version.type)

    fun unsupportedReason(version: VersionJson) = reason(version.minecraftVersion, version.type)
    private fun reason(id: String?, type: String?): String? = when (rejection(id, type)) {
        null -> null
        Rejection.NOT_RELEASE -> appString(R.string.only_stable_releases_are_supported)
        Rejection.INVALID_VERSION_ID -> appString(R.string.invalid_release_number, id ?: "?")
        Rejection.BELOW_MINIMUM -> appString(R.string.version_is_unsupported_minimum, id, RANGE)
    }

    fun filter(versions: List<VersionManifest.VersionSummary>) = versions.filter(::isSupported)
}


object VersionMetadata {
    /** SHA-1 is checked against response bytes before decoding or saving. */
    suspend fun fetchBytes(
        summary: VersionManifest.VersionSummary,
        operation: DownloadSession,
    ): ByteArray {
        SupportedVersions.unsupportedReason(summary)?.let { error(it) }
        val url = summary.url ?: throw InvalidState(R.string.metadata_url_missing)
        val expected = summary.sha1 ?: throw InvalidState(R.string.metadata_sha1_missing)
        val bytes = operation.metadataBytes(url, hash = ExpectedHash.sha1(expected))
        val actual = Sha1.hex(bytes)
        if (!actual.equals(expected, ignoreCase = true))
            throw InvalidState(R.string.version_json_sha1_mismatch)
        val raw = VersionJson.parseRaw(bytes.decodeToString(throwOnInvalidSequence = true))
        val version = VersionJson.fromJsonObject(raw)
        version.validate()
        if (version.id != summary.id || version.type != summary.type)
            throw InvalidState(R.string.version_metadata_differs_from_manifest)
        SupportedVersions.unsupportedReason(version)?.let { error(it) }
        return bytes
    }
}
