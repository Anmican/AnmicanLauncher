package org.anmican.launcher.download

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSourceRouterTest {
    private val libraryUrl = "https://libraries.minecraft.net/com/example/lib.jar"

    @Test fun defaultsToMirrorOnColdStartAndAdaptsToMetadataLatency() {
        var now = 0L
        val router = DownloadSourceRouter(clockMs = { now }, cooldownMs = 60_000L, officialFastLatencyMs = 3_500L)
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        val (official, _) = router.candidatesForFetch(libraryUrl)
        router.recordMetadataSuccess(official, elapsedMs = 200L)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        router.recordMetadataSuccess(official, elapsedMs = 5_000L)
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
    }

    @Test fun switchesBasedOnFileThroughputEwma() {
        val router = DownloadSourceRouter()
        val (official, mirror) = router.candidatesForFetch(libraryUrl)
        requireNotNull(mirror)

        router.recordFileSuccess(mirror, bytes = 200_000L, elapsedMs = 1_000L)
        router.recordFileSuccess(official, bytes = 2_000_000L, elapsedMs = 1_000L)
        assertEquals(SourceKind.OFFICIAL, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)

        repeat(10) {
            router.recordFileSuccess(mirror, bytes = 5_000_000L, elapsedMs = 1_000L)
        }
        assertEquals(SourceKind.BMCLAPI, router.candidatesForFile(libraryUrl, allowUntrustedFileMirror = true).first().kind)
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
        // After cooldown expires, hint flipped to official until mirror succeeds again,
        // or reset restores cold-start preference.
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
}
