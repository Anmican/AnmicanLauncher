package org.anmican.launcher.game

import android.view.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GlfwKeysTest {
    @Test fun keyboardAndOverlayShareGlfwKeyValues() {
        assertEquals(87, glfwKey(KeyEvent.KEYCODE_W))
        assertEquals(49, glfwKey(KeyEvent.KEYCODE_1))
        assertEquals(321, glfwKey(KeyEvent.KEYCODE_NUMPAD_1))
        assertEquals(256, glfwKey(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(292, glfwKey(KeyEvent.KEYCODE_F3))
        assertEquals(341, glfwKey(KeyEvent.KEYCODE_CTRL_LEFT))
        assertEquals(345, glfwKey(KeyEvent.KEYCODE_CTRL_RIGHT))
        assertNull(glfwKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(glfwKey(KeyEvent.KEYCODE_BACK))
    }
}
