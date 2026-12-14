/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.anmican.launcher.R

@Serializable
enum class DownloadSource(@StringRes val labelRes: Int) {
    DEFAULT(R.string.use_default),
    BMCLAPI(R.string.use_bmclapi),
}

/** URL policy for actual transfers. */
@Serializable
data class DownloadSources(
    val game: DownloadSource,
    val fabric: DownloadSource,
    val neoForge: DownloadSource,
    val warnOnMeteredNetwork: Boolean = true,
    val useMcim: Boolean = false,
) {
    fun resolve(original: String): String {
        val url = original.toHttpUrlOrNull() ?: return original
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port !in listOf(
                80,
                443
            )
        ) return original
        var path = url.encodedPath
        val prefix = when (url.host) {
            "maven.neoforged.net" -> {
                if (neoForge != DownloadSource.BMCLAPI || !path.startsWith("/releases/")) return original
                path = path.removePrefix("/releases")
                "/maven"
            }
            "meta.fabricmc.net" -> if (fabric == DownloadSource.BMCLAPI) "/fabric-meta" else return original
            "maven.fabricmc.net" -> if (fabric == DownloadSource.BMCLAPI) "/maven" else return original
            "resources.download.minecraft.net" -> if (game == DownloadSource.BMCLAPI) "/assets" else return original
            "libraries.minecraft.net" -> if (game == DownloadSource.BMCLAPI) "/maven" else return original
            "piston-meta.mojang.com", "piston-data.mojang.com", "launcher.mojang.com", "launchermeta.mojang.com" -> {
                if (game != DownloadSource.BMCLAPI) return original
                // Logging XML and unknown/new endpoints retain their original URLs.
                if (path.endsWith(".xml")) return original
                if (path.startsWith("/v1/") || path.startsWith("/mc/game/")) "" else return original
            }

            else -> return original
        }
        return url.newBuilder().scheme("https").host("bmclapi2.bangbang93.com").port(443)
            .encodedPath(prefix + path).build().toString()
    }
}
