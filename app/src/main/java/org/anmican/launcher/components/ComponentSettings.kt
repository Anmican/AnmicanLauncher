/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import androidx.datastore.core.DataStoreFactory
import java.io.File
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import org.anmican.launcher.components.common.storage.ComponentStore
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.settings.JsonSettingsSerializer

@Serializable
internal data class ComponentSettingsData(
    val jre: JreSettingsData = JreSettingsData(),
    val vulkan: VulkanSettingsData = VulkanSettingsData(),
)

internal val ComponentSettingsSerializer =
    JsonSettingsSerializer(ComponentSettingsData(), ComponentSettingsData.serializer())

/** Owns the launcher process's catalog for components stored on this device. */
internal class ComponentSettings(directory: File) {
    private val store = DataStoreFactory.create(ComponentSettingsSerializer) {
        directory.resolve("components.json")
    }

    val jre = ComponentStore(store.data.map { it.jre }) { update ->
        store.updateData { it.copy(jre = update(it.jre)) }
    }

    val vulkan = ComponentStore(store.data.map { it.vulkan }) { update ->
        store.updateData { it.copy(vulkan = update(it.vulkan)) }
    }
}
