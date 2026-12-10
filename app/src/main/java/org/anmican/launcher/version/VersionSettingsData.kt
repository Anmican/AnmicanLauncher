/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import kotlinx.serialization.Serializable

@Serializable
data class VersionSettingsData(
    val gameDirectory: String? = null,
    val selectedInstanceId: String? = null,
    val defaultGameLanguage: String = "zh_cn",
    val autoFillLanguage: Boolean = true,
    val autoFillFullscreen: Boolean = true,
)
