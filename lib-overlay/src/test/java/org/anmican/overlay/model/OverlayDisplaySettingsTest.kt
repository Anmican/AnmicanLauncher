package org.anmican.overlay.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverlayDisplaySettingsTest {
    @Test fun presetsUseOnlyGuiPreservingFractionsAtOrAboveHalf() {
        fun scales(w: Int, h: Int) = OverlayDisplayConstraints(windowWidthPx = w, windowHeightPx = h)
            .recommendedScales(null)
        assertEquals(listOf(2f / 3, 1f), scales(1600, 720))
        assertEquals(listOf(0.5f, 0.75f, 1f), scales(2400, 1080))
        assertEquals(listOf(0.6f, 0.8f, 1f), scales(2608, 1200))
        assertEquals(listOf(0.5f, 2f / 3, 5f / 6, 1f), scales(3200, 1440))
        assertEquals(listOf(1f), scales(0, 0))
        assertEquals("66.67%", OverlayDisplaySettings.formatScale(2f / 3))
        assertEquals("100%", OverlayDisplaySettings.formatScale(1f))
        assertEquals("50%", OverlayDisplaySettings.formatScale(0.5f))
    }

    @Test fun presetsRespectWindowPaddingAndGuiOptions() {
        val window = OverlayDisplayConstraints(windowWidthPx = 1280, windowHeightPx = 960, maxSidePaddingPx = 160)
        assertEquals(listOf(2f / 3, 1f), window.recommendedScales(160))
        assertEquals(listOf(0.5f, 0.75f, 1f), window.copy(multiWindowMode = true).recommendedScales(160))
        assertEquals(listOf(1f), window.copy(guiScale = 2).recommendedScales(null))
        assertEquals(listOf(0.5f, 1f), window.copy(forceUnicodeFont = true).recommendedScales(null))
    }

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
