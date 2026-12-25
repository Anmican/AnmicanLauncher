/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

internal sealed interface ComponentReadiness {
    val summary: String
    val detail: String? get() = null

    data class Ready(override val summary: String) : ComponentReadiness
    data class Busy(override val summary: String, override val detail: String? = null) : ComponentReadiness
    data class Unavailable(
        override val summary: String,
        override val detail: String? = null,
        val isError: Boolean = false,
    ) : ComponentReadiness
}
