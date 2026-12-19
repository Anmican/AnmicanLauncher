package org.anmican.overlay.math

import org.anmican.overlay.input.MouseButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingMouseControllerTest {
    private val metrics = FloatingMouseMetrics(
        collapsedSizePx = 40f,
        expandedWidthPx = 80f,
        expandedHeightPx = 100f,
        buttonRowHeightPx = 48f,
        collapseWidthPx = 36f,
        collapseHeightPx = 22f,
        cursorAnchorOffsetPx = 4f,
        touchSlopPx = 8f,
    )

    private fun createParkedController(): FloatingMouseController = FloatingMouseController(metrics).apply {
        updateBounds(
            containerWidth = 1000,
            containerHeight = 500,
            viewportOffsetX = 40,
            viewportWidth = 920,
            viewportHeight = 500,
            defaultRightMarginPx = 20f,
            defaultTopFraction = 0.5f,
        )
    }

    @Test fun collapsedBallMovesAcrossEntireViewIncludingSidePadding() {
        val controller = createParkedController()
        assertFalse(controller.expanded)
        assertEquals(940f, controller.left, 0.01f)
        assertEquals(230f, controller.top, 0.01f)

        val (handled, downEvents) = controller.onDown(20f, 20f, 960f, 250f)
        assertTrue(handled)
        assertTrue(downEvents.isEmpty())

        assertTrue(controller.onMove(1500f, -100f).isEmpty())
        assertEquals(960f, controller.left, 0.01f)
        assertEquals(0f, controller.top, 0.01f)

        assertTrue(controller.onMove(0f, 1000f).isEmpty())
        assertEquals(0f, controller.left, 0.01f)
        assertEquals(460f, controller.top, 0.01f)

        val upEvents = controller.onUp(cancelled = false)
        assertTrue(upEvents.isEmpty())
        assertFalse(controller.expanded)
    }

    @Test fun expandPlacesCursorAtTopLeftOfBodyClampedToSurface() {
        val controller = createParkedController()
        controller.onDown(20f, 20f, 960f, 250f)
        val expandEvents = controller.onUp(cancelled = false)
        assertTrue(controller.expanded)
        // Collapsed center (960, 250) -> body 80x100 at (920, 200), cursor at (916, 196)
        assertEquals(920f, controller.left, 0.01f)
        assertEquals(200f, controller.top, 0.01f)
        assertEquals(916f, controller.cursorOverlayX, 0.01f)
        assertEquals(196f, controller.cursorOverlayY, 0.01f)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(876f, 196f)), expandEvents)

        // Collapse, move into left sidePadding bar (x=0), then expand: cursor clamps to surfaceLeft=40.
        controller.onDown(40f, 90f, 960f, 290f)
        controller.onUp(cancelled = false)
        assertFalse(controller.expanded)

        controller.onDown(20f, 20f, 960f, 250f)
        controller.onMove(0f, 250f)
        controller.onUp(cancelled = false)
        assertEquals(0f, controller.left, 0.01f)

        controller.onDown(20f, 20f, 20f, 250f)
        val leftEdgeExpand = controller.onUp(cancelled = false)
        assertTrue(controller.expanded)
        assertEquals(40f, controller.cursorOverlayX, 0.01f)
        assertEquals(FloatingMouseEvent.MoveCursor(0f, 196f), leftEdgeExpand.single())
    }

    @Test fun handleDragKeepsCursorAtTopLeftAndDecouplesAtRightAndBottomEdges() {
        val controller = createParkedController()
        controller.onDown(20f, 20f, 960f, 250f)
        controller.onUp(cancelled = false)

        // Normal interior drag: body & cursor move 1:1 with cursor at top-left of body.
        val (handled, downEvents) = controller.onDown(15f, 65f, 935f, 265f)
        assertTrue(handled)
        assertTrue(downEvents.isEmpty())
        assertTrue(controller.handleDragging)

        val moveInterior = controller.onMove(535f, 165f) // delta (-400, -100)
        assertEquals(516f, controller.cursorOverlayX, 0.01f)
        assertEquals(96f, controller.cursorOverlayY, 0.01f)
        assertEquals(520f, controller.left, 0.01f)
        assertEquals(100f, controller.top, 0.01f)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(476f, 96f)), moveInterior)

        // Drag to right & bottom: body stops at (920, 400), cursor keeps moving onto surface edge (960, 500).
        val moveBeyondBody = controller.onMove(1200f, 900f)
        assertEquals(920f, controller.left, 0.01f)
        assertEquals(400f, controller.top, 0.01f)
        assertEquals(960f, controller.cursorOverlayX, 0.01f)
        assertEquals(500f, controller.cursorOverlayY, 0.01f)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(920f, 500f)), moveBeyondBody)

        // Reversing from corner immediately moves cursor back without dead-zone windup.
        val moveBackSmall = controller.onMove(1185f, 880f) // delta (-15, -20)
        assertEquals(945f, controller.cursorOverlayX, 0.01f)
        assertEquals(480f, controller.cursorOverlayY, 0.01f)
        assertEquals(920f, controller.left, 0.01f)
        assertEquals(400f, controller.top, 0.01f)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(905f, 480f)), moveBackSmall)

        // Continuing back reconnects body's top-left to cursor.
        val moveBackReconnect = controller.onMove(1085f, 730f) // delta (-100, -150)
        assertEquals(845f, controller.cursorOverlayX, 0.01f)
        assertEquals(330f, controller.cursorOverlayY, 0.01f)
        assertEquals(849f, controller.left, 0.01f)
        assertEquals(334f, controller.top, 0.01f)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(805f, 330f)), moveBackReconnect)

        assertTrue(controller.onUp(cancelled = false).isEmpty())
        assertFalse(controller.handleDragging)
    }

    @Test fun leftAndRightButtonsSupportHoldDragCollapseAndReset() {
        val controller = createParkedController()
        controller.onDown(20f, 20f, 960f, 250f)
        controller.onUp(cancelled = false)

        val (leftHandled, leftDown) = controller.onDown(20f, 24f, 940f, 224f)
        assertTrue(leftHandled)
        assertEquals(MouseButton.LEFT, controller.pressedButton)
        assertEquals(
            listOf(
                FloatingMouseEvent.MoveCursor(876f, 196f),
                FloatingMouseEvent.ButtonChanged(MouseButton.LEFT, pressed = true),
            ),
            leftDown,
        )

        val dragEvents = controller.onMove(840f, 244f) // delta (-100, +20)
        assertEquals(listOf(FloatingMouseEvent.MoveCursor(776f, 216f)), dragEvents)
        assertEquals(MouseButton.LEFT, controller.pressedButton)

        val leftUp = controller.onUp(cancelled = false)
        assertEquals(listOf(FloatingMouseEvent.ButtonChanged(MouseButton.LEFT, pressed = false)), leftUp)
        assertNull(controller.pressedButton)

        // Right button press + reset releases button while preserving position.
        val (rightHandled, rightDown) = controller.onDown(60f, 24f, 880f, 244f)
        assertTrue(rightHandled)
        assertEquals(MouseButton.RIGHT, controller.pressedButton)
        assertEquals(
            listOf(
                FloatingMouseEvent.MoveCursor(776f, 216f),
                FloatingMouseEvent.ButtonChanged(MouseButton.RIGHT, pressed = true),
            ),
            rightDown,
        )

        val resetEvents = controller.reset()
        assertEquals(listOf(FloatingMouseEvent.ButtonChanged(MouseButton.RIGHT, pressed = false)), resetEvents)
        assertNull(controller.pressedButton)
        assertTrue(controller.expanded)

        // Dragging from collapse pill drags instead of collapsing; tapping collapses.
        controller.onDown(40f, 90f, 860f, 310f)
        assertTrue(controller.collapseHighlighted)
        controller.onMove(760f, 310f)
        assertFalse(controller.collapseHighlighted)
        assertTrue(controller.handleDragging)
        controller.onUp(cancelled = false)
        assertTrue(controller.expanded)

        controller.onDown(40f, 90f, 760f, 310f)
        assertTrue(controller.collapseHighlighted)
        assertTrue(controller.onUp(cancelled = false).isEmpty())
        assertFalse(controller.expanded)
    }

    @Test fun syncExternalCursorUpdatesCursorOnlyWhenIdle() {
        val controller = createParkedController()
        controller.onDown(20f, 20f, 960f, 250f)
        controller.onUp(cancelled = false)

        val bodyLeftBefore = controller.left
        val bodyTopBefore = controller.top

        // Direct touch elsewhere moves the real game cursor: controller syncs without moving the body.
        controller.syncExternalCursor(120f, 80f)
        assertEquals(bodyLeftBefore, controller.left, 0.01f)
        assertEquals(bodyTopBefore, controller.top, 0.01f)
        assertEquals(160f, controller.cursorOverlayX, 0.01f)
        assertEquals(80f, controller.cursorOverlayY, 0.01f)
        assertEquals(120f to 80f, controller.currentSurfaceCursor())

        // Tapping left button clicks at the synced cursor position.
        val (_, downEvents) = controller.onDown(20f, 24f, bodyLeftBefore + 20f, bodyTopBefore + 24f)
        assertEquals(
            listOf(
                FloatingMouseEvent.MoveCursor(120f, 80f),
                FloatingMouseEvent.ButtonChanged(MouseButton.LEFT, pressed = true),
            ),
            downEvents,
        )

        // External sync must not overwrite cursor coordinates while actively dragging/holding.
        controller.syncExternalCursor(500f, 400f)
        assertEquals(120f to 80f, controller.currentSurfaceCursor())
    }

    @Test fun floatBoundsWithVerticalOffsetClampAndSyncExternalCursor() {
        val controller = FloatingMouseController(metrics).apply {
            updateBounds(
                containerWidth = 1000,
                containerHeight = 500,
                viewportOffsetX = 40f,
                viewportOffsetY = 20f,
                viewportWidth = 920f,
                viewportHeight = 460f,
                defaultRightMarginPx = 20f,
                defaultTopFraction = 0.5f,
            )
        }
        assertEquals(40f, controller.surfaceLeft, 0.01f)
        assertEquals(20f, controller.surfaceTop, 0.01f)
        assertEquals(960f, controller.surfaceRight, 0.01f)
        assertEquals(480f, controller.surfaceBottom, 0.01f)

        controller.onDown(20f, 20f, 960f, 250f)
        controller.onUp(cancelled = false)

        controller.syncExternalCursor(100f, 50f)
        assertEquals(140f, controller.cursorOverlayX, 0.01f)
        assertEquals(70f, controller.cursorOverlayY, 0.01f)
        assertEquals(100f to 50f, controller.currentSurfaceCursor())

        controller.syncExternalCursor(-50f, 999f)
        assertEquals(40f, controller.cursorOverlayX, 0.01f)
        assertEquals(480f, controller.cursorOverlayY, 0.01f)
        assertEquals(0f to 460f, controller.currentSurfaceCursor())
    }

    @Test fun snapToEdgeSnapsCollapsedBallToNearestSafeEdge() {
        val controller = FloatingMouseController(metrics, snapToEdge = true).apply {
            updateBounds(
                containerWidth = 1000,
                containerHeight = 500,
                viewportOffsetX = 40f,
                viewportWidth = 920f,
                viewportHeight = 500f,
                defaultRightMarginPx = 60f,
                safeLeftMarginPx = 60f,
                safeRightMarginPx = 60f,
            )
        }
        assertEquals(900f, controller.left, 0.01f)

        // Drag toward left half and release -> snaps to safeLeftMarginPx (60f).
        controller.onDown(20f, 20f, 920f, 200f)
        controller.onMove(300f, 200f)
        controller.onUp(cancelled = false)
        assertEquals(60f, controller.left, 0.01f)

        // Expand, drag cursor/body into right half, then collapse -> snaps to right edge (900f).
        controller.onDown(20f, 20f, 80f, 200f)
        controller.onUp(cancelled = false)
        assertTrue(controller.expanded)

        controller.onDown(20f, 70f, 80f, 220f)
        controller.onMove(780f, 220f)
        controller.onUp(cancelled = false)

        controller.onDown(40f, 90f, controller.left + 40f, controller.top + 90f)
        controller.onUp(cancelled = false)
        assertFalse(controller.expanded)
        assertEquals(900f, controller.left, 0.01f)
    }
}
