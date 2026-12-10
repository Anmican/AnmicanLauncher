/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.settings.Settings

@Serializable
data class VulkanDetails(
    val source: VulkanSource,
    // Preserve the discriminator of the previously polymorphic settings format.
    val type: String = "vulkan",
) : ComponentDetails {
    init { require(type == "vulkan") }
    override val removable get() = source == VulkanSource.IMPORTED
    override fun incompatibleReport(report: String) = legacyMissingRequirements.containsMatchIn(report)
}

typealias VulkanRecord = ComponentRecord<VulkanDetails>
typealias VulkanSettingsData = ComponentCatalog<VulkanDetails>

internal typealias VulkanState = ComponentState<VulkanDetails>

internal fun vulkanStore() = ComponentStore(Settings.data.map { it.vulkan }) { update ->
    Settings.updateData { it.copy(vulkan = update(it.vulkan)) }
}

// Reports saved before the probe protocol distinguished missing capabilities.
private val legacyMissingRequirements = Regex("^.*：硬性要求缺 [1-9][0-9]* 项\\n缺少 ")
