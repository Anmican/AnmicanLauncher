/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

internal enum class ActiveBackPath {
    CALLBACK,
    LEGACY,
}

internal object GameBackPolicy {
    const val API_CALLBACK_INTRODUCED = 33
    const val API_CALLBACK_DEFAULT_ON = 36

    fun needsGuidedTest(sdkInt: Int, configured: BackKeyMode): Boolean =
        configured == BackKeyMode.Auto && sdkInt in API_CALLBACK_INTRODUCED until API_CALLBACK_DEFAULT_ON

    fun resolvePath(sdkInt: Int, configured: BackKeyMode): ActiveBackPath {
        if (sdkInt < API_CALLBACK_INTRODUCED) return ActiveBackPath.LEGACY
        return when (configured) {
            BackKeyMode.Legacy -> ActiveBackPath.LEGACY
            BackKeyMode.Callback -> ActiveBackPath.CALLBACK
            BackKeyMode.Auto -> ActiveBackPath.CALLBACK
        }
    }

    fun toSetting(path: ActiveBackPath): BackKeyMode = when (path) {
        ActiveBackPath.CALLBACK -> BackKeyMode.Callback
        ActiveBackPath.LEGACY -> BackKeyMode.Legacy
    }

    fun shouldInterceptBackKey(
        activePath: ActiveBackPath,
        hasLayout: Boolean,
        keyCode: Int,
        backKeyCode: Int,
        isMouseSource: Boolean,
        isFallback: Boolean,
    ): Boolean =
        activePath == ActiveBackPath.LEGACY &&
            hasLayout &&
            keyCode == backKeyCode &&
            !isMouseSource &&
            !isFallback
}
