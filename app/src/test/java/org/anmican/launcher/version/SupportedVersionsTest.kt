package org.anmican.launcher.version

import kotlin.test.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest

class SupportedVersionsTest : StringResourceTest() {
    private fun entry(id: String?, type: String? = "release") = VersionManifest.VersionSummary(id = id, type = type)

    @Test fun `releases compare numeric components`() {
        for (id in listOf("26.3", "26.3.1", "26.10", "27.1")) {
            assertTrue(SupportedVersions.isSupported(entry(id)), id)
            assertNull(SupportedVersions.unsupportedReason(entry(id)))
            assertTrue(SupportedVersions.isSupported(VersionJson(id = id, type = "release")))
        }
        for (id in listOf("26.2.1", "26.1", "1.21.11")) {
            assertFalse(SupportedVersions.isSupported(entry(id)), id)
            assertTrue(SupportedVersions.unsupportedReason(entry(id))!!.contains("26.3+"))
        }
    }

    @Test fun `type is checked before version parsing`() {
        for (type in listOf("snapshot", "old_beta", "old_alpha", null)) {
            assertEquals(SupportedVersions.Rejection.NOT_RELEASE, SupportedVersions.rejection("26.4", type))
            assertFalse(SupportedVersions.isSupported(VersionJson(id = "26.4", type = type)))
        }
        for (id in listOf(null, "", "26", "26.x", "26.3-rc-1", "26.4-snapshot-4", "26.3.foo", "26.-3"))
            assertFalse(SupportedVersions.isSupported(entry(id)), id)
    }

    @Test fun `filter preserves release order and rejects snapshots`() {
        val manifest = listOf(entry("26.4-snapshot-4", "snapshot"), entry("27.1"), entry("26.3"), entry("26.2"))
        assertEquals(listOf("27.1", "26.3"), SupportedVersions.filter(manifest).map { it.id })
    }
}
