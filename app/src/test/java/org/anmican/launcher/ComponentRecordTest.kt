package org.anmican.launcher

import kotlinx.coroutines.runBlocking
import org.anmican.launcher.components.common.*
import org.anmican.launcher.components.jre.JreDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.jre.toPayload
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.settings.SettingsSerializer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ComponentRecordTest {
    private val passed = ComponentRecord("java", "Java", JreDetails("25", 25), sha256 = "digest",
        probe = ProbeRecord("env", JvmProbeResult("25").toPayload()))

    @Test fun onlyImportedDriversAreRemovable() {
        assertEquals("25", passed.details.version)
        for (source in VulkanSource.entries) {
            val driver = ComponentRecord("driver", "Driver", VulkanDetails(source))
            assertEquals(source, driver.details.source)
            assertEquals(source == VulkanSource.IMPORTED, driver.removable)
        }
    }

    @Test fun operationsAndMissingFilesBlockUseWithoutDiscardingProbe() {
        for (operation in ComponentOperation.entries) {
            val busy = passed.copy(operation = operation)
            assertFalse(busy.canUse("env"))
            assertEquals(passed.probe, busy.probe)
            assertTrue(busy.copy(operation = null).canUse("env"))
        }
        assertFalse(passed.copy(files = FileState.MISSING).canUse("env"))
    }
    @Test fun probeIsBoundToContentAndEnvironment() {
        assertTrue(passed.canUse("env"))
        assertFalse(passed.canUse("new"))
        assertEquals(passed.probe, passed.readFiles { passed }.probe)
        val changed = passed.readFiles { passed.copy(sha256 = "changed") }
        assertNull(changed.probe)
        assertFalse(changed.canUse("env"))
        assertNull(passed.readFiles { error("missing") }.probe)
        assertEquals(CheckState.UNTESTED, changed.effectiveState("env"))
        assertEquals(CheckState.STALE, passed.effectiveState("new"))
    }
    @Test fun readsExistingPolymorphicDetailsWithoutMigration() = runBlocking {
        val json = """
            {
              "jre":{"selectedId":"j","records":[
                {"id":"j","name":"Java","details":{"type":"jre","version":"25","majorVersion":25},
                 "probe":{"outcome":"PASSED","environment":"env","report":"JVM 启动成功，Java 25"}}
              ]},
              "vulkan":{"selectedId":"v","records":[
                {"id":"v","name":"Driver","details":{"type":"vulkan","source":"IMPORTED"},
                 "operation":"CHECKING"}
              ]}
            }
        """.trimIndent()
        val restored = SettingsSerializer.readFrom(json.byteInputStream())
        assertEquals(25, restored.jre.selected?.details?.majorVersion)
        val jre = checkNotNull(restored.jre.selected)
        assertFalse(jre.canUse("env"))
        assertNull(jre.probe)
        assertEquals(VulkanSource.IMPORTED, restored.vulkan.selected?.details?.source)
        assertEquals(ComponentOperation.CHECKING, restored.vulkan.selected?.operation)
    }

    @Test fun typedRecordsAndJournalRoundTrip() = runBlocking {
        val records = ComponentOperation.entries.map { passed.copy(id = it.name, operation = it) }
        val driver = ComponentRecord("system", "System", VulkanDetails(VulkanSource.SYSTEM))
        val settings = SettingsData(jre = JreSettingsData(records, true, records.first().id),
            vulkan = VulkanSettingsData(listOf(driver), true, "system"))
        val output = ByteArrayOutputStream()
        SettingsSerializer.writeTo(settings, output)
        assertEquals(settings, SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray())))
        val encoded = output.toString("UTF-8")
        assertTrue(encoded.contains("\"type\":\"jre\""))
        assertTrue(encoded.contains("\"type\":\"vulkan\""))
        assertFalse(encoded.contains("gameDriver"))
        assertFalse(encoded.contains("driverReport"))
    }
}
