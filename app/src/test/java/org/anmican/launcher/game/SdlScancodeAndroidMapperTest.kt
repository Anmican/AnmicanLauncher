package org.anmican.launcher.game

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdlScancodeAndroidMapperTest {
    @Test fun mapsCanonicalSdlScancodesToAndroidKeyCodes() {
        assertEquals(KeyEvent.KEYCODE_W, SdlScancodeAndroidMapper.toAndroidKeyCode("W"))
        assertEquals(KeyEvent.KEYCODE_SPACE, SdlScancodeAndroidMapper.toAndroidKeyCode("SPACE"))
        assertEquals(KeyEvent.KEYCODE_SHIFT_LEFT, SdlScancodeAndroidMapper.toAndroidKeyCode("SDL_SCANCODE_LSHIFT"))
        assertEquals(KeyEvent.KEYCODE_CTRL_LEFT, SdlScancodeAndroidMapper.toAndroidKeyCode("lctrl"))
        assertEquals(KeyEvent.KEYCODE_ENTER, SdlScancodeAndroidMapper.toAndroidKeyCode("RETURN"))
        assertEquals(KeyEvent.KEYCODE_F5, SdlScancodeAndroidMapper.toAndroidKeyCode("F5"))
        assertEquals(KeyEvent.KEYCODE_NUMPAD_ENTER, SdlScancodeAndroidMapper.toAndroidKeyCode("KP_ENTER"))
        assertNull(SdlScancodeAndroidMapper.toAndroidKeyCode("NONEXISTENT_KEY"))
    }
}
