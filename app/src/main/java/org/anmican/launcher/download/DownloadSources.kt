/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Persistent download preferences exposed to users. Source selection is fully automatic. */
@Serializable
data class DownloadSettings(
    val warnOnMeteredNetwork: Boolean = true,
)

internal enum class SourceKind { OFFICIAL, BMCLAPI, MCIM, ALIYUN_MAVEN }

internal enum class MirrorChannel { BMCLAPI, MCIM, ALIYUN_MAVEN }

internal data class SourceCandidate(
    val url: String,
    val kind: SourceKind,
    val channel: MirrorChannel?,
)

internal fun normalizeOfficialUrl(original: String): String {
    val url = original.toHttpUrlOrNull() ?: return original
    return if (url.scheme == "http" && url.host == "resources.download.minecraft.net") {
        url.newBuilder().scheme("https").port(443).build().toString()
    } else {
        original
    }
}

internal fun mirrorCandidate(
    original: String,
    allowUntrustedFileMirror: Boolean = true,
): SourceCandidate? {
    val url = original.toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port !in listOf(80, 443)) {
        return null
    }
    val path = url.encodedPath
    return when (url.host) {
        "maven.neoforged.net" -> {
            if (!path.startsWith("/releases/")) return null
            val mapped = "/maven" + path.removePrefix("/releases")
            SourceCandidate(
                url = url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
                    .encodedPath(mapped).build().toString(),
                kind = SourceKind.BMCLAPI,
                channel = MirrorChannel.BMCLAPI,
            )
        }
        "meta.fabricmc.net" -> SourceCandidate(
            url = url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
                .encodedPath("/fabric-meta$path").build().toString(),
            kind = SourceKind.BMCLAPI,
            channel = MirrorChannel.BMCLAPI,
        )
        "maven.fabricmc.net", "libraries.minecraft.net" -> SourceCandidate(
            url = url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
                .encodedPath("/maven$path").build().toString(),
            kind = SourceKind.BMCLAPI,
            channel = MirrorChannel.BMCLAPI,
        )
        "resources.download.minecraft.net" -> SourceCandidate(
            url = url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
                .encodedPath("/assets$path").build().toString(),
            kind = SourceKind.BMCLAPI,
            channel = MirrorChannel.BMCLAPI,
        )
        "piston-meta.mojang.com", "piston-data.mojang.com",
        "launcher.mojang.com", "launchermeta.mojang.com" -> {
            if (path.endsWith(".xml") || !(path.startsWith("/v1/") || path.startsWith("/mc/game/"))) {
                return null
            }
            SourceCandidate(
                url = url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
                    .encodedPath(path).build().toString(),
                kind = SourceKind.BMCLAPI,
                channel = MirrorChannel.BMCLAPI,
            )
        }
        "api.modrinth.com" -> SourceCandidate(
            url = url.newBuilder().scheme("https").host("mod.mcimirror.top").port(443)
                .encodedPath("/modrinth$path").build().toString(),
            kind = SourceKind.MCIM,
            channel = MirrorChannel.MCIM,
        )
        "cdn.modrinth.com" -> {
            if (!allowUntrustedFileMirror || !path.startsWith("/data/")) return null
            SourceCandidate(
                url = url.newBuilder().scheme("https").host("mod.mcimirror.top").port(443)
                    .encodedPath(path).build().toString(),
                kind = SourceKind.MCIM,
                channel = MirrorChannel.MCIM,
            )
        }
        "edge.forgecdn.net", "mediafilez.forgecdn.net", "media.forgecdn.net" -> {
            if (!allowUntrustedFileMirror) return null
            SourceCandidate(
                url = url.newBuilder().scheme("https").host("mod.mcimirror.top").port(443)
                    .encodedPath(path).build().toString(),
                kind = SourceKind.MCIM,
                channel = MirrorChannel.MCIM,
            )
        }
        "repo.maven.apache.org" -> {
            if (!path.startsWith("/maven2/")) return null
            val mapped = "/repository/central" + path.removePrefix("/maven2")
            SourceCandidate(
                url = url.newBuilder().scheme("https").host("maven.aliyun.com").port(443)
                    .encodedPath(mapped).build().toString(),
                kind = SourceKind.ALIYUN_MAVEN,
                channel = MirrorChannel.ALIYUN_MAVEN,
            )
        }
        else -> null
    }
}

internal fun candidateUrls(
    original: String,
    preferMirror: Boolean,
    allowUntrustedFileMirror: Boolean = true,
): List<SourceCandidate> {
    val mirror = mirrorCandidate(original, allowUntrustedFileMirror)
    val official = SourceCandidate(normalizeOfficialUrl(original), SourceKind.OFFICIAL, mirror?.channel)
    if (mirror == null) return listOf(official)
    return if (preferMirror) listOf(mirror, official) else listOf(official, mirror)
}
