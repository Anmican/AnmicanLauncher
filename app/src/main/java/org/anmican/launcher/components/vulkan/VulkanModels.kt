/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.serialization.Serializable
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.vulkan.VulkanProbe

@Serializable
enum class VulkanSource { SYSTEM, BUNDLED, IMPORTED }

@Serializable
internal data class ImportedVulkanRecord(
    val id: String,
    val name: String,
    val sha256: String,
    val sizeBytes: Long = 0,
    val importedAt: Long = System.currentTimeMillis(),
)

internal data class VulkanItem(
    val id: String,
    val name: String,
    val source: VulkanSource,
    val sizeBytes: Long = 0,
    val assetPath: String? = null,
    val sha256: String? = null,
    val probeFingerprint: String = "",
    val probeState: ProbeState = ProbeState.Pending,
) {
    val removable: Boolean get() = source == VulkanSource.IMPORTED
    val usable: Boolean get() = probeState is ProbeState.Ready

    val capabilities: VulkanProbe.Caps?
        get() = (probeState as? ProbeState.Ready)?.payload?.vulkanCapabilities
}

internal data class VulkanState(
    val items: List<VulkanItem> = emptyList(),
    val loaded: Boolean = false,
    val syncing: Boolean = true,
    val probingId: String? = null,
    val operating: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
    val operationMessage: String? = null,
) {
    val busy: Boolean get() = syncing || operating || probingId != null
    val idle: Boolean get() = loaded && !busy
}
