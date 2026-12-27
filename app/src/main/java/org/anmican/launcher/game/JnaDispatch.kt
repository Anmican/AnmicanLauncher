/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import java.nio.file.Path
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.utils.writeAtomically

internal object JnaDispatch {
    // JNA 5.14 switched the native ABI from 6.1 to 7.0. JNA checks the minor version itself.
    fun major(version: String): Int {
        val parts = version.substringBefore('-').split('.')
        val minor = parts.getOrNull(1)?.toIntOrNull()
        if (parts.first() == "5" && minor != null) {
            if (minor in 0..13) return 6
            if (minor >= 14) return 7
        }
        throw InvalidInput(R.string.unsupported_jna_version, version)
    }

    fun prepare(context: Context, version: String): Path {
        // JNA checks File.exists() before System.load(), so it needs a real file outside the APK.
        val asset = "jna/${major(version)}/libjnidispatch.so"
        val file = context.codeCacheDir.toPath().resolve(asset)
        file.writeAtomically(context.assets.open(asset).use { it.readBytes() })
        return file.parent
    }
}
