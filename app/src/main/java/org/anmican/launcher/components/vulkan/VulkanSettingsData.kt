/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.serialization.Serializable
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog

@Serializable
data class VulkanDetails(
    val source: VulkanSource,
) : ComponentDetails {
    override val removable get() = source == VulkanSource.IMPORTED
    override fun isProbeCurrent(probe: ProbeRecord) = probe.vulkanCapabilities?.collected == true
}

typealias VulkanRecord = ComponentRecord<VulkanDetails>
typealias VulkanSettingsData = ComponentCatalog<VulkanDetails>

internal typealias VulkanState = ComponentState<VulkanDetails>

internal fun VulkanSettingsData.requireSelected(environment: String): VulkanRecord {
    val record = checkNotNull(selected) { "请选择 Vulkan 驱动" }
    check(record.canUse(environment)) { "请重新检测或选择 Vulkan 驱动" }
    return record
}
