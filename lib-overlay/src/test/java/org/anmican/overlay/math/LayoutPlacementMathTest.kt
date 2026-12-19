package org.anmican.overlay.math

import org.anmican.overlay.model.AclCoordinateSpace
import org.anmican.overlay.model.AclRelativeAxis
import org.anmican.overlay.model.AclSize
import org.anmican.overlay.model.AclWidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutPlacementMathTest {
    @Test fun resolvesScreenAndGameDualCoordinateRects() {
        val screenRect = ReferenceRectF(0f, 0f, 2400f, 1080f)
        val gameRect = ReferenceRectF(120f, 40f, 2160f, 1000f)

        val screenBtn = AclWidgetLayout(
            space = AclCoordinateSpace.SCREEN,
            x = 0f,
            y = 1f,
            width = AclSize.Dp(50f),
            height = AclSize.Dp(50f),
        )
        assertEquals(
            WidgetBoundsPx(left = 0, top = 980, width = 100, height = 100),
            LayoutPlacementMath.resolveBounds(screenBtn, screenRect, density = 2f, wrapW = 0, wrapH = 0),
        )

        val gameBtn = AclWidgetLayout(
            space = AclCoordinateSpace.GAME,
            x = 0.5f,
            y = 0.5f,
            width = AclSize.Relative(0.1f, AclRelativeAxis.WIDTH),
            height = AclSize.Relative(0.2f, AclRelativeAxis.HEIGHT),
        )
        assertEquals(
            WidgetBoundsPx(left = 1092, top = 440, width = 216, height = 200),
            LayoutPlacementMath.resolveBounds(gameBtn, gameRect, density = 2f, wrapW = 0, wrapH = 0),
        )
    }

    @Test fun wrapsAndClampsOversizedWidgetsToReferenceArea() {
        val ref = ReferenceRectF(100f, 50f, 300f, 200f)
        val wrapLayout = AclWidgetLayout(
            space = AclCoordinateSpace.SCREEN,
            x = 1f,
            y = 0f,
            width = AclSize.Wrap,
            height = AclSize.Wrap,
        )
        assertEquals(
            WidgetBoundsPx(left = 260, top = 50, width = 140, height = 44),
            LayoutPlacementMath.resolveBounds(wrapLayout, ref, density = 2f, wrapW = 140, wrapH = 44),
        )

        val oversized = AclWidgetLayout(
            space = AclCoordinateSpace.SCREEN,
            x = 0.5f,
            y = 0.5f,
            width = AclSize.Dp(500f),
            height = AclSize.Dp(500f),
        )
        assertEquals(
            WidgetBoundsPx(left = 100, top = 50, width = 300, height = 200),
            LayoutPlacementMath.resolveBounds(oversized, ref, density = 2f, wrapW = 0, wrapH = 0),
        )
    }
}
