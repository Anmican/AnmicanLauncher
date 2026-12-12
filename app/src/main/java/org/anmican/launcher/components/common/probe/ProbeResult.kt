/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.components.common.ProbeOutcome

@Serializable
internal data class ProbeResult(
    val outcome: ProbeOutcome,
    val report: String,
    val payload: JsonObject? = null,
)
