/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import kotlinx.serialization.Serializable
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.VulkanDriver

/** Describes where the launcher's component file comes from. */
@Serializable
enum class VulkanSource {
    SYSTEM, BUNDLED, IMPORTED;

    /** Verify the resolved binary against the digest approved for probing. */
    internal fun resolveDriver(
        context: Context,
        componentId: String,
        approvedSha256: String?,
    ): VulkanDriver = when (this) {
        SYSTEM -> VulkanDriver.System
        BUNDLED -> {
            val bundled = BundledVulkanDriver.require(context)
            approvedSha256 ?: throw InvalidState(R.string.confirm_driver)
            checkApprovedDigest(bundled.inspect().sha256, approvedSha256)
            VulkanDriver.Custom(bundled.linkerPath)
        }
        IMPORTED -> {
            val file = VulkanDriverStorage(context.noBackupFilesDir).file(componentId).canonicalFile
            if (!file.isFile) throw InvalidState(R.string.vulkan_driver_file_missing)
            approvedSha256 ?: throw InvalidState(R.string.confirm_driver)
            checkApprovedDigest(DriverBinary.sha256(file), approvedSha256)
            VulkanDriver.Custom(file)
        }
    }

    private fun checkApprovedDigest(actual: String, approved: String) {
        if (actual != approved) throw InvalidState(R.string.driver_changed)
    }
}
