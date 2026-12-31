package org.anmican.launcher.ui

import org.anmican.launcher.ui.versions.VersionChannel
import org.anmican.launcher.version.VersionSettingsData
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionManifest.VersionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VersionChannelTest {
    private val snapshot = VersionSummary(id = "26.4-snapshot-1", type = "snapshot")
    private val release = VersionSummary(id = "26.3", type = "release")
    private val preview = VersionSummary(id = "26.3-rc-1", type = "snapshot")
    private val versions = listOf(snapshot, release, preview)

    @Test fun disablingSnapshotsDropsPreviewSelectionsWithoutChangingCompatibility() {
        val pre = VersionSummary(id = "26.3-pre-1", type = "snapshot")
        val older = VersionSummary(id = "1.19.4", type = "release")
        val supported = SupportedVersions.filter(versions + pre + older)
        val defaults = VersionSettingsData()
        val enabled = defaults.copy(enableSnapshots = true)
        assertEquals(versions + pre, supported.filter { enabled.allowsVersionType(it.type) })
        val visible = supported.filter { defaults.allowsVersionType(it.type) }
        assertEquals(listOf(release), visible)
        for (previous in listOf(snapshot, pre, preview)) {
            assertEquals(release, VersionChannel.preferred(visible, previous.id))
        }
    }

    @Test fun channelsPreserveManifestOrderAndSeparatePreviews() {
        assertEquals(listOf(release), VersionChannel.RELEASE.versionsIn(versions))
        assertEquals(listOf(snapshot, preview), VersionChannel.SNAPSHOT.versionsIn(versions))
    }

    @Test fun preferReleaseUnlessPreviousSelectionStillExists() {
        assertEquals(release, VersionChannel.preferred(versions, null))
        assertEquals(preview, VersionChannel.preferred(versions, preview.id))
        assertEquals(release, VersionChannel.preferred(versions, "removed"))
        assertEquals(snapshot, VersionChannel.preferred(listOf(snapshot), null))
        assertNull(VersionChannel.preferred(emptyList(), null))
    }
}
