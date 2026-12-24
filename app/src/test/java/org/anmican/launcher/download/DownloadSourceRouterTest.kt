package org.anmican.launcher.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadSourceRouterTest {
    private val manifestUrl = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private val libraryUrl = "https://libraries.minecraft.net/com/example/lib.jar"
    private val modApiUrl = "https://api.modrinth.com/v2/search?query=sodium"
    private val modFileUrl = "https://cdn.modrinth.com/data/abc/versions/v1/mod.jar"

    @Test fun defaultsToMirrorsOnColdStart() {
        val router = DownloadSourceRouter()
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
        assertEquals(SourceKind.MCIM, router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun onlyMojangManifestLatencyControlsBmclapiPreference() {
        val router = DownloadSourceRouter(mojangFastLatencyMs = 4_000L)
        val (manifestOfficial, _) = router.candidatesForFetch(manifestUrl)
        val (modOfficial, _) = router.candidatesForFetch(modApiUrl)

        // Fast Modrinth API must NOT flip MCIM file downloads away from mirror.
        router.recordMetadataSuccess(modOfficial, modApiUrl, elapsedMs = 100L)
        assertEquals(SourceKind.MCIM, router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).first().kind)
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        // Fast Mojang version manifest flips BMCLAPI channel to Official-first, leaving MCIM on mirror.
        router.recordMetadataSuccess(manifestOfficial, manifestUrl, elapsedMs = 500L)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
        assertEquals(SourceKind.MCIM, router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).first().kind)

        // Slow Mojang version manifest flips BMCLAPI channel back to Mirror-first.
        router.recordMetadataSuccess(manifestOfficial, manifestUrl, elapsedMs = 5_000L)
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun metadataFailuresNeverCoolDownFileChannels() {
        val router = DownloadSourceRouter(cooldownMs = 60_000L)
        val (modOfficial, modMirror) = router.candidatesForFetch(modApiUrl)
        requireNotNull(modMirror)
        repeat(10) { router.recordMetadataFailure(modMirror, SourceFailureKind.HARD) }
        repeat(10) { router.recordMetadataFailure(modOfficial, SourceFailureKind.SLOW) }
        assertEquals(SourceKind.MCIM, router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun hardFailuresCooldownAndRecoverAfterWindowOrReset() {
        var now = 0L
        val router = DownloadSourceRouter(clockMs = { now }, cooldownMs = 10_000L)
        val (_, mirror) = router.candidatesForFetch(libraryUrl)
        requireNotNull(mirror)

        repeat(2) { router.recordFailure(mirror, SourceFailureKind.HARD) }
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        router.recordFailure(mirror, SourceFailureKind.HARD)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        now = 10_001L
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        router.reset()
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun rateLimitedBmclapiHasHigherCooldownTolerance() {
        val router = DownloadSourceRouter(cooldownMs = 10_000L)
        val (_, mirror) = router.candidatesForFetch(libraryUrl)
        requireNotNull(mirror)

        repeat(5) { router.recordFailure(mirror, SourceFailureKind.RATE_LIMITED) }
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        router.recordFailure(mirror, SourceFailureKind.RATE_LIMITED)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun slowFailuresCooldownAfterTwoHits() {
        val router = DownloadSourceRouter(cooldownMs = 10_000L)
        val (_, mirror) = router.candidatesForFetch(libraryUrl)
        requireNotNull(mirror)

        router.recordFailure(mirror, SourceFailureKind.SLOW)
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        router.recordFailure(mirror, SourceFailureKind.SLOW)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun mirrorRedirectToOfficialSkipsFileMirrorButKeepsApiMirror() {
        var now = 0L
        val router = DownloadSourceRouter(clockMs = { now }, redirectSkipTtlMs = 10_000L)
        val (_, modMirror) = router.candidatesForFetch(modFileUrl)
        requireNotNull(modMirror)

        router.recordMirrorRedirectToOfficial(modMirror)

        // File downloads and file CDN fetches skip the redirecting mirror.
        assertEquals(listOf(SourceKind.OFFICIAL), router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).map { it.kind })
        val (_, iconMirrorAfter) = router.candidatesForFetch(modFileUrl)
        assertEquals(null, iconMirrorAfter)

        // API mirror remains enabled!
        val (_, apiMirrorAfter) = router.candidatesForFetch(modApiUrl)
        assertEquals(SourceKind.MCIM, apiMirrorAfter?.kind)

        // After TTL expires, file mirror is tried again.
        now = 10_001L
        assertEquals(SourceKind.MCIM, router.candidatesForFile(modFileUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun dynamicSplitDisallowedForBmclapiAndGithub() {
        assertFalse(SourceCandidate("https://bmclapi2.bangbang93.com/assets/ab/cd", SourceKind.BMCLAPI, MirrorChannel.BMCLAPI).allowsDynamicSplit())
        assertFalse(SourceCandidate("https://github.com/org/repo/releases/download/v1/mod.jar", SourceKind.OFFICIAL, null).allowsDynamicSplit())
        assertFalse(SourceCandidate("https://raw.githubusercontent.com/org/repo/main/file", SourceKind.OFFICIAL, null).allowsDynamicSplit())
        assertTrue(SourceCandidate("https://mod.mcimirror.top/data/x/mod.jar", SourceKind.MCIM, MirrorChannel.MCIM).allowsDynamicSplit())
        assertTrue(SourceCandidate("https://cdn.modrinth.com/data/x/mod.jar", SourceKind.OFFICIAL, MirrorChannel.MCIM).allowsDynamicSplit())
    }
}
