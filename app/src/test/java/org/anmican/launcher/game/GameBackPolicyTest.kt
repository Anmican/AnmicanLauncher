package org.anmican.launcher.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameBackPolicyTest {
    @Test fun guidedTestOnlyRunsForAutoOnAndroid13To15() {
        for (sdk in 30..32) {
            assertFalse(GameBackPolicy.needsGuidedTest(sdk, BackKeyMode.Auto))
        }
        for (sdk in 33..35) {
            assertTrue(GameBackPolicy.needsGuidedTest(sdk, BackKeyMode.Auto))
            assertFalse(GameBackPolicy.needsGuidedTest(sdk, BackKeyMode.Callback))
            assertFalse(GameBackPolicy.needsGuidedTest(sdk, BackKeyMode.Legacy))
        }
        for (sdk in 36..37) {
            assertFalse(GameBackPolicy.needsGuidedTest(sdk, BackKeyMode.Auto))
        }
    }

    @Test fun resolvesSinglePathWithoutAmbiguity() {
        assertEquals(ActiveBackPath.LEGACY, GameBackPolicy.resolvePath(30, BackKeyMode.Auto))
        assertEquals(ActiveBackPath.LEGACY, GameBackPolicy.resolvePath(32, BackKeyMode.Callback))

        assertEquals(ActiveBackPath.CALLBACK, GameBackPolicy.resolvePath(34, BackKeyMode.Auto))
        assertEquals(ActiveBackPath.LEGACY, GameBackPolicy.resolvePath(34, BackKeyMode.Legacy))
        assertEquals(ActiveBackPath.CALLBACK, GameBackPolicy.resolvePath(34, BackKeyMode.Callback))

        assertEquals(ActiveBackPath.CALLBACK, GameBackPolicy.resolvePath(37, BackKeyMode.Auto))
        assertEquals(ActiveBackPath.LEGACY, GameBackPolicy.resolvePath(37, BackKeyMode.Legacy))
    }

    @Test fun interceptsBackKeyOnlyWhenLegacyPathIsActive() {
        assertFalse(
            GameBackPolicy.shouldInterceptBackKey(
                activePath = ActiveBackPath.CALLBACK,
                hasLayout = true,
                keyCode = 4,
                backKeyCode = 4,
                isMouseSource = false,
                isFallback = false,
            )
        )
        assertTrue(
            GameBackPolicy.shouldInterceptBackKey(
                activePath = ActiveBackPath.LEGACY,
                hasLayout = true,
                keyCode = 4,
                backKeyCode = 4,
                isMouseSource = false,
                isFallback = false,
            )
        )
        assertFalse(
            GameBackPolicy.shouldInterceptBackKey(
                activePath = ActiveBackPath.LEGACY,
                hasLayout = true,
                keyCode = 4,
                backKeyCode = 4,
                isMouseSource = true,
                isFallback = false,
            )
        )
        assertFalse(
            GameBackPolicy.shouldInterceptBackKey(
                activePath = ActiveBackPath.LEGACY,
                hasLayout = true,
                keyCode = 4,
                backKeyCode = 4,
                isMouseSource = false,
                isFallback = true,
            )
        )
    }
}
