package org.anmican.overlay.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyNameResolverTest {
    @Test fun resolvesCanonicalAclSdlScancodeNames() {
        assertEquals(OverlayInputKey.Scancode("SPACE"), KeyNameResolver.resolve("SPACE"))
        assertEquals(OverlayInputKey.Scancode("LSHIFT"), KeyNameResolver.resolve("LSHIFT"))
        assertEquals(OverlayInputKey.Scancode("RETURN"), KeyNameResolver.resolve("RETURN"))
        assertEquals(OverlayInputKey.Scancode("F12"), KeyNameResolver.resolve("F12"))
        assertEquals(OverlayInputKey.Scancode("F24"), KeyNameResolver.resolve("F24"))
        assertEquals(OverlayInputKey.Scancode("MEDIA_PLAY_PAUSE"), KeyNameResolver.resolve("MEDIA_PLAY_PAUSE"))
    }

    @Test fun resolvesCanonicalAclMouseButtons() {
        assertEquals(OverlayInputKey.Mouse(MouseButton.LEFT), KeyNameResolver.resolve("MOUSE_LEFT"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.RIGHT), KeyNameResolver.resolve("MOUSE_RIGHT"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.MIDDLE), KeyNameResolver.resolve("MOUSE_MIDDLE"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.X1), KeyNameResolver.resolve("MOUSE_X1"))
        assertEquals(OverlayInputKey.Mouse(MouseButton.X2), KeyNameResolver.resolve("MOUSE_X2"))
    }

    @Test fun rejectsLowercasePrefixesGlfwAndLegacyAliases() {
        assertNull(KeyNameResolver.resolve(""))
        assertNull(KeyNameResolver.resolve("   "))
        assertNull(KeyNameResolver.resolve("space"))
        assertNull(KeyNameResolver.resolve("lshift"))
        assertNull(KeyNameResolver.resolve("SDL_SCANCODE_SPACE"))
        assertNull(KeyNameResolver.resolve("GLFW_KEY_W"))
        assertNull(KeyNameResolver.resolve("GLFW_MOUSE_BUTTON_LEFT"))
        assertNull(KeyNameResolver.resolve("MOUSE_1"))
        assertNull(KeyNameResolver.resolve("NONEXISTENT_KEY"))
    }
}
