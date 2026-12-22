/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenProbeTest {
    @Test fun readsScaleAndBothLayersWithoutInventingAMenu() {
        assertEquals(ScreenProbe.State(true, 4, null, null), ScreenProbe.decode("true|4||"))
        val state = ScreenProbe.decode("false|3|mod.Chest,base.Container,base.Screen;mod:box|Load,Overlay")
        assertEquals(ScreenProbe.Layer("mod.Chest", listOf("base.Container", "base.Screen")), state?.screen?.type)
        assertEquals("mod:box", state?.screen?.menuType)
        assertEquals(ScreenProbe.Layer("Load", listOf("Overlay")), state?.overlay)
        assertNull(ScreenProbe.decode("true|4|Menu|")?.screen?.menuType)
        assertNull(ScreenProbe.decode("invalid"))
        assertNull(ScreenProbe.decode("true|0||"))
        assertNull(ScreenProbe.decode("true|2|bad\nvalue|"))
        assertNull(ScreenProbe.decode("true|2|;mod:box|"))
    }
}
