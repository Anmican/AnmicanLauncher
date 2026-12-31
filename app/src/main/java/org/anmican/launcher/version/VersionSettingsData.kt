/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import kotlinx.serialization.Serializable
import java.util.Locale

internal fun initialGameLanguage(locale: Locale): String =
    if (locale.language == "zh") "zh_cn" else "en_us"

@Serializable
data class VersionSettingsData(
    val selectedInstanceId: String? = null,
    val defaultGameLanguage: String = initialGameLanguage(Locale.getDefault()),
    val autoFillLanguage: Boolean = true,
    val autoFillFullscreen: Boolean = true,
    val enableSnapshots: Boolean = false,
) {
    // Mojang classifies snapshots, pre-releases and release candidates as "snapshot".
    internal fun allowsVersionType(type: String?): Boolean =
        type == "release" || (enableSnapshots && type == "snapshot")
}
