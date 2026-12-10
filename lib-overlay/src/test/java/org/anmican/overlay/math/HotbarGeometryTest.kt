package org.anmican.overlay.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HotbarGeometryTest {
    @Test fun calculateGuiScaleMatchesMinecraftJavaFormula() {
        // 1920x1080 with Auto (0) -> max scale where 1920/s >= 320 and 1080/s >= 240 => 4
        assertEquals(4, HotbarGeometry.calculateGuiScale(1920, 1080, 0, forceUnicodeFont = false))
        // 1280x720 with Auto (0) => 3, and forceUnicodeFont bumps odd 3 -> 4
        assertEquals(3, HotbarGeometry.calculateGuiScale(1280, 720, 0, forceUnicodeFont = false))
        assertEquals(4, HotbarGeometry.calculateGuiScale(1280, 720, 0, forceUnicodeFont = true))
        // Explicit guiScale=2 stops at 2
        assertEquals(2, HotbarGeometry.calculateGuiScale(1920, 1080, 2, forceUnicodeFont = false))
    }

    @Test fun computesNineSlotsAndAdjacentInventoryButton() {
        val layout = HotbarGeometry.compute(
            viewportWidth = 1920,
            viewportHeight = 1080,
            viewportOffsetX = 60,
            guiScaleOption = 0,
            slotCount = 9,
            inventoryGapPx = 12f,
            minInventoryButtonPx = 64f,
        )
        assertNotNull(layout)
        layout!!
        assertEquals(4, layout.guiScaleFactor)
        assertEquals(9, layout.slotRects.size)

        // Bar width = 182 * 4 = 728, centered inside [60, 1980] -> left = 60 + (1920 - 728) / 2 = 656
        assertEquals(656f, layout.barRect.left, 0.01f)
        assertEquals(656f + 728f, layout.barRect.right, 0.01f)
        assertEquals(1080f, layout.barRect.bottom, 0.01f)
        assertEquals(1080f - 88f, layout.barRect.top, 0.01f)

        // Slot 1 starts 1 * scale inside barRect.left
        assertTrue(layout.slotRects[0].contains(665f, 1040f))
        assertTrue(layout.slotRects[8].contains(660f + 8 * 80f + 20f, 1040f))

        // Inventory button sits right of barRect with gap
        assertEquals(layout.barRect.right + 12f, layout.inventoryButtonRect.left, 0.01f)
        assertEquals(88f, layout.inventoryButtonRect.height, 0.01f)
        assertEquals(1080f, layout.inventoryButtonRect.bottom, 0.01f)
    }

    @Test fun computesCustomSizedHotbarAndInventoryButton() {
        val layout = HotbarGeometry.computeCustom(
            viewportWidth = 2000,
            viewportHeight = 1000,
            viewportOffsetX = 40,
            widthPermille = 450,
            heightPermille = 100,
            slotCount = 9,
            inventoryGapPx = 10f,
            minInventoryButtonPx = 48f,
        )
        assertNotNull(layout)
        layout!!
        assertEquals(9, layout.slotRects.size)
        // barWidth = 2000 * 0.45 = 900, centered inside [40, 2040] -> left = 40 + 550 = 590
        assertEquals(590f, layout.barRect.left, 0.01f)
        assertEquals(1490f, layout.barRect.right, 0.01f)
        assertEquals(100f, layout.barRect.height, 0.01f)
        assertEquals(100f, layout.slotRects[0].width, 0.01f)
        assertEquals(1500f, layout.inventoryButtonRect.left, 0.01f)
    }

    @Test fun returnsNullForNonPositiveViewport() {
        assertNull(HotbarGeometry.compute(0, 1080))
        assertNull(HotbarGeometry.compute(1920, 0))
    }

    @Test fun tightBoundsShrinkWrapHotbarAndInventoryButton() {
        val layout = HotbarGeometry.compute(
            viewportWidth = 1920,
            viewportHeight = 1080,
            viewportOffsetX = 60,
            guiScaleOption = 0,
            slotCount = 9,
            inventoryGapPx = 12f,
            minInventoryButtonPx = 64f,
        )!!

        val withInv = HotbarGeometry.tightBounds(
            layout = layout,
            includeInventoryButton = true,
            slopPx = 8f,
            maxWidth = 2040f,
            maxHeight = 1080f,
        )
        assertEquals(layout.barRect.left - 8f, withInv.left, 0.01f)
        assertEquals(layout.barRect.top - 8f, withInv.top, 0.01f)
        assertEquals(layout.inventoryButtonRect.right + 8f, withInv.right, 0.01f)
        assertEquals(1080f, withInv.bottom, 0.01f)

        val withoutInv = HotbarGeometry.tightBounds(
            layout = layout,
            includeInventoryButton = false,
            slopPx = 8f,
            maxWidth = 2040f,
            maxHeight = 1080f,
        )
        assertEquals(layout.barRect.right + 8f, withoutInv.right, 0.01f)

        val clamped = HotbarGeometry.tightBounds(
            layout = layout,
            includeInventoryButton = true,
            slopPx = 5000f,
            maxWidth = 2040f,
            maxHeight = 1080f,
        )
        assertEquals(0f, clamped.left, 0.01f)
        assertEquals(0f, clamped.top, 0.01f)
        assertEquals(2040f, clamped.right, 0.01f)
        assertEquals(1080f, clamped.bottom, 0.01f)
    }

    @Test fun computesHotbarInViewCoordinatesWhenRenderResolutionIsScaled() {
        val layout = HotbarGeometry.compute(
            viewportWidth = 1920,
            viewportHeight = 1080,
            viewportOffsetX = 60,
            guiScaleOption = 0,
            slotCount = 9,
            renderWidth = 1280,
            renderHeight = 720,
        )
        assertNotNull(layout)
        layout!!
        assertEquals(3, layout.guiScaleFactor)
        assertEquals(819f, layout.barRect.width, 0.01f)
        assertEquals(99f, layout.barRect.height, 0.01f)
        assertEquals(610.5f, layout.barRect.left, 0.01f)
        assertEquals(90f, layout.slotRects[0].width, 0.01f)
    }

    @Test fun computesHotbarWithUniformDisplayScaleAndVerticalOffset() {
        val layout = HotbarGeometry.compute(
            viewportWidth = 1920f,
            viewportHeight = 1076f,
            viewportOffsetX = 60f,
            viewportOffsetY = 2f,
            guiScaleOption = 0,
            slotCount = 9,
            renderWidth = 1280,
            renderHeight = 720,
            displayScale = 1.5f,
        )
        assertNotNull(layout)
        layout!!
        assertEquals(3, layout.guiScaleFactor)
        assertEquals(819f, layout.barRect.width, 0.01f)
        assertEquals(99f, layout.barRect.height, 0.01f)
        assertEquals(1078f, layout.barRect.bottom, 0.01f)
        assertEquals(979f, layout.barRect.top, 0.01f)
        assertEquals(610.5f, layout.barRect.left, 0.01f)
        assertEquals(90f, layout.slotRects[0].width, 0.01f)
    }
}
