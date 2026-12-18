package org.anmican.launcher.game

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurtainFrameGateTest {
    @Test fun failedCopyFreesTheSlotAndAReadableCurrentCopyCanComplete() {
        val gate = CurtainFrameGate("launch")
        assertNull(gate.begin(1))
        gate.resume()
        val first = checkNotNull(gate.begin(1))
        assertNull(gate.begin(1))
        assertFalse(gate.complete(first, "launch", 1, readable = false))
        val second = checkNotNull(gate.begin(1))
        assertTrue(gate.complete(second, "launch", 1, readable = true))
    }

    @Test fun aPauseInvalidatesTheCopyWithoutAllowingAnOverlappingCopy() {
        val gate = CurtainFrameGate("launch")
        gate.resume()
        val first = checkNotNull(gate.begin(1))
        gate.pause()
        gate.resume()
        assertNull(gate.begin(1))
        assertFalse(gate.complete(first, "launch", 1, readable = true))
        val current = checkNotNull(gate.begin(1))
        assertTrue(gate.complete(current, "launch", 1, readable = true))
    }

    @Test fun sessionSurfaceAndStopAllInvalidateLateResults() {
        val gate = CurtainFrameGate("launch")
        gate.resume()
        val first = checkNotNull(gate.begin(1))
        assertFalse(gate.complete(first, "launch", 2, readable = true))
        val second = checkNotNull(gate.begin(2))
        assertFalse(gate.complete(second, "other", 2, readable = true))
        val last = checkNotNull(gate.begin(2))
        gate.stop()
        assertTrue(gate.hasPending)
        assertFalse(gate.complete(last, "launch", 2, readable = true))
        assertFalse(gate.hasPending)
        gate.resume()
        assertNull(gate.begin(2))
    }

    @Test fun onlyAUniformNearBlackClearIsRejected() {
        assertFalse(isGameFrameContent(intArrayOf(0xFF040404.toInt(), 0xFF040404.toInt())))
        assertTrue(isGameFrameContent(intArrayOf(0xFF040404.toInt(), 0xFF040405.toInt())))
        assertTrue(isGameFrameContent(intArrayOf(0xFF1A1A22.toInt(), 0xFF1A1A22.toInt())))
    }
}
