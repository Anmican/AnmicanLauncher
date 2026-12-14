/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.ExpectedHash
import org.junit.Test

class ModAssetsTest {
    @Test
    fun mirrorPreservesHashAndOriginalFallback() {
        val item = DownloadItem(
            "https://cdn.modrinth.com/data/a/versions/b/mod%20name.jar",
            Paths.get("mod.jar"), ExpectedHash.sha1("a".repeat(40)), 128,
        )
        assertEquals(listOf(item), item.modSources(false))
        val mirror = item.copy(url = "https://mod.mcimirror.top/data/a/versions/b/mod%20name.jar")
        assertEquals(listOf(mirror, item), item.modSources(true))
        val unknown = item.copy(expectedHash = null)
        assertEquals(listOf(unknown), unknown.modSources(true))
    }

    @Test
    fun nullableProjectIcons() {
        val json = """{"id":"a","slug":"a","title":"A","icon_url":null}"""
        assertEquals(null, Json.decodeFromString<ModrinthProject>(json).iconUrl)
        assertEquals("icon", Json.decodeFromString<ModrinthProject>(json.replace("null", "\"icon\"")).iconUrl)
    }

    @Test
    fun localIconsFromLoaderMetadata() {
        val file = Files.createTempFile("icon", ".jar.disabled").toFile()
        try {
            for ((metadata, body) in listOf(
                "fabric.mod.json" to """{"icon":"assets/logo.png"}""",
                "fabric.mod.json" to """{"icon":{"16":"small.png","128":"assets/logo.png"}}""",
                "META-INF/neoforge.mods.toml" to "logoFile = 'assets/logo.png'",
            )) {
                ZipOutputStream(file.outputStream()).use {
                    it.putNextEntry(ZipEntry(metadata))
                    it.write(body.toByteArray())
                    it.putNextEntry(ZipEntry("assets/logo.png"))
                    it.write("image".toByteArray())
                }
                assertEquals("image", readModIcon(file)?.decodeToString())
            }
        } finally {
            file.delete()
        }
    }
}
