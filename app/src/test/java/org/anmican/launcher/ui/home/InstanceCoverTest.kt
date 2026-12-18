package org.anmican.launcher.ui.home

import org.anmican.launcher.ui.landscape.LandscapeViewport
import org.anmican.launcher.ui.landscape.landscapeTile
import org.anmican.launcher.ui.landscape.mountainKnot
import org.anmican.launcher.ui.landscape.landscapeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstanceCoverTest {
    @Test
    fun launchWaitsForPagerAndTheMatchingGate() {
        assertTrue(isPagerLaunchPending(true, 0, 0, "first", "first"))
        assertTrue(isPagerLaunchPending(false, 1, 0, "first", "first"))
        assertTrue(isPagerLaunchPending(false, 1, 1, "second", "first"))
        assertTrue(isPagerLaunchPending(false, 1, 1, "second", null))
        assertFalse(isPagerLaunchPending(false, 1, 1, "second", "second"))
    }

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
    fun viewportExpansionKeepsTheSameWorldCenterAndPixelScale() {
        val square = LandscapeViewport(256f, 256f)
        val wide = LandscapeViewport(768f, 256f)
        val portrait = LandscapeViewport(112f, 256f)

        assertEquals(0f, square.left, 0.0001f)
        assertEquals(128f, square.right, 0.0001f)
        assertEquals(-128f, wide.left, 0.0001f)
        assertEquals(256f, wide.right, 0.0001f)
        assertEquals(36f, portrait.left, 0.0001f)
        assertEquals(92f, portrait.right, 0.0001f)

        for (viewport in listOf(square, wide, portrait, LandscapeViewport(1024f, 512f))) {
            assertEquals(viewport.width / 2f, viewport.screenX(64f), 0.0001f)
            assertEquals(12f * viewport.scale, viewport.screenX(76f) - viewport.screenX(64f), 0.0001f)
        }
    }

    @Test
    fun worldTilesAreStableRegardlessOfTheOrderTheyAreVisited() {
        val scene = landscapeSpec(71)
        val west = landscapeTile(scene, -1)
        val center = landscapeTile(scene, 0)
        val east = landscapeTile(scene, 1)
        landscapeTile(scene, -4)
        landscapeTile(scene, 7)

        assertEquals(west, landscapeTile(landscapeSpec(71), -1))
        assertEquals(center, landscapeTile(scene, 0))
        assertEquals(east, landscapeTile(landscapeSpec(71), 1))
        assertNotEquals(west.clouds, east.clouds)
        assertNotEquals(east.trees, landscapeTile(landscapeSpec(72), 1).trees)
        assertEquals(scene.clouds, center.clouds)
        assertEquals(scene.ripples, center.ripples)
        assertTrue(east.trees.all { it.x in 0 until 128 && it.height in 24f..47f })
    }

    @Test
    fun expandedRidgesUseTheSameGlobalKnotsAtEitherEdgeOfTheCenterTile() {
        val scene = landscapeSpec(71)
        val center = landscapeTile(scene, 0)
        val west = landscapeTile(scene, -1)
        val east = landscapeTile(scene, 1)
        for (layer in scene.mountainHeights.indices) {
            for (step in center.mountainRidges[layer].indices) {
                val x = step * 2
                val knot = x / 16
                val heights = scene.mountainHeights[layer]
                val ridge = heights[knot] + (heights[knot + 1] - heights[knot]) * (x % 16 / 16f)
                assertEquals(ridge - scene.mountainJitters[layer][step], center.mountainRidges[layer][step], 0.0001f)
            }
            val westStart = mountainKnot(scene, layer, -1)
            val westEnd = scene.mountainHeights[layer].first()
            val westRidge = westStart + (westEnd - westStart) * (14f / 16f)
            val eastRidge = scene.mountainHeights[layer][8]
            assertTrue(west.mountainRidges[layer].last() in (westRidge - 2f)..westRidge)
            assertTrue(east.mountainRidges[layer].first() in (eastRidge - 2f)..eastRidge)
        }
        assertTrue(west.shoreline.last() in (center.shoreline.first() - 2f)..(center.shoreline.first() + 2f))
        assertEquals(128f, east.shoreline.first(), 0.0001f)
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
