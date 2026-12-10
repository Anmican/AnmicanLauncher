package org.anmican.overlay.math

import org.anmican.overlay.model.ButtonPosition
import org.anmican.overlay.model.ButtonSize
import org.anmican.overlay.model.JoystickData
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutPlacementMathTest {
    @Test fun resolvesSizesAcrossDpPercentageAndWrapContent() {
        val dpSize = ButtonSize(type = ButtonSize.Type.DP, widthDp = 50f, heightDp = 30f)
        assertEquals(100 to 60, LayoutPlacementMath.resolveSizePx(dpSize, 1920, 1080, density = 2f, wrapW = 10, wrapH = 10))

        val pctSize = ButtonSize(
            type = ButtonSize.Type.PERCENTAGE,
            widthPercentage = 2500,
            heightPercentage = 5000,
            widthReference = ButtonSize.Reference.SCREEN_WIDTH,
            heightReference = ButtonSize.Reference.SCREEN_HEIGHT,
        )
        assertEquals(500 to 500, LayoutPlacementMath.resolveSizePx(pctSize, 2000, 1000, density = 2f, wrapW = 10, wrapH = 10))

        val wrapSize = ButtonSize(type = ButtonSize.Type.WRAP_CONTENT)
        assertEquals(140 to 44, LayoutPlacementMath.resolveSizePx(wrapSize, 2000, 1000, density = 2f, wrapW = 140, wrapH = 44))
    }

    @Test fun resolvesZeroToTenThousandPositionWithinContainerBounds() {
        assertEquals(0 to 0, LayoutPlacementMath.resolvePositionPx(ButtonPosition(0, 0), 1000, 500, 100, 50))
        assertEquals(450 to 225, LayoutPlacementMath.resolvePositionPx(ButtonPosition(5000, 5000), 1000, 500, 100, 50))
        assertEquals(900 to 450, LayoutPlacementMath.resolvePositionPx(ButtonPosition(10000, 10000), 1000, 500, 100, 50))
        assertEquals(900 to 0, LayoutPlacementMath.resolvePositionPx(ButtonPosition(15000, -100), 1000, 500, 100, 50))
    }

    @Test fun resolvesJoystickDiameter() {
        val pctJoy = JoystickData(uuid = "j1", position = ButtonPosition(0, 10000), sizeType = ButtonSize.Type.PERCENTAGE, sizePercentage = 3000)
        assertEquals(300, LayoutPlacementMath.resolveJoystickDiameterPx(pctJoy, containerH = 1000, density = 2f))

        val dpJoy = JoystickData(uuid = "j2", position = ButtonPosition(0, 10000), sizeType = ButtonSize.Type.DP, sizeDp = 120f)
        assertEquals(360, LayoutPlacementMath.resolveJoystickDiameterPx(dpJoy, containerH = 1000, density = 3f))
    }
}
