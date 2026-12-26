/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.os.SystemClock
import android.util.Log

internal fun startupTrace(sessionId: String, event: String, elapsedMs: Long = SystemClock.elapsedRealtime()) {
    Log.i("AnmicanStartup", "[startup] session=$sessionId elapsedMs=$elapsedMs $event")
}
