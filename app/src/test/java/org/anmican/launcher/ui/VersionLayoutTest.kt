package org.anmican.launcher.ui

import org.anmican.launcher.ui.versions.versionColumns
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionLayoutTest {
    @Test fun twoColumnsRequireSpaceForBothCardsAndGap() {
        assertEquals(1, versionColumns(633f, 1f))
        assertEquals(2, versionColumns(634f, 1f))
        assertEquals(2, versionColumns(1400f, 1f))
    }

    @Test fun largerTextCanSwitchLandscapeToOneColumn() {
        assertEquals(2, versionColumns(720f, 1f))
        assertEquals(1, versionColumns(720f, 1.3f))
        assertEquals(1, versionColumns(600f, .85f))
    }
}
