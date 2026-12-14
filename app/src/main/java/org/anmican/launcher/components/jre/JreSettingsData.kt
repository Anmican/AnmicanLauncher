/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import kotlinx.serialization.Serializable
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog

@Serializable
data class JreDetails(
    val version: String? = null, val majorVersion: Int? = null,
) : ComponentDetails {
    override val removable get() = true
    override fun isProbeCurrent(probe: ProbeRecord) = !probe.probedJavaVersion.isNullOrBlank()
}

typealias JreRecord = ComponentRecord<JreDetails>
typealias JreSettingsData = ComponentCatalog<JreDetails>

internal typealias JreState = ComponentState<JreDetails>

internal fun JreSettingsData.requireSelected(environment: String): JreRecord {
    val record = checkNotNull(selected) { appString(R.string.select_a_working_jre_first) }
    check(record.canUse(environment)) { appString(R.string.jre_check_required) }
    return record
}
