package org.anmican.overlay.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverlayDisplaySettingsTest {
    @Test fun clampsPaddingAndRenderScale() {
        val raw = OverlayDisplaySettings(sidePaddingPx = 500, renderScale = 0.2f)
        val clamped = raw.clamped(maxSidePaddingPx = 220)
        assertEquals(220, clamped.sidePaddingPx)
        assertEquals(OverlayDisplaySettings.MIN_RENDER_SCALE, clamped.renderScale, 0.001f)

        val autoScale = OverlayDisplaySettings(sidePaddingPx = null, renderScale = Float.NaN).clamped(220)
        assertNull(autoScale.sidePaddingPx)
        assertEquals(OverlayDisplaySettings.DEFAULT_RENDER_SCALE, autoScale.renderScale, 0.001f)
    }

    @Test fun mapsRenderScaleStepsBidirectionally() {
        for (step in 0..OverlayDisplaySettings.RENDER_SCALE_STEPS) {
            val scale = OverlayDisplaySettings.renderScaleFromStep(step)
            val roundTripped = OverlayDisplaySettings(renderScale = scale).renderScaleStepIndex()
            assertEquals(step, roundTripped)
        }
        assertEquals(0.50f, OverlayDisplaySettings.renderScaleFromStep(-3), 0.001f)
        assertEquals(1.00f, OverlayDisplaySettings.renderScaleFromStep(99), 0.001f)
    }

    @Test fun resolvesConstraintsForAutoFixedAndMultiWindow() {
        val constraints = OverlayDisplayConstraints(
            autoSidePaddingPx = 82,
            maxSidePaddingPx = 400,
            windowWidthPx = 2400,
            windowHeightPx = 1080,
            multiWindowMode = false,
        )
        assertEquals(82, constraints.effectiveSidePaddingPx(null))
        assertEquals(0, constraints.effectiveSidePaddingPx(0))
        assertEquals(400, constraints.effectiveSidePaddingPx(999))

        val multiWindow = constraints.copy(multiWindowMode = true)
        assertEquals(0, multiWindow.effectiveSidePaddingPx(null))
        assertEquals(0, multiWindow.effectiveSidePaddingPx(120))
    }
}
