/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.view.SurfaceView

/** The backend owns Android callbacks. Rendering geometry and pointer state are shared. */
internal interface GameSurface {
    val view: SurfaceView
    val layer: GameRenderLayer
    val pointer: GamePointerInput
    val isInRelativeMouseMode: Boolean
    fun setStartupInputBlocked(blocked: Boolean)
    fun syncTouchMode(): Boolean = isInRelativeMouseMode
    val touchPassthrough: ((Boolean) -> Unit)? get() = null
}
