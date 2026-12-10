package org.anmican.overlay.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HotbarGestureEngineTest {
    @Test fun tapSelectsSlotAndDoubleTapSameSlotSwapsOffhand() {
        val engine = HotbarGestureEngine(doubleTapWindowMs = 300L, longPressTimeoutMs = 420L)

        assertEquals(listOf(HotbarGestureEvent.SelectSlot(3)), engine.onDown(2, 100f, 50f, nowMs = 100L))
        assertTrue(engine.onUp(nowMs = 150L).isEmpty())

        assertEquals(listOf(HotbarGestureEvent.SelectSlot(3)), engine.onDown(2, 102f, 52f, nowMs = 320L))
        assertEquals(listOf(HotbarGestureEvent.SwapOffhand), engine.onUp(nowMs = 360L))

        // Next tap on same slot starts a fresh window rather than chaining another offhand
        assertEquals(listOf(HotbarGestureEvent.SelectSlot(3)), engine.onDown(2, 100f, 50f, nowMs = 420L))
        assertTrue(engine.onUp(nowMs = 460L).isEmpty())
    }

    @Test fun tappingDifferentSlotsDoesNotTriggerOffhand() {
        val engine = HotbarGestureEngine(doubleTapWindowMs = 300L)

        engine.onDown(0, 10f, 10f, nowMs = 100L)
        engine.onUp(nowMs = 140L)

        assertEquals(listOf(HotbarGestureEvent.SelectSlot(2)), engine.onDown(1, 60f, 10f, nowMs = 240L))
        assertTrue(engine.onUp(nowMs = 280L).isEmpty())
    }

    @Test fun slidingAcrossSlotsSelectsLiveAndCancelsLongPress() {
        val engine = HotbarGestureEngine(longPressTimeoutMs = 420L)

        assertEquals(listOf(HotbarGestureEvent.SelectSlot(1)), engine.onDown(0, 10f, 10f, nowMs = 100L))
        assertEquals(listOf(HotbarGestureEvent.SelectSlot(2)), engine.onMove(1, 70f, 10f, moveSlopPx = 8f))
        assertEquals(listOf(HotbarGestureEvent.SelectSlot(3)), engine.onMove(2, 130f, 10f, moveSlopPx = 8f))
        assertTrue(engine.onLongPressTimeout().isEmpty())
        assertTrue(engine.onUp(nowMs = 600L).isEmpty())
    }

    @Test fun stationaryLongPressDropsItemAndSuppressesDoubleTap() {
        val engine = HotbarGestureEngine(doubleTapWindowMs = 300L, longPressTimeoutMs = 420L)

        // First quick tap
        engine.onDown(4, 200f, 20f, nowMs = 100L)
        engine.onUp(nowMs = 140L)

        // Second press held stationary until long-press fires
        engine.onDown(4, 200f, 20f, nowMs = 220L)
        assertEquals(listOf(HotbarGestureEvent.DropItem), engine.onLongPressTimeout())
        assertTrue(engine.onUp(nowMs = 680L).isEmpty())
    }

    @Test fun movingBeyondSlopCancelsLongPressEvenInsideSameSlot() {
        val engine = HotbarGestureEngine()

        engine.onDown(0, 10f, 10f, nowMs = 100L)
        assertTrue(engine.onMove(0, 30f, 10f, moveSlopPx = 8f).isEmpty())
        assertTrue(engine.onLongPressTimeout().isEmpty())
    }
}
