package org.anmican.overlay.model

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayControlSettingsTest {
    @Test fun clampsOutOfRangeAndNonFiniteOpacity() {
        assertEquals(0.0f, OverlayControlSettings(opacity = -0.25f).clamped().opacity, 0.0001f)
        assertEquals(1.0f, OverlayControlSettings(opacity = 1.5f).clamped().opacity, 0.0001f)
        assertEquals(1.0f, OverlayControlSettings(opacity = Float.NaN).clamped().opacity, 0.0001f)
        assertEquals(1.0f, OverlayControlSettings(opacity = Float.POSITIVE_INFINITY).clamped().opacity, 0.0001f)
    }

    @Test fun stepIndexAndValueRoundTrip() {
        for (step in 0..OverlayControlSettings.OPACITY_STEPS) {
            val value = OverlayControlSettings.opacityFromStep(step)
            assertEquals(step, OverlayControlSettings(opacity = value).opacityStepIndex())
        }
        assertEquals(0.0f, OverlayControlSettings.opacityFromStep(-5), 0.0001f)
        assertEquals(1.0f, OverlayControlSettings.opacityFromStep(99), 0.0001f)
    }

    @Test fun combinesBaseAndWidgetOpacityMultiplicatively() {
        assertEquals(0.4f, OverlayControlSettings.combineOpacity(0.8f, 0.5f), 0.0001f)
        assertEquals(0.0f, OverlayControlSettings.combineOpacity(0.0f, 0.7f), 0.0001f)
        assertEquals(0.6f, OverlayControlSettings.combineOpacity(1.0f, 0.6f), 0.0001f)
        assertEquals(0.5f, OverlayControlSettings.combineOpacity(Float.NaN, 0.5f), 0.0001f)
    }
}
