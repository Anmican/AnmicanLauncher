package org.anmican.launcher.version

import kotlin.test.*
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.WindowBackend

class SupportedVersionsTest : StringResourceTest() {
    private fun entry(id: String?, type: String? = "release") = VersionManifest.VersionSummary(id = id, type = type)

    @Test fun `releases compare numeric components`() {
        for (id in listOf("1.20", "1.20.2", "1.20.3", "1.20.4", "1.21.11", "26.1", "26.2", "26.3", "26.3.1", "26.10", "27.1")) {
            assertTrue(SupportedVersions.isSupported(entry(id)), id)
            assertNull(SupportedVersions.unsupportedReason(entry(id)))
            assertTrue(SupportedVersions.isSupported(VersionJson(id = id, type = "release")))
        }
        val older = entry("1.19.4")
        assertFalse(SupportedVersions.isSupported(older))
        assertTrue("1.20" in assertNotNull(SupportedVersions.unsupportedReason(older)))
    }

    @Test fun `rejects inconsistent types and malformed ids`() {
        for (type in listOf("snapshot", "old_beta", "old_alpha", null)) {
            assertEquals(SupportedVersions.Rejection.INVALID_TYPE, SupportedVersions.rejection("26.4", type))
            assertFalse(SupportedVersions.isSupported(VersionJson(id = "26.4", type = type)))
        }
        for (id in listOf(null, "", "26", "26.x", "26.3-rc-1", "26.4-snapshot-4", "26.3.foo", "26.-3"))
            assertFalse(SupportedVersions.isSupported(entry(id)), id)
    }

    @Test fun `SDL3 boundary selects a backend without filtering older supported versions`() {
        val glfw = listOf("1.20", "1.20.4", "1.21.1", "26.1", "26.2", "26.3-snapshot-3")
        val sdl = listOf("26.3-snapshot-4", "26.3-snapshot-10", "26.3-pre-1", "26.3-rc-1", "26.3", "26.4")
        val entries = (glfw + sdl).map { entry(it, if ('-' in it) "snapshot" else "release") }
        assertEquals(entries, SupportedVersions.filter(entries))
        for (entry in entries) {
            val version = VersionJson(id = "custom", inheritsFrom = entry.id, type = entry.type)
            assertTrue(SupportedVersions.isSupported(version))
            assertEquals(if (entry.id in glfw) WindowBackend.GLFW else WindowBackend.SDL, version.windowBackend, entry.id)
        }
    }

    @Test fun `old releases and legacy snapshot ids stay unsupported`() {
        assertEquals(SupportedVersions.Rejection.BELOW_MINIMUM, SupportedVersions.rejection("1.19.4", "release"))
        for (id in listOf("24w10a", "1.21-pre-1", "1.21-rc-1", "1.21-snapshot-1")) {
            assertNull(MinecraftVersion.parse(id))
        }
    }
}
