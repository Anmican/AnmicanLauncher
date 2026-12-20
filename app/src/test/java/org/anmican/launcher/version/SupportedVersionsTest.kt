package org.anmican.launcher.version

import kotlin.test.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.metadata.MinecraftVersion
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
            assertTrue(SupportedVersions.unsupportedReason(entry(id))!!.contains("26.3-snapshot-4"))
        }
    }

    @Test fun `rejects inconsistent types and malformed ids`() {
        for (type in listOf("snapshot", "old_beta", "old_alpha", null)) {
            assertEquals(SupportedVersions.Rejection.INVALID_TYPE, SupportedVersions.rejection("26.4", type))
            assertFalse(SupportedVersions.isSupported(VersionJson(id = "26.4", type = type)))
        }
        for (id in listOf(null, "", "26", "26.x", "26.3-rc-1", "26.4-snapshot-4", "26.3.foo", "26.-3"))
            assertFalse(SupportedVersions.isSupported(entry(id)), id)
    }

    @Test fun `SDL3 boundary applies to the catalogue and local instances`() {
        val ids = listOf("26.3-snapshot-3", "26.3-snapshot-4", "26.3-snapshot-10", "26.3-pre-1", "26.3-rc-1", "26.4-snapshot-1")
        val entries = ids.map { entry(it, "snapshot") }
        assertEquals(ids.drop(1), SupportedVersions.filter(entries).map { it.id })
        for (id in ids) {
            val expected = id != "26.3-snapshot-3"
            assertEquals(expected, SupportedVersions.isSupported(checkNotNull(MinecraftVersion.parse(id))))
            assertEquals(expected, SupportedVersions.isSupported(VersionJson(id = id, type = "snapshot")))
        }
    }

    @Test fun `legacy releases are recognizable but not launchable`() {
        val ids = listOf("1.16.5", "1.20", "1.21.9", "1.21.11", "26.1", "26.3-snapshot-4", "26.3-pre-1", "26.3-rc-1", "26.3")
        val versions = ids.map { checkNotNull(MinecraftVersion.parse(it)) }
        assertEquals(ids, versions.reversed().sorted().map { it.id })
        for (id in ids.take(4)) {
            assertEquals(SupportedVersions.Rejection.BELOW_MINIMUM, SupportedVersions.rejection(id, "release"))
        }
        for (id in listOf("24w10a", "1.21-pre-1", "1.21-rc-1", "1.21-snapshot-1")) {
            assertNull(MinecraftVersion.parse(id))
        }
    }
}
