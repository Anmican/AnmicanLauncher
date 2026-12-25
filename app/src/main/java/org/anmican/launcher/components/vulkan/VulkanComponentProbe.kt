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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.components.probe.ProbeRequest
import org.anmican.vulkan.VulkanProbe

/** Called only in the disposable component probe process. */
internal object VulkanComponentProbe {
    fun run(
        context: Context,
        id: String,
        source: VulkanSource,
        assetPath: String?,
        approvedSha256: String?,
    ): JsonObject {
        val repository = VulkanRepository.forContext(context)
        val driver = repository.resolveDriver(context, source, id, assetPath, approvedSha256)
        val caps = VulkanProbe.inspect(context, driver)
        check(caps.collected) { caps.report(context) }
        return caps.toPayload()
    }
}

private val capabilitiesJson = Json { ignoreUnknownKeys = true }

internal fun VulkanProbe.Caps.toPayload(): JsonObject = capabilitiesJson.encodeToJsonElement(this).jsonObject

internal val JsonObject.vulkanCapabilities: VulkanProbe.Caps?
    get() = try {
        capabilitiesJson.decodeFromJsonElement<VulkanProbe.Caps>(this)
    } catch (_: SerializationException) {
        null
    }

@Parcelize
internal data class VulkanProbeRequest(
    val id: String,
    val source: VulkanSource,
    val assetPath: String? = null,
    val sha256: String? = null,
) : ProbeRequest {
    override fun execute(context: Context): JsonObject =
        VulkanComponentProbe.run(context, id, source, assetPath, sha256)
}
