/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.parcelize.Parcelize
import org.anmican.launcher.components.common.probe.ProbeRequest
import android.content.Context
import org.anmican.launcher.components.common.ProbeOutcome
import org.anmican.launcher.components.common.probe.ProbeResult
import org.anmican.vulkan.VulkanProbe

/** Called only in the disposable component probe process. */
internal object VulkanComponentProbe {
    fun run(context: Context, id: String, source: VulkanSource, approvedSha256: String?): ProbeResult {
        val storage = VulkanDriverStorage(context.noBackupFilesDir)
        return storage.acquireUse(id).use {
            if (source != VulkanSource.SYSTEM) {
                checkNotNull(approvedSha256) { "请先确认要检测的 Vulkan 驱动" }
            }
            val driver = source.resolveDriver(context, id, approvedSha256)
            val caps = VulkanProbe.inspect(context, driver)
            caps.toProbeResult()
        }
    }
}

internal fun VulkanProbe.Caps.toProbeResult(): ProbeResult {
    val outcome = when {
        error.isNotEmpty() -> ProbeOutcome.FAILED
        missingRequired.isNotEmpty() -> ProbeOutcome.INCOMPATIBLE
        ok -> ProbeOutcome.PASSED
        else -> ProbeOutcome.FAILED
    }
    return ProbeResult(outcome, report())
}

@Parcelize
internal data class VulkanProbeRequest(val id: String, val source: VulkanSource, val sha256: String?) : ProbeRequest {
    override fun execute(context: Context) =
        VulkanComponentProbe.run(context, id, source, sha256)
}
