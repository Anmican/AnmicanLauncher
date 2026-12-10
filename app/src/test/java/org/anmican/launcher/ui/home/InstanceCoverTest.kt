package org.anmican.launcher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstanceCoverTest {
    @Test
    fun landscapeSpecIsDeterministicAndDistinctPerSeed() {
        val first = landscapeSpec("1.21.4-Fabric".hashCode())
        val repeat = landscapeSpec("1.21.4-Fabric".hashCode())
        val other = landscapeSpec("1.20.1-Vanilla".hashCode())

        assertEquals(first, repeat)
        assertNotEquals(first.sunX, other.sunX)
        assertNotEquals(first.treeHeights, other.treeHeights)
        assertEquals(3, first.mountainHeights.size)
        assertTrue(first.mountainHeights.all { it.size == 10 })
    }

    @Test
    fun interpolateLandscapePreservesEndpointsAndMidpoint() {
        val a = landscapeSpec("alpha".hashCode())
        val b = landscapeSpec("beta".hashCode())

        assertEquals(a, interpolateLandscape(a, b, 0f))
        assertEquals(b, interpolateLandscape(a, b, 1f))
        assertEquals(a, interpolateLandscape(a, b, -0.5f))
        assertEquals(b, interpolateLandscape(a, b, 1.5f))

        val mid = interpolateLandscape(a, b, 0.5f)
        assertEquals((a.sunX + b.sunX) / 2f, mid.sunX, 0.0001f)
        assertEquals((a.sunY + b.sunY) / 2f, mid.sunY, 0.0001f)
        assertEquals((a.warmth + b.warmth) / 2f, mid.warmth, 0.0001f)
        a.treeHeights.zip(b.treeHeights).forEachIndexed { idx, (ha, hb) ->
            assertEquals((ha + hb) / 2f, mid.treeHeights[idx], 0.0001f)
        }
        a.mountainHeights.zip(b.mountainHeights).forEachIndexed { layer, (la, lb) ->
            la.zip(lb).forEachIndexed { point, (va, vb) ->
                assertEquals((va + vb) / 2f, mid.mountainHeights[layer][point], 0.0001f)
            }
        }
        a.reflectionOffsets.zip(b.reflectionOffsets).forEachIndexed { idx, (ra, rb) ->
            assertEquals((ra.shift + rb.shift) / 2f, mid.reflectionOffsets[idx].shift, 0.0001f)
            assertEquals((ra.width + rb.width) / 2f, mid.reflectionOffsets[idx].width, 0.0001f)
        }
    }

    @Test
    fun swipeScrollPositionClampsAcrossPagerTransitions() {
        assertEquals(0f, swipeScrollPosition(0, 0f, 0), 0f)
        assertEquals(0f, swipeScrollPosition(0, -0.25f, 3), 0f)
        assertEquals(0.4f, swipeScrollPosition(0, 0.4f, 3), 0.0001f)
        assertEquals(0.6f, swipeScrollPosition(1, -0.4f, 3), 0.0001f)
        assertEquals(2f, swipeScrollPosition(2, 0.3f, 3), 0f)
    }
}
