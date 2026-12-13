/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import android.content.Context
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.components.jre.JreRecord
import org.anmican.launcher.components.vulkan.MinecraftVulkanRequirements
import org.anmican.launcher.components.vulkan.VulkanDriverStorage
import org.anmican.launcher.components.vulkan.VulkanRecord
import org.anmican.launcher.components.vulkan.vulkanCapabilities
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.VulkanDriver

/** The only application entry point for resolving selected components for launch. */
internal object LaunchComponents {
    data class Selection(val jre: JreRecord, val driver: VulkanRecord)

    fun selected(settings: SettingsData, jreId: String, environment: String): Selection {
        val jre = settings.jre.selected
        val driver = settings.vulkan.selected
        if (jre == null || jre.id != jreId || !jre.canUse(environment))
            throw InvalidState(R.string.jre_check_required)
        if (driver == null || !driver.canUse(environment))
            throw InvalidState(R.string.driver_check_required)
        return Selection(jre, driver)
    }

    fun checkForLaunch(
        context: Context, settings: SettingsData, jreId: String,
        minimumJavaVersion: Int,
        version: MinecraftVersion,
    ): RuntimeComponents {
        val selection = selected(settings, jreId, environmentFingerprint(context))
        val storage = (context.applicationContext as AnmicanApplication).jreStorage
        val jre = storage.image(jreId)
        storage.acquireForLaunch(jre, minimumJavaVersion).close()
        val record = selection.driver
        MinecraftVulkanRequirements.check(version, checkNotNull(record.probe?.vulkanCapabilities))
        val driver = VulkanDriverStorage(context.noBackupFilesDir).acquireUse(record.id).use {
            record.details.source.resolveDriver(context, record.id, record.sha256)
        }
        return RuntimeComponents(jreId, record.id, (driver as? VulkanDriver.Custom)?.path)
    }
}
