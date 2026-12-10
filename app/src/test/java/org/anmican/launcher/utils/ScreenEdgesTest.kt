package org.anmican.launcher.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ScreenEdgesTest {
    @Test
    fun nullInsetsUsesBasePadding() {
        assertEquals(
            EdgeInsetsPx(left = 36, top = 24, right = 36, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                insets = null,
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun flatDisplayUsesBasePadding() {
        assertEquals(
            EdgeInsetsPx(left = 36, top = 24, right = 36, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun landscapePunchHoleWithRoundedCornersProtectsOppositeSide() {
        val result = ScreenEdges.launcherPaddingPx(
            cutoutLeftPx = 144,
            cutoutRightPx = 0,
            topLeftRadiusPx = 170,
            topRightRadiusPx = 170,
            bottomLeftRadiusPx = 170,
            bottomRightRadiusPx = 170,
            baseHorizontalPx = 36,
            baseVerticalPx = 24,
        )
        assertEquals(EdgeInsetsPx(left = 180, top = 24, right = 83, bottom = 24), result)
        assertTrue(hypot((170 - result.right).toDouble(), (170 - result.top).toDouble()) <= 170.0)
    }

    @Test
    fun reverseLandscapePunchHoleWithRoundedCornersProtectsOppositeSide() {
        assertEquals(
            EdgeInsetsPx(left = 83, top = 24, right = 180, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                cutoutLeftPx = 0,
                cutoutRightPx = 144,
                topLeftRadiusPx = 170,
                topRightRadiusPx = 170,
                bottomLeftRadiusPx = 170,
                bottomRightRadiusPx = 170,
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun roundedCornerExceedingSmallCutoutPlusBase() {
        assertEquals(
            EdgeInsetsPx(left = 83, top = 24, right = 83, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                cutoutLeftPx = 30,
                topLeftRadiusPx = 170,
                topRightRadiusPx = 170,
                bottomLeftRadiusPx = 170,
                bottomRightRadiusPx = 170,
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun smallRoundedCornerKeepsBaseHorizontalPadding() {
        assertEquals(
            EdgeInsetsPx(left = 36, top = 24, right = 36, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                topLeftRadiusPx = 90,
                topRightRadiusPx = 90,
                bottomLeftRadiusPx = 90,
                bottomRightRadiusPx = 90,
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun asymmetricCornersOnlyPadAffectedEdge() {
        assertEquals(
            EdgeInsetsPx(left = 83, top = 24, right = 36, bottom = 24),
            ScreenEdges.launcherPaddingPx(
                topLeftRadiusPx = 170,
                bottomLeftRadiusPx = 170,
                topRightRadiusPx = 0,
                bottomRightRadiusPx = 0,
                baseHorizontalPx = 36,
                baseVerticalPx = 24,
            ),
        )
    }

    @Test
    fun topCutoutPartiallyAndCompletelyClearsRoundedCorner() {
        val partial = ScreenEdges.launcherPaddingPx(
            cutoutTopPx = 20,
            topLeftRadiusPx = 170,
            baseHorizontalPx = 36,
            baseVerticalPx = 24,
        )
        assertEquals(EdgeInsetsPx(left = 56, top = 44, right = 36, bottom = 24), partial)
        assertTrue(hypot((170 - partial.left).toDouble(), (170 - partial.top).toDouble()) <= 170.0)

        val cleared = ScreenEdges.launcherPaddingPx(
            cutoutTopPx = 150,
            topLeftRadiusPx = 170,
            baseHorizontalPx = 36,
            baseVerticalPx = 24,
        )
        assertEquals(EdgeInsetsPx(left = 36, top = 174, right = 36, bottom = 24), cleared)
    }

    @Test
    fun maxGameSidePaddingEnforcesMinimumFourByThreeAspect() {
        // 2400x1080 -> minWidth = ceil(1080 * 4/3) = 1440 -> maxSide = (2400 - 1440) / 2 = 480
        assertEquals(480, ScreenEdges.maxGameSidePaddingPx(2400, 1080))
        // Portrait or narrower than 4:3 yields 0
        assertEquals(0, ScreenEdges.maxGameSidePaddingPx(1080, 2400))
        assertEquals(0, ScreenEdges.maxGameSidePaddingPx(0, 1080))
    }

    @Test
    fun resolveGameSidePaddingRespectsAutoFixedClampingAndMultiWindow() {
        assertEquals(
            120,
            ScreenEdges.resolveGameSidePaddingPx(
                setting = SidePadding.Auto,
                autoInsetPx = 120,
                windowWidth = 2400,
                windowHeight = 1080,
                isInMultiWindowMode = false,
            ),
        )
        assertEquals(
            480,
            ScreenEdges.resolveGameSidePaddingPx(
                setting = SidePadding.Fixed(900),
                autoInsetPx = 80,
                windowWidth = 2400,
                windowHeight = 1080,
                isInMultiWindowMode = false,
            ),
        )
        assertEquals(
            0,
            ScreenEdges.resolveGameSidePaddingPx(
                setting = SidePadding.Fixed(200),
                autoInsetPx = 120,
                windowWidth = 1200,
                windowHeight = 1080,
                isInMultiWindowMode = false,
            ),
        )
        assertEquals(
            0,
            ScreenEdges.resolveGameSidePaddingPx(
                setting = SidePadding.Fixed(120),
                autoInsetPx = 120,
                windowWidth = 2400,
                windowHeight = 1080,
                isInMultiWindowMode = true,
            ),
        )
    }
}
