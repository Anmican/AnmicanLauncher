/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.probe.ProbeRequest
import org.anmican.launcher.components.common.probe.ProbeResult
import org.anmican.vulkan.VulkanProbe

/** Called only in the disposable component probe process. */
internal object VulkanComponentProbe {
    fun run(
        context: Context,
        id: String,
        source: VulkanSource,
        approvedSha256: String?
    ): ProbeResult {
        val storage = VulkanDriverStorage(context.noBackupFilesDir)
        return storage.acquireUse(id).use {
            val driver = source.resolveDriver(context, id, approvedSha256)
            val caps = VulkanProbe.inspect(context, driver)
            caps.toProbeResult()
        }
    }
}

private val capabilitiesJson = Json { ignoreUnknownKeys = true }

internal fun VulkanProbe.Caps.toProbeResult() = ProbeResult(
    outcome = if (collected) ProbeOutcome.PASSED else ProbeOutcome.FAILED,
    report = "",
    payload = capabilitiesJson.encodeToJsonElement(this).jsonObject,
)

internal val ProbeRecord.vulkanCapabilities: VulkanProbe.Caps?
    get() {
        val data = payload ?: return null
        return try {
            capabilitiesJson.decodeFromJsonElement<VulkanProbe.Caps>(data)
        } catch (_: SerializationException) {
            null
        }
    }

@Parcelize
internal data class VulkanProbeRequest(
    val id: String,
    val source: VulkanSource,
    val sha256: String?
) : ProbeRequest {
    override fun execute(context: Context) =
        VulkanComponentProbe.run(context, id, source, sha256)
}
