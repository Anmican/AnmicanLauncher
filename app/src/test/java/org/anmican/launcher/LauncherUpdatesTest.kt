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
    @Test fun opensSpecificNewerRelease() {
        assertEquals(
            "https://github.com/Anmican/AnmicanLauncher/releases/tag/v0.10.0",
            LauncherUpdates.releaseUrl("0.9.9", """{"tag_name":"v0.10.0"}""")
        )
    }

    @Test fun ignoresEqualAndOlderVersions() {
        val release = """{"tag_name":"v0.0.9"}"""
        assertNull(LauncherUpdates.releaseUrl("0.0.9-debug", release))
        assertNull(LauncherUpdates.releaseUrl("0.0.9", release))
        assertNull(LauncherUpdates.releaseUrl("0.0.10", release))
        assertNull(LauncherUpdates.releaseUrl("1.0.0", release))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnexpectedTags() {
        LauncherUpdates.releaseUrl("0.0.1", """{"tag_name":"v0.0.2-rc.1"}""")
    }
}
