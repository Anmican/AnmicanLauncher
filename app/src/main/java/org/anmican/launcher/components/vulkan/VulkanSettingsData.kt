/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.serialization.Serializable
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog
import org.anmican.launcher.version.metadata.MinecraftVersion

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

internal sealed interface VulkanResolution {
    data class Matched(val record: VulkanRecord, val automatic: Boolean) : VulkanResolution
    data class Failed(val summary: String, val detail: String? = null) : VulkanResolution
}

internal fun VulkanSettingsData.resolveForLaunch(
    environment: String,
    version: MinecraftVersion? = null,
    preferredId: String? = null,
): VulkanResolution {
    if (preferredId != null) {
        val record = records.firstOrNull { it.id == preferredId }
            ?: return VulkanResolution.Failed(appString(R.string.pinned_vulkan_missing))
        if (!record.canUse(environment)) {
            return VulkanResolution.Failed(
                summary = appString(R.string.check_driver),
                detail = appString(R.string.failed_driver_check, record.name),
            )
        }
        if (version != null) {
            val caps = record.probe?.vulkanCapabilities
                ?: return VulkanResolution.Failed(
                    summary = appString(R.string.check_driver),
                    detail = appString(R.string.driver_check_required),
                )
            runCatching { MinecraftVulkanRequirements.check(version, caps) }
                .exceptionOrNull()
                ?.let { error ->
                    return VulkanResolution.Failed(
                        summary = appString(R.string.check_driver),
                        detail = error.message ?: appString(R.string.unsupported_driver, version.toString()),
                    )
                }
        }
        return VulkanResolution.Matched(record, automatic = false)
    }

    val usable = records.filter { it.canUse(environment) }
    if (usable.isEmpty()) {
        return VulkanResolution.Failed(
            summary = appString(R.string.check_driver),
            detail = appString(R.string.select_a_verified_vulkan_driver),
        )
    }
    if (version != null) {
        val candidates = usable.mapNotNull { record ->
            record.probe?.vulkanCapabilities
                ?.let { MinecraftVulkanRequirements.highestCompatibleApiVersion(version, it) }
                ?.let { apiVersion -> record to apiVersion }
        }
        if (candidates.isEmpty()) {
            return VulkanResolution.Failed(
                summary = appString(R.string.check_driver),
                detail = appString(R.string.unsupported_driver, version.toString()),
            )
        }
        val best = candidates.maxWith(
            compareBy(
                { it.second },
                { it.first.details.source.autoPriority },
                { it.first.name },
            )
        )
        return VulkanResolution.Matched(best.first, automatic = true)
    }

    val best = usable.maxWith(
        compareBy(
            { it.maxDeviceApiVersion() },
            { it.details.source.autoPriority },
            { it.name },
        )
    )
    return VulkanResolution.Matched(best, automatic = true)
}

internal fun VulkanSettingsData.requireForLaunch(
    environment: String,
    version: MinecraftVersion? = null,
    preferredId: String? = null,
): VulkanRecord = when (val resolved = resolveForLaunch(environment, version, preferredId)) {
    is VulkanResolution.Matched -> resolved.record
    is VulkanResolution.Failed -> error(listOfNotNull(resolved.summary, resolved.detail).joinToString(": "))
}

private val VulkanSource.autoPriority: Int
    get() = when (this) {
        VulkanSource.IMPORTED -> 2
        VulkanSource.BUNDLED -> 1
        VulkanSource.SYSTEM -> 0
    }

private fun VulkanRecord.maxDeviceApiVersion(): Int =
    probe?.vulkanCapabilities?.devices
        ?.filter { !it.hasError && it.apiVersion ushr 29 == 0 }
        ?.maxOfOrNull { it.apiVersion }
        ?: -1
