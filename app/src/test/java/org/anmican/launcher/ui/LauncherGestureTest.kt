package org.anmican.launcher.ui

import org.junit.Assert.*
import org.junit.Test

class LauncherGestureTest {
    @Test fun dismissByDistanceOrFlingAndAllowReversal() {
        assertFalse(dismissTasks(.2f, 100f))
        assertTrue(dismissTasks(.35f, 0f))
        assertTrue(dismissTasks(.1f, 700f))
        assertFalse(dismissTasks(.5f, -700f))
        assertFalse(dismissTasks(0f, 700f))
    }
}
