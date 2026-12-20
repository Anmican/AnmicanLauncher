/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import kotlinx.serialization.json.Json
import org.anmican.launcher.settings.InstanceSettingsData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TouchPassthroughSettingsTest {
    @Test
    fun passthroughBelongsOnlyToTheCurrentInstance() {
        val original = Json.decodeFromString<InstanceSettingsData>("{}")
        assertFalse(original.touchPassthrough)
        val enabled = original.copy(touchPassthrough = true)
        val saved = Json.encodeToString(enabled)
        assertEquals("""{"touchPassthrough":true}""", saved)
        assertEquals(enabled, Json.decodeFromString<InstanceSettingsData>(saved))
        assertEquals("{}", Json.encodeToString(enabled.copy(touchPassthrough = false)))
    }
}
