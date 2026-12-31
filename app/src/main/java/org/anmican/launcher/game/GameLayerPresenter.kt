/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.graphics.Rect
import android.os.Build
import android.view.Surface
import android.view.SurfaceControl

/** Applies [ViewportTransform] geometry to the game [SurfaceControl] across API 30–32 and 33+. */
internal object GameLayerPresenter {
    fun configureLayer(
        tx: SurfaceControl.Transaction,
        layer: SurfaceControl,
        viewport: ViewportTransform,
    ) {
        tx.setBufferSize(layer, viewport.renderWidth, viewport.renderHeight)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            tx.setPosition(layer, viewport.displayOffsetX, viewport.displayOffsetY)
                .setScale(layer, viewport.displayScale, viewport.displayScale)
                .setCrop(layer, Rect(0, 0, viewport.renderWidth, viewport.renderHeight))
        } else {
            val rect = viewport.displayRectInSurfaceInt()
            @Suppress("DEPRECATION")
            tx.setGeometry(
                layer,
                null,
                Rect(rect.left, rect.top, rect.right, rect.bottom),
                Surface.ROTATION_0,
            )
        }
    }
}
