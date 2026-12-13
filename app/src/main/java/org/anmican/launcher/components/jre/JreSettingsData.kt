/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.settings.Settings

@Serializable
data class JreDetails(
    val version: String? = null, val majorVersion: Int? = null,
    // Preserve the discriminator of the previously polymorphic settings format.
    val type: String = "jre",
) : ComponentDetails {
    init { require(type == "jre") }
    override val removable get() = true
    override fun isProbeCurrent(probe: ProbeRecord) = !probe.probedJavaVersion.isNullOrBlank()
}

typealias JreRecord = ComponentRecord<JreDetails>
typealias JreSettingsData = ComponentCatalog<JreDetails>

internal typealias JreState = ComponentState<JreDetails>

internal fun jreStore() = ComponentStore(Settings.data.map { it.jre }) { update ->
    Settings.updateData { it.copy(jre = update(it.jre)) }
}
