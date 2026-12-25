/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.version.metadata.MinecraftVersion

internal sealed interface VulkanResolution {
    data class Matched(val item: VulkanItem, val automatic: Boolean) : VulkanResolution
    data class Failed(val summary: String, val detail: String? = null) : VulkanResolution
}

internal fun VulkanState.resolveForLaunch(
    version: MinecraftVersion? = null,
    preferredId: String? = null,
): VulkanResolution = items.resolveForLaunch(version, preferredId)

internal fun List<VulkanItem>.resolveForLaunch(
    version: MinecraftVersion? = null,
    preferredId: String? = null,
): VulkanResolution {
    if (preferredId != null) {
        val item = firstOrNull { it.id == preferredId }
            ?: return VulkanResolution.Failed(appString(R.string.pinned_vulkan_missing))
        if (!item.usable) {
            return VulkanResolution.Failed(
                summary = appString(R.string.driver_unavailable),
                detail = (item.probeState as? ProbeState.Failed)?.reason
                    ?: (item.probeState as? ProbeState.Missing)?.reason
                    ?: appString(R.string.failed_driver_check, item.name),
            )
        }
        if (version != null) {
            val caps = item.capabilities
                ?: return VulkanResolution.Failed(
                    summary = appString(R.string.driver_unavailable),
                    detail = appString(R.string.driver_check_required),
                )
            runCatching { MinecraftVulkanRequirements.check(version, caps) }
                .exceptionOrNull()
                ?.let { error ->
                    return VulkanResolution.Failed(
                        summary = appString(R.string.driver_incompatible),
                        detail = error.message ?: appString(R.string.unsupported_driver, version.toString()),
                    )
                }
        }
        return VulkanResolution.Matched(item, automatic = false)
    }

    val usable = filter { it.usable }
    if (usable.isEmpty()) {
        return VulkanResolution.Failed(
            summary = appString(R.string.no_usable_driver),
            detail = appString(R.string.select_a_verified_vulkan_driver),
        )
    }
    if (version != null) {
        val candidates = usable.mapNotNull { item ->
            item.capabilities
                ?.let { MinecraftVulkanRequirements.highestCompatibleApiVersion(version, it) }
                ?.let { apiVersion -> item to apiVersion }
        }
        if (candidates.isEmpty()) {
            return VulkanResolution.Failed(
                summary = appString(R.string.driver_incompatible),
                detail = appString(R.string.unsupported_driver, version.toString()),
            )
        }
        val best = candidates.maxWith(
            compareBy(
                { it.second },
                { it.first.source.autoPriority },
                { it.first.name },
            )
        )
        return VulkanResolution.Matched(best.first, automatic = true)
    }

    val best = usable.maxWith(
        compareBy(
            { it.maxDeviceApiVersion() },
            { it.source.autoPriority },
            { it.name },
        )
    )
    return VulkanResolution.Matched(best, automatic = true)
}

internal fun VulkanState.requireForLaunch(
    version: MinecraftVersion? = null,
    preferredId: String? = null,
): VulkanItem = when (val resolved = resolveForLaunch(version, preferredId)) {
    is VulkanResolution.Matched -> resolved.item
    is VulkanResolution.Failed -> error(listOfNotNull(resolved.summary, resolved.detail).joinToString(": "))
}

internal fun VulkanState.launchReadiness(
    version: MinecraftVersion?,
    preferredId: String? = null,
): ComponentReadiness = when {
    syncing -> ComponentReadiness.Busy(appString(R.string.blocker_vulkan_initializing), progress)
    !loaded -> ComponentReadiness.Unavailable(appString(R.string.blocker_vulkan_init_failed), error, isError = true)
    operating -> ComponentReadiness.Busy(appString(R.string.blocker_vulkan_operating), progress)
    probingId != null || items.any { it.probeState is ProbeState.Pending } ->
        ComponentReadiness.Busy(appString(R.string.blocker_vulkan_probing), progress)
    else -> when (val resolved = resolveForLaunch(version, preferredId)) {
        is VulkanResolution.Matched -> ComponentReadiness.Ready(
            if (resolved.automatic) appString(R.string.auto_selected_component, resolved.item.name)
            else resolved.item.name
        )
        is VulkanResolution.Failed -> ComponentReadiness.Unavailable(resolved.summary, resolved.detail)
    }
}

private val VulkanSource.autoPriority: Int
    get() = when (this) {
        VulkanSource.IMPORTED -> 2
        VulkanSource.BUNDLED -> 1
        VulkanSource.SYSTEM -> 0
    }

private fun VulkanItem.maxDeviceApiVersion(): Int =
    capabilities?.devices
        ?.filter { !it.hasError && it.apiVersion ushr 29 == 0 }
        ?.maxOfOrNull { it.apiVersion }
        ?: -1
