/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import android.content.Context
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.components.jre.JreRecord
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.utils.environmentFingerprint
import org.anmican.launcher.components.vulkan.VulkanRecord

/** The only application entry point for resolving selected components for launch. */
internal object LaunchComponents {
    data class Selection(val jre: JreRecord, val driver: VulkanRecord)

    fun selected(settings: SettingsData, jreId: String, environment: String): Selection {
        val jre = settings.jre.selected
        val driver = settings.vulkan.selected
        check(jre != null && jre.id == jreId && jre.canUse(environment)) { "所选 JRE 尚未通过有效检测" }
        check(driver != null && driver.canUse(environment)) { "所选 Vulkan 驱动尚未通过有效检测" }
        return Selection(jre, driver)
    }

    fun checkForLaunch(
        context: Context, settings: SettingsData, jreId: String,
        minimumJavaVersion: Int
    ): RuntimeComponents {
        val selection = selected(settings, jreId, environmentFingerprint(context))
        val storage = (context.applicationContext as AnmicanApplication).jreStorage
        val jre = storage.image(jreId)
        storage.acquireForLaunch(jre, minimumJavaVersion).close()
        return RuntimeComponents(jreId, selection.driver.id, selection.driver.details.source)
    }
}
