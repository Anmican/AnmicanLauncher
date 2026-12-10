package org.anmican.launcher.ui

import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class LauncherGestureTest {
    @Test fun slideAcrossAndReverseWithoutLifting() {
        val offsets = listOf(-1f, .49f, .6f, 1.6f, 4f, 1.2f, 0f)
        assertEquals(listOf(0, 0, 1, 2, 2, 1, 0), offsets.map { slidePosition(0f, it).roundToInt() })
        assertEquals(0f, slidePosition(2f, -3f), 0f)
    }

    @Test fun labelExpansionKeepsMenuWidthConstant() {
        for (i in 0..200) {
            val shares = LauncherPages.entries.map { labelShare(i / 100f, it.ordinal) }
            assertEquals(1f, shares.sum(), .0001f)
        }
    }

    @Test fun dismissByDistanceOrFlingAndAllowReversal() {
        assertFalse(dismissTasks(.2f, 100f))
        assertTrue(dismissTasks(.35f, 0f))
        assertTrue(dismissTasks(.1f, 700f))
        assertFalse(dismissTasks(.5f, -700f))
        assertFalse(dismissTasks(0f, 700f))
    }
}
