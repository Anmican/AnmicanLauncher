/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app.anmican

import org.junit.Assert.assertEquals
import org.junit.Test
import org.libsdl.app.anmican.TouchRouter.Route

class TouchRouterTest {
    private var releases = 0
    private val router = TouchRouter { releases++ }

    @Test fun menusAlwaysUseMouseAndChangingThePreferenceDoesNotInterruptScrolling() {
        assertEquals(Route.MOUSE, router.route(relative = false, down = true))
        router.setEnabled(true, relative = false)
        assertEquals(Route.MOUSE, router.route(relative = false, down = false))
        assertEquals(0, releases)
    }

    @Test fun inventoryCancelsStationaryFingersAndNeverReplaysTheirReleaseAsAClick() {
        router.setEnabled(true, relative = true)
        assertEquals(Route.SDL, router.route(relative = true, down = true))
        router.sync(relative = false)
        router.sync(relative = false)
        assertEquals(2, releases)
        assertEquals(Route.IGNORE, router.route(relative = false, down = false))
        assertEquals(Route.MOUSE, router.route(relative = false, down = true))
        assertEquals(Route.IGNORE, router.route(relative = true, down = false))
        assertEquals(Route.SDL, router.route(relative = true, down = true))
    }

    @Test fun togglingInWorldRequiresANewGestureInEitherDirection() {
        assertEquals(Route.MOUSE, router.route(relative = true, down = true))
        router.setEnabled(true, relative = true)
        assertEquals(Route.IGNORE, router.route(relative = true, down = false))
        assertEquals(Route.SDL, router.route(relative = true, down = true))
        router.setEnabled(false, relative = true)
        assertEquals(Route.IGNORE, router.route(relative = true, down = false))
        assertEquals(Route.MOUSE, router.route(relative = true, down = true))
        assertEquals(2, releases)
    }
}
