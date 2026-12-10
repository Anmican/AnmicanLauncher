package org.anmican.overlay.model

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTouchSettingsTest {
    @Test fun clampsOutOfRangeAndNonFiniteValues() {
        val low = OverlayTouchSettings(holdTimeoutMs = 10, lookSensitivity = 0.01f, menuScrollSpeed = -2f).clamped()
        assertEquals(OverlayTouchSettings.MIN_HOLD_MS, low.holdTimeoutMs)
        assertEquals(OverlayTouchSettings.MIN_LOOK_SENSITIVITY, low.lookSensitivity, 0.0001f)
        assertEquals(OverlayTouchSettings.MIN_MENU_SCROLL_SPEED, low.menuScrollSpeed, 0.0001f)

        val high = OverlayTouchSettings(holdTimeoutMs = 5000, lookSensitivity = 99f, menuScrollSpeed = 12f).clamped()
        assertEquals(OverlayTouchSettings.MAX_HOLD_MS, high.holdTimeoutMs)
        assertEquals(OverlayTouchSettings.MAX_LOOK_SENSITIVITY, high.lookSensitivity, 0.0001f)
        assertEquals(OverlayTouchSettings.MAX_MENU_SCROLL_SPEED, high.menuScrollSpeed, 0.0001f)

        val nonFinite = OverlayTouchSettings(
            holdTimeoutMs = 300,
            lookSensitivity = Float.NaN,
            menuScrollSpeed = Float.POSITIVE_INFINITY,
        ).clamped()
        assertEquals(OverlayTouchSettings.DEFAULT_LOOK_SENSITIVITY, nonFinite.lookSensitivity, 0.0001f)
        assertEquals(OverlayTouchSettings.DEFAULT_MENU_SCROLL_SPEED, nonFinite.menuScrollSpeed, 0.0001f)
    }

    @Test fun stepIndicesRoundTripCleanlyAcrossFullRange() {
        for (step in 0..OverlayTouchSettings.HOLD_STEPS) {
            val ms = OverlayTouchSettings.holdMsFromStep(step)
            assertEquals(step, OverlayTouchSettings(holdTimeoutMs = ms).holdStepIndex())
        }
        for (step in 0..OverlayTouchSettings.LOOK_STEPS) {
            val sens = OverlayTouchSettings.lookSensitivityFromStep(step)
            assertEquals(step, OverlayTouchSettings(lookSensitivity = sens).lookStepIndex())
        }
        for (step in 0..OverlayTouchSettings.SCROLL_STEPS) {
            val speed = OverlayTouchSettings.menuScrollSpeedFromStep(step)
            assertEquals(step, OverlayTouchSettings(menuScrollSpeed = speed).scrollStepIndex())
        }
    }
}
