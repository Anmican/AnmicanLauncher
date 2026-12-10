package org.anmican.overlay.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyNameResolverTest {
    @Test fun resolvesNativeSdlScancodeNamesAndPrefixes() {
        assertEquals(OverlayInputKey.Scancode("SPACE"), KeyNameResolver.resolve("SPACE"))
        assertEquals(OverlayInputKey.Scancode("LSHIFT"), KeyNameResolver.resolve("lshift"))
        assertEquals(OverlayInputKey.Scancode("RETURN"), KeyNameResolver.resolve("SDL_SCANCODE_RETURN"))
        assertEquals(OverlayInputKey.Scancode("F12"), KeyNameResolver.resolve(" sdl_scancode_f12 "))
    }

    @Test fun mapsLegacyGlfwKeyNamesToSdlScancodes() {
        assertEquals(OverlayInputKey.Scancode("W"), KeyNameResolver.resolve("GLFW_KEY_W"))
        assertEquals(OverlayInputKey.Scancode("LSHIFT"), KeyNameResolver.resolve("GLFW_KEY_LEFT_SHIFT"))
        assertEquals(OverlayInputKey.Scancode("LCTRL"), KeyNameResolver.resolve("GLFW_KEY_LEFT_CONTROL"))
        assertEquals(OverlayInputKey.Scancode("RETURN"), KeyNameResolver.resolve("GLFW_KEY_ENTER"))
        assertEquals(OverlayInputKey.Scancode("GRAVE"), KeyNameResolver.resolve("GLFW_KEY_GRAVE_ACCENT"))
        assertEquals(OverlayInputKey.Scancode("KP_ENTER"), KeyNameResolver.resolve("GLFW_KEY_KP_ENTER"))
    }

    @Test fun resolvesMouseButtonsFromGlfwAndSdlAliases() {
        assertEquals(OverlayInputKey.Mouse(MouseButton.LEFT), KeyNameResolver.resolve("GLFW_MOUSE_BUTTON_LEFT"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.LEFT), KeyNameResolver.resolve("GLFW_MOUSE_BUTTON_1"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.RIGHT), KeyNameResolver.resolve("GLFW_MOUSE_BUTTON_RIGHT"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.MIDDLE), KeyNameResolver.resolve("MOUSE_MIDDLE"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.X1), KeyNameResolver.resolve("GLFW_MOUSE_BUTTON_4"))
    }

    @Test fun ignoresUnknownOrBlankKeys() {
        assertNull(KeyNameResolver.resolve(""))
        assertNull(KeyNameResolver.resolve("   "))
        assertNull(KeyNameResolver.resolve("GLFW_KEY_UNKNOWN"))
        assertNull(KeyNameResolver.resolve("GLFW_KEY_NONEXISTENT"))
    }
}
