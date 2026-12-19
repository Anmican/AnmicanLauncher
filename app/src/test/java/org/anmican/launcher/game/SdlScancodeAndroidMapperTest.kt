package org.anmican.launcher.game

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdlScancodeAndroidMapperTest {
    @Test fun mapsCanonicalAclSdlScancodesCaseSensitively() {
        assertEquals(KeyEvent.KEYCODE_W, SdlScancodeAndroidMapper.toAndroidKeyCode("W"))
        assertEquals(KeyEvent.KEYCODE_SPACE, SdlScancodeAndroidMapper.toAndroidKeyCode("SPACE"))
        assertEquals(KeyEvent.KEYCODE_SHIFT_LEFT, SdlScancodeAndroidMapper.toAndroidKeyCode("LSHIFT"))
        assertEquals(KeyEvent.KEYCODE_CTRL_LEFT, SdlScancodeAndroidMapper.toAndroidKeyCode("LCTRL"))
        assertEquals(KeyEvent.KEYCODE_ENTER, SdlScancodeAndroidMapper.toAndroidKeyCode("RETURN"))
        assertEquals(KeyEvent.KEYCODE_F5, SdlScancodeAndroidMapper.toAndroidKeyCode("F5"))
        assertEquals(KeyEvent.KEYCODE_NUMPAD_ENTER, SdlScancodeAndroidMapper.toAndroidKeyCode("KP_ENTER"))
        assertEquals(KeyEvent.KEYCODE_VOLUME_MUTE, SdlScancodeAndroidMapper.toAndroidKeyCode("MUTE"))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, SdlScancodeAndroidMapper.toAndroidKeyCode("MEDIA_PLAY_PAUSE"))
        assertEquals(KeyEvent.KEYCODE_POWER, SdlScancodeAndroidMapper.toAndroidKeyCode("POWER"))
        assertEquals(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, SdlScancodeAndroidMapper.toAndroidKeyCode("MEDIA_FAST_FORWARD"))
        assertEquals(KeyEvent.KEYCODE_SEARCH, SdlScancodeAndroidMapper.toAndroidKeyCode("AC_SEARCH"))
        assertEquals(KeyEvent.KEYCODE_SOFT_LEFT, SdlScancodeAndroidMapper.toAndroidKeyCode("SOFTLEFT"))
        assertNull(SdlScancodeAndroidMapper.toAndroidKeyCode("lctrl"))
        assertNull(SdlScancodeAndroidMapper.toAndroidKeyCode("SDL_SCANCODE_LSHIFT"))
        assertNull(SdlScancodeAndroidMapper.toAndroidKeyCode("NONEXISTENT_KEY"))
    }
}
