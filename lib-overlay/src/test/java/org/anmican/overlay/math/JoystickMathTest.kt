package org.anmican.overlay.math

import org.anmican.overlay.model.JoystickDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JoystickMathTest {
    @Test fun zeroOffsetProducesNeutralSample() {
        val sample = JoystickMath.evaluate(
            dx = 0f,
            dy = 0f,
            travelRadius = 32f,
            sprintRevealRadius = 54f,
            sprintEngageRadius = 68f,
            sprintSnapOffsetY = 46f,
        )
        assertEquals(0f, sample.normalizedX, 1e-4f)
        assertEquals(0f, sample.normalizedY, 1e-4f)
        assertFalse(sample.sprintZoneVisible)
        assertFalse(sample.sprinting)
        assertEquals(JoystickDirection.NONE, sample.direction)
    }

    @Test fun deadZoneSuppressesDirectionButPreservesThumbPosition() {
        val sample = JoystickMath.evaluate(
            dx = 5f,
            dy = -5f,
            travelRadius = 32f,
            sprintRevealRadius = 54f,
            sprintEngageRadius = 68f,
            sprintSnapOffsetY = 46f,
            deadZoneRadius = 12f,
        )
        assertEquals(JoystickDirection.NONE, sample.direction)
        assertTrue(sample.thumbX > 0f && sample.thumbY < 0f)
    }

    @Test fun mapsAllEightCompassSectorsAccurately() {
        assertEquals(JoystickDirection.EAST, JoystickMath.resolveDirection(20f, 0f))
        assertEquals(JoystickDirection.SOUTH_EAST, JoystickMath.resolveDirection(20f, 20f))
        assertEquals(JoystickDirection.SOUTH, JoystickMath.resolveDirection(0f, 20f))
        assertEquals(JoystickDirection.SOUTH_WEST, JoystickMath.resolveDirection(-20f, 20f))
        assertEquals(JoystickDirection.WEST, JoystickMath.resolveDirection(-20f, 0f))
        assertEquals(JoystickDirection.NORTH_WEST, JoystickMath.resolveDirection(-20f, -20f))
        assertEquals(JoystickDirection.NORTH, JoystickMath.resolveDirection(0f, -20f))
        assertEquals(JoystickDirection.NORTH_EAST, JoystickMath.resolveDirection(20f, -20f))
    }

    @Test fun pullingPastRingSidewaysOrBackwardNeverTriggersSprint() {
        for ((dx, dy) in listOf(120f to 0f, -120f to 0f, 0f to 120f, 90f to -30f)) {
            val sample = JoystickMath.evaluate(
                dx = dx,
                dy = dy,
                travelRadius = 32f,
                sprintRevealRadius = 54f,
                sprintEngageRadius = 68f,
                sprintSnapOffsetY = 46f,
            )
            assertFalse("Expected no sprint UI for ($dx, $dy)", sample.sprintZoneVisible)
            assertFalse("Expected no sprint for ($dx, $dy)", sample.sprinting)
            assertTrue(kotlin.math.hypot(sample.thumbX, sample.thumbY) <= 32.001f)
        }
    }

    @Test fun pullingStraightForwardRevealsAndThenEngagesSprint() {
        val revealOnly = JoystickMath.evaluate(
            dx = 2f,
            dy = -60f,
            travelRadius = 32f,
            sprintRevealRadius = 54f,
            sprintEngageRadius = 68f,
            sprintSnapOffsetY = 46f,
        )
        assertTrue(revealOnly.sprintZoneVisible)
        assertFalse(revealOnly.sprinting)
        assertEquals(JoystickDirection.NORTH, revealOnly.direction)

        val engaged = JoystickMath.evaluate(
            dx = 4f,
            dy = -75f,
            travelRadius = 32f,
            sprintRevealRadius = 54f,
            sprintEngageRadius = 68f,
            sprintSnapOffsetY = 46f,
        )
        assertTrue(engaged.sprintZoneVisible)
        assertTrue(engaged.sprinting)
        assertEquals(JoystickDirection.NORTH, engaged.direction)
        assertEquals(0f, engaged.normalizedX, 1e-4f)
        assertEquals(1f, engaged.normalizedY, 1e-4f)
        assertEquals(-46f, engaged.thumbY, 1e-4f)
    }

    @Test fun sprintDisabledSuppressesSprintZoneEvenStraightForward() {
        val sample = JoystickMath.evaluate(
            dx = 0f,
            dy = -90f,
            travelRadius = 32f,
            sprintRevealRadius = 54f,
            sprintEngageRadius = 68f,
            sprintSnapOffsetY = 46f,
            sprintEnabled = false,
        )
        assertFalse(sample.sprintZoneVisible)
        assertFalse(sample.sprinting)
    }
}
