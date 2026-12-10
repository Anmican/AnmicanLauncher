package org.anmican.launcher.components

import org.anmican.launcher.components.common.ComponentRecord

import org.anmican.launcher.components.common.storage.ComponentStore

import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.vulkan.VulkanDetails

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.settings.SettingsData
import org.junit.Assert.assertEquals
import org.junit.Test

class ComponentCatalogFlowTest {
    @Test fun readFailurePropagates() = runBlocking {
        val failure = java.io.IOException("failed")
        val source = kotlinx.coroutines.flow.flow<SettingsData> { throw failure }
        val result = runCatching { ComponentStore(source.map { it.jre }) {}.data.toList() }
        org.junit.Assert.assertSame(failure, result.exceptionOrNull())
    }

    @Test fun catalogsIgnoreChangesToOtherSettings() = runBlocking {
        fun snapshot(id: String): SettingsData {
            val jre = ComponentRecord("j$id", id, JreDetails())
            val driver = ComponentRecord("v$id", id, VulkanDetails(VulkanSource.IMPORTED))
            return SettingsData(
                jre = JreSettingsData(listOf(jre), selectedId = jre.id),
                vulkan = VulkanSettingsData(listOf(driver), selectedId = driver.id),
            )
        }
        val a = snapshot("1")
        val b = snapshot("2")
        val results = flowOf(
            a,
            a.copy(version = a.version.copy(selectedInstanceId = "other")),
            a.copy(jre = b.jre),
            b,
            b,
        )
        val java = ComponentStore(results.map { it.jre }) {}.data.toList()
        val drivers = ComponentStore(results.map { it.vulkan }) {}.data.toList()
        assertEquals(listOf("j1", "j2"), java.map { it.selected?.id })
        assertEquals(listOf("v1", "v2"), drivers.map { it.selected?.id })
    }
}
