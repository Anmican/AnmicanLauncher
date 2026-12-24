package org.anmican.launcher.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadSourcesTest {
    private val bmclapi = "https://bmclapi2.bangbang93.com"
    private val mcim = "https://mod.mcimirror.top"
    private val aliyun = "https://maven.aliyun.com"

    @Test fun mapsKnownMirrorPaths() {
        mapOf(
            "https://resources.download.minecraft.net/ab/cd" to "$bmclapi/assets/ab/cd",
            "https://libraries.minecraft.net/g/a.jar" to "$bmclapi/maven/g/a.jar",
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json" to "$bmclapi/mc/game/version_manifest_v2.json",
            "https://meta.fabricmc.net/v2/versions" to "$bmclapi/fabric-meta/v2/versions",
            "https://maven.fabricmc.net/a.jar.sha1?q=x" to "$bmclapi/maven/a.jar.sha1?q=x",
            "https://maven.neoforged.net/releases/org/a+b.jar" to "$bmclapi/maven/org/a+b.jar",
            "https://api.modrinth.com/v2/search?query=sodium" to "$mcim/modrinth/v2/search?query=sodium",
            "https://cdn.modrinth.com/data/a/versions/b/mod%20name.jar" to "$mcim/data/a/versions/b/mod%20name.jar",
            "https://mediafilez.forgecdn.net/files/1/2/mod.jar" to "$mcim/files/1/2/mod.jar",
            "https://edge.forgecdn.net/files/1/2/mod.jar" to "$mcim/files/1/2/mod.jar",
            "https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar" to
                "$aliyun/repository/central/net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar",
        ).forEach { (url, expected) -> assertEquals(expected, mirrorCandidate(url)?.url) }
    }

    @Test fun leavesUnsupportedUrlsUntouched() {
        listOf(
            "https://maven.neoforged.net/snapshots/a.jar",
            "https://piston-data.mojang.com/v1/objects/hash/client.xml",
            "https://libraries.minecraft.net.evil.invalid/a.jar",
            "https://maven.fabricmc.net:8443/a.jar",
            "https://cdn.modrinth.com/other/file.jar",
            "https://repo.maven.apache.org/other/a.jar",
        ).forEach { url -> assertNull(mirrorCandidate(url)) }
    }

    @Test fun blocksUntrustedFileMirrorsWithoutHash() {
        val modFile = "https://cdn.modrinth.com/data/a/versions/b/mod.jar"
        assertNull(mirrorCandidate(modFile, allowUntrustedFileMirror = false))
        assertEquals(listOf(SourceKind.OFFICIAL), candidateUrls(modFile, preferMirror = true, allowUntrustedFileMirror = false).map { it.kind })
        val curseFile = "https://mediafilez.forgecdn.net/files/1/2/mod.jar"
        assertNull(mirrorCandidate(curseFile, allowUntrustedFileMirror = false))
    }

    @Test fun upgradesHttpAssetsUrlToHttps() {
        val legacy = "http://resources.download.minecraft.net/ab/cd"
        assertEquals("https://resources.download.minecraft.net/ab/cd", normalizeOfficialUrl(legacy))
        val candidates = candidateUrls(legacy, preferMirror = false)
        assertEquals(
            listOf("https://resources.download.minecraft.net/ab/cd", "$bmclapi/assets/ab/cd"),
            candidates.map { it.url },
        )
    }
}
