package org.anmican.launcher.download

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSourcesTest {
    private val mirror = DownloadSource.BMCLAPI
    private val sources = DownloadSources(game = mirror, fabric = mirror, neoForge = mirror)
    private val base = "https://bmclapi2.bangbang93.com"

    @Test fun mapsKnownMirrorPaths() {
        mapOf(
            "https://resources.download.minecraft.net/ab/cd" to "/assets/ab/cd",
            "https://libraries.minecraft.net/g/a.jar" to "/maven/g/a.jar",
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json" to "/mc/game/version_manifest_v2.json",
            "https://meta.fabricmc.net/v2/versions" to "/fabric-meta/v2/versions",
            "https://maven.fabricmc.net/a.jar.sha1?q=x" to "/maven/a.jar.sha1?q=x",
            "https://maven.neoforged.net/releases/org/a+b.jar" to "/maven/org/a+b.jar",
        ).forEach { (url, path) -> assertEquals(base + path, sources.resolve(url)) }
    }

    @Test fun leavesUnsupportedUrlsUntouched() {
        listOf(
            "https://maven.neoforged.net/snapshots/a.jar",
            "https://piston-data.mojang.com/v1/objects/hash/client.xml",
            "https://libraries.minecraft.net.evil.invalid/a.jar",
            "https://maven.fabricmc.net:8443/a.jar",
        ).forEach { url -> assertEquals(url, sources.resolve(url)) }
    }
}
