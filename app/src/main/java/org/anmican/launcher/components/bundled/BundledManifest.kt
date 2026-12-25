/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.bundled

import android.content.res.AssetManager
import java.io.FileNotFoundException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class BundledJreAsset(
    val id: String,
    val name: String,
    val asset: String,
    val sha256: String,
)

@Serializable
internal data class BundledNativeAsset(
    val id: String,
    val asset: String,
    val sha256: String,
)

@Serializable
internal data class BundledVulkanAsset(
    val id: String,
    val name: String,
    val asset: String,
    val version: String,
)

@Serializable
internal data class BundledManifest(
    val jre: List<BundledJreAsset> = emptyList(),
    val natives: List<BundledNativeAsset> = emptyList(),
    val vulkan: List<BundledVulkanAsset> = emptyList(),
) {
    companion object {
        const val ASSET_PATH = "bundled-manifest.json"
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(raw: String): BundledManifest =
            json.decodeFromString(serializer(), raw)

        fun load(assets: AssetManager): BundledManifest = try {
            assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { reader ->
                parse(reader.readText())
            }
        } catch (_: FileNotFoundException) {
            BundledManifest()
        }
    }
}
