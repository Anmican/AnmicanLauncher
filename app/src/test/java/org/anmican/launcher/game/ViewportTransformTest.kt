package org.anmican.launcher.game

import kotlin.math.abs
import org.anmican.overlay.math.LayoutPlacementMath
import org.anmican.overlay.math.ReferenceRectF
import org.anmican.overlay.model.AclCoordinateSpace
import org.anmican.overlay.model.AclSize
import org.anmican.overlay.model.AclWidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportTransformTest {
    @Test fun identityTransformPassesCoordinatesThroughUnchanged() {
        val vp = ViewportTransform.scaled(1920, 1080, 1f)
        assertTrue(vp.isIdentity)
        assertEquals(1920, vp.renderWidth)
        assertEquals(1080, vp.renderHeight)
        assertEquals(1f, vp.displayScale, 0.0001f)
        assertEquals(0f, vp.displayOffsetX, 0.0001f)
        assertEquals(0f, vp.displayOffsetY, 0.0001f)
        assertEquals(960f, vp.viewToRenderX(960f), 0.0001f)
        assertEquals(540f, vp.viewToRenderY(540f), 0.0001f)
        assertEquals(960f, vp.renderToViewX(960f), 0.0001f)
        assertEquals(540f, vp.renderToViewY(540f), 0.0001f)

        val oddNative = ViewportTransform.scaled(2215, 1080, 1f)
        assertTrue(oddNative.isIdentity)
        assertEquals(2215, oddNative.renderWidth)
        assertEquals(1080, oddNative.renderHeight)
        assertEquals(1f, oddNative.displayScale, 0.0001f)
        assertEquals(0f, oddNative.displayOffsetX, 0.0001f)
        assertEquals(0f, oddNative.displayOffsetY, 0.0001f)
    }

    @Test fun scaledTransformUsesUniformScaleAndPrefersEvenDimensions() {
        val cases = listOf(
            Triple(1920, 1080, 0.5f),
            Triple(1920, 1080, 0.75f),
            Triple(2215, 1080, 0.65f),
            Triple(2340, 1080, 0.85f),
        )
        for ((viewW, viewH, scale) in cases) {
            val vp = ViewportTransform.scaled(viewW, viewH, scale)
            assertFalse(vp.isIdentity)
            assertEquals(0, vp.renderWidth % 2)
            assertEquals(0, vp.renderHeight % 2)
            assertEquals(vp.displayScale, vp.displayWidth / vp.renderWidth, 0.0001f)
            assertEquals(vp.displayScale, vp.displayHeight / vp.renderHeight, 0.0001f)
            assertTrue(vp.displayWidth <= viewW + 0.001f)
            assertTrue(vp.displayHeight <= viewH + 0.001f)
            assertTrue(vp.displayOffsetX >= 0f)
            assertTrue(vp.displayOffsetY >= 0f)
            val rect = vp.displayRectInSurfaceInt()
            assertTrue(rect.left in 0 until viewW)
            assertTrue(rect.top in 0 until viewH)
            assertTrue(rect.right in (rect.left + 1)..viewW)
            assertTrue(rect.bottom in (rect.top + 1)..viewH)
        }

        val exactHalf = ViewportTransform.scaled(1920, 1080, 0.5f)
        assertEquals(960, exactHalf.renderWidth)
        assertEquals(540, exactHalf.renderHeight)
        assertEquals(2f, exactHalf.displayScale, 0.0001f)

        val exactThreeQuarter = ViewportTransform.scaled(1920, 1080, 0.75f)
        assertEquals(1440, exactThreeQuarter.renderWidth)
        assertEquals(810, exactThreeQuarter.renderHeight)
        assertEquals(4f / 3f, exactThreeQuarter.displayScale, 0.0001f)

        val oddView = ViewportTransform.scaled(2215, 1080, 0.65f)
        assertEquals(1440, oddView.renderWidth)
        assertEquals(702, oddView.renderHeight)
    }

    @Test fun scaledTransformMapsRoundTripsAndClampsCoordinates() {
        val vp = ViewportTransform(
            viewWidth = 1000,
            viewHeight = 500,
            renderWidth = 600,
            renderHeight = 250,
            surfaceOffsetX = 60,
            surfaceOffsetY = 10,
        )
        // scale = min(1000/600, 500/250) = 5/3 -> display 1000 x 416.6667, offset (0, 41.6667)
        assertEquals(5f / 3f, vp.displayScale, 0.0001f)
        assertEquals(0f, vp.displayOffsetX, 0.0001f)
        assertEquals(41.66667f, vp.displayOffsetY, 0.001f)

        val sampleViewX = 450f
        val sampleViewY = 250f
        assertEquals(sampleViewX, vp.renderToViewX(vp.viewToRenderX(sampleViewX)), 0.001f)
        assertEquals(sampleViewY, vp.renderToViewY(vp.viewToRenderY(sampleViewY)), 0.001f)

        val sampleRenderX = 320f
        val sampleRenderY = 140f
        assertEquals(sampleRenderX, vp.viewToRenderX(vp.displayToViewX(vp.renderToDisplayX(sampleRenderX))), 0.001f)
        assertEquals(sampleRenderY, vp.viewToRenderY(vp.displayToViewY(vp.renderToDisplayY(sampleRenderY))), 0.001f)

        assertEquals(0f, vp.viewToRenderX(-20f), 0.0001f)
        assertEquals(600f, vp.viewToRenderX(1500f), 0.0001f)
        assertEquals(0f, vp.viewToRenderY(10f), 0.0001f)
        assertEquals(250f, vp.viewToRenderY(490f), 0.0001f)

        val overlay = vp.toOverlayViewport()
        assertTrue(overlay.isValid)
        assertEquals(60, overlay.surfaceLeft)
        assertEquals(10, overlay.surfaceTop)
        assertEquals(1000, overlay.surfaceWidth)
        assertEquals(500, overlay.surfaceHeight)
        assertEquals(60f, overlay.displayLeft, 0.001f)
        assertEquals(51.66667f, overlay.displayTop, 0.001f)
        assertEquals(1000f, overlay.displayWidth, 0.001f)
        assertEquals(416.66667f, overlay.displayHeight, 0.001f)
        assertEquals(600, overlay.renderWidth)
        assertEquals(250, overlay.renderHeight)
        assertEquals(vp.displayScale, overlay.displayScale, 0.0001f)
    }

    @Test fun scaledTransformClampsRenderSizeAtLeastOne() {
        val tiny = ViewportTransform.scaled(10, 10, 0.01f)
        assertEquals(1, tiny.renderWidth)
        assertEquals(1, tiny.renderHeight)
    }

    @Test fun changingRenderScalePreservesDisplayRectAndGameSpaceControlBounds() {
        val full = ViewportTransform.scaled(2400, 1080, 1.0f, surfaceOffsetX = 120)
        val threeQuarter = ViewportTransform.scaled(2400, 1080, 0.75f, surfaceOffsetX = 120)
        val half = ViewportTransform.scaled(2400, 1080, 0.5f, surfaceOffsetX = 120)

        assertTrue(full.toOverlayViewport().hasSameDisplayRect(threeQuarter.toOverlayViewport()))
        assertTrue(full.toOverlayViewport().hasSameDisplayRect(half.toOverlayViewport()))

        val shifted = full.withSurfaceOffset(offsetX = 160, offsetY = 0)
        assertFalse(full.toOverlayViewport().hasSameDisplayRect(shifted.toOverlayViewport()))

        val layout = AclWidgetLayout(
            space = AclCoordinateSpace.GAME,
            x = 0.905f,
            y = 0.625f,
            width = AclSize.Dp(56f),
            height = AclSize.Dp(56f),
        )
        val fullRef = full.toOverlayViewport().let { ReferenceRectF(it.displayLeft, it.displayTop, it.displayWidth, it.displayHeight) }
        val halfRef = half.toOverlayViewport().let { ReferenceRectF(it.displayLeft, it.displayTop, it.displayWidth, it.displayHeight) }
        val fullBounds = LayoutPlacementMath.resolveBounds(layout, fullRef, density = 3f, wrapW = 0, wrapH = 0)
        val halfBounds = LayoutPlacementMath.resolveBounds(layout, halfRef, density = 3f, wrapW = 0, wrapH = 0)
        assertTrue(abs(fullBounds.left - halfBounds.left) <= 1)
        assertTrue(abs(fullBounds.top - halfBounds.top) <= 1)
        assertEquals(fullBounds.width, halfBounds.width)
        assertEquals(fullBounds.height, halfBounds.height)
    }
}
