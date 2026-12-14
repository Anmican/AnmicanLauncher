/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherUpdatesTest {
    @Test fun buildVersionCanBeComparedWithMatchingRelease() {
        val current = BuildConfig.VERSION_NAME
        assertNull(LauncherUpdates.releaseUrl(current, """{"tag_name":"v$current"}"""))
    }

    @Test fun treatsMissingPatchAsZero() {
        assertNull(LauncherUpdates.releaseUrl("0.1", """{"tag_name":"v0.1.0"}"""))
        assertNull(LauncherUpdates.releaseUrl("0.1.0", """{"tag_name":"v0.1"}"""))
        assertNull(LauncherUpdates.releaseUrl("0.1", """{"tag_name":"v0.0.1"}"""))
    }

    @Test fun opensNewerMinorAndPatchReleases() {
        val url = "https://github.com/Anmican/AnmicanLauncher/releases/tag/"
        assertEquals(url + "v0.1", LauncherUpdates.releaseUrl("0.0.1", """{"tag_name":"v0.1"}"""))
        assertEquals(url + "v0.1.1", LauncherUpdates.releaseUrl("0.1", """{"tag_name":"v0.1.1"}"""))
    }

    @Test fun opensSpecificNewerRelease() {
        assertEquals(
            "https://github.com/Anmican/AnmicanLauncher/releases/tag/v0.10.0",
            LauncherUpdates.releaseUrl("0.9.9", """{"tag_name":"v0.10.0"}""")
        )
    }

    @Test fun ignoresEqualAndOlderVersions() {
        val release = """{"tag_name":"v0.0.9"}"""
        assertNull(LauncherUpdates.releaseUrl("0.0.9", release))
        assertNull(LauncherUpdates.releaseUrl("0.0.10", release))
        assertNull(LauncherUpdates.releaseUrl("1.0.0", release))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnexpectedTags() {
        LauncherUpdates.releaseUrl("0.0.1", """{"tag_name":"v0.0.2-rc.1"}""")
    }
}
