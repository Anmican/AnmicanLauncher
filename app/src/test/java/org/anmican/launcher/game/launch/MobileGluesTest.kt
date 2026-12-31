package org.anmican.launcher.game.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MobileGluesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun resolvesOnlyPluginLocalLibrariesInGlThenEglOrder() {
        val dir = temporary.root.absolutePath
        val gl = temporary.newFile("libmobileglues.so").absolutePath
        val declaration = "MobileGlues:libmobileglues.so:libmobileglues.so"
        assertEquals(GlRenderer(gl, gl), MobileGlues.parseRenderer(dir, declaration))
        val separate = "MobileGlues:libmobileglues.so:libegl.so"
        assertNull(MobileGlues.parseRenderer(dir, separate))
        val egl = temporary.newFile("libegl.so").absolutePath
        assertEquals(GlRenderer(gl, egl), MobileGlues.parseRenderer(dir, separate))
        assertNull(MobileGlues.parseRenderer(dir, "MobileGlues:libegl.so"))
        assertNull(MobileGlues.parseRenderer(dir, "MobileGlues:./libegl.so:libegl.so"))
    }
}
