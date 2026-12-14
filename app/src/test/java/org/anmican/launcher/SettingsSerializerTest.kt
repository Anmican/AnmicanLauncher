package org.anmican.launcher

import androidx.datastore.core.CorruptionException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.game.DisplayTuning
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.MemoryPolicy
import org.anmican.launcher.game.PreTouchPolicy
import org.anmican.launcher.game.RuntimeGameSettingsData
import org.anmican.launcher.game.TouchInput
import org.anmican.launcher.game.effectiveRenderScale
import org.anmican.launcher.game.effectiveTouchHoldMs
import org.anmican.launcher.game.effectiveTouchLookSensitivity
import org.anmican.launcher.game.effectiveTouchMenuScrollSpeed
import org.anmican.launcher.settings.RuntimeGameSettingsSerializer
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.settings.SettingsSerializer
import org.junit.Assert.*
import org.junit.Test

class SettingsSerializerTest : StringResourceTest() {
    @Test fun preservesPolymorphicAndComplexSettingsAcrossSerialization() = runBlocking {
        val accounts = AccountCatalog().saveOffline(null, "玩家测试").saveOffline(null, "Other")
        val base = SettingsData(
            account = accounts.select(accounts.entries.last().id),
            game = GameSettingsData(memory = MemoryPolicy.Fixed(3072), preTouch = PreTouchPolicy.Off),
        )
        for (driver in VulkanSource.entries) {
            val settings = base.copy(
                vulkan = VulkanSettingsData(
                    selectedId = "driver-1",
                    records = listOf(
                        ComponentRecord(
                            id = "driver-1",
                            name = "libvulkan_freedreno.so",
                            details = VulkanDetails(driver),
                            sha256 = "a".repeat(64),
                        ),
                    ),
                ),
            )
            val output = ByteArrayOutputStream()
            SettingsSerializer.writeTo(settings, output)
            assertEquals(settings, SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray())))
        }
    }

    @Test fun unknownFieldsFallBackToDefaultsAndLeaveDriverUnselected() = runBlocking {
        val settings = read("""{"futureField":true}""")
        assertEquals(SettingsData(), settings)
        assertNull(settings.vulkan.selected)
    }

    @Test fun explicitlyConfiguredZeroSurvivesSerialization() = runBlocking {
        val settings = SettingsData(game = GameSettingsData(sidePaddingPx = 0))
        val output = ByteArrayOutputStream()
        SettingsSerializer.writeTo(settings, output)
        val restored = SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
        assertEquals(0, restored.game.sidePaddingPx)
        assertEquals(0, read("""{"game":{"sidePaddingPx":0}}""").game.sidePaddingPx)
    }

    @Test fun corruptOrUnknownDriverConfigurationDoesNotSilentlyChangeDrivers() = runBlocking {
        for (json in listOf("invalid json", """{"vulkan":{"records":[{"id":"bad","name":"bad","details":{"type":"vulkan","source":"UNKNOWN_DRIVER"}}]}}""")) {
            try {
                read(json)
                fail("Expected a configuration corruption error")
            } catch (_: CorruptionException) { /* Fail closed, do not pick Turnip. */ }
        }
    }

    @Test fun settingsAndRuntimeGameSettingsStaySeparated() = runBlocking {
        val settingsOutput = ByteArrayOutputStream()
        SettingsSerializer.writeTo(SettingsData(), settingsOutput)
        val root = Json.parseToJsonElement(settingsOutput.toString("UTF-8")).jsonObject
        assertEquals(setOf("account", "download", "version", "jre", "vulkan", "game"), root.keys)

        val gameKeys = root.getValue("game").jsonObject.keys
        val runtimeDescriptor = RuntimeGameSettingsData.serializer().descriptor
        val runtimeKeys = (0 until runtimeDescriptor.elementsCount)
            .mapTo(mutableSetOf()) { runtimeDescriptor.getElementName(it) }
        assertTrue(runtimeKeys.isNotEmpty())
        assertTrue((gameKeys intersect runtimeKeys).isEmpty())
    }

    @Test fun obsoletePlayerNameDoesNotCreateAnAccount() = runBlocking {
        val settings = read("""{"playerName":"Existing"}""")
        assertTrue(settings.account.entries.isEmpty())
        assertNull(settings.account.selectedId)
    }

    @Test fun runtimeSettingsLoadsEmptyAndUnknownFieldsWithDefaults() = runBlocking {
        val defaults = RuntimeGameSettingsData()
        assertEquals(defaults, RuntimeGameSettingsSerializer.readFrom("{}".byteInputStream()))
        assertEquals(
            defaults,
            RuntimeGameSettingsSerializer.readFrom("""{"legacyRemovedField":true}""".byteInputStream()),
        )
    }

    @Test fun touchTuningClampsOutOfRangeAndNonFiniteValues() {
        val low = RuntimeGameSettingsData(
            touchHoldMs = TouchInput.holdMsRange.first - 1,
            touchLookSensitivity = TouchInput.lookSensitivityRange.start - 0.1f,
            touchMenuScrollSpeed = TouchInput.menuScrollSpeedRange.start - 0.1f,
        )
        assertEquals(TouchInput.holdMsRange.first, low.effectiveTouchHoldMs)
        assertEquals(TouchInput.lookSensitivityRange.start, low.effectiveTouchLookSensitivity, 0.0001f)
        assertEquals(TouchInput.menuScrollSpeedRange.start, low.effectiveTouchMenuScrollSpeed, 0.0001f)

        val high = RuntimeGameSettingsData(
            touchHoldMs = TouchInput.holdMsRange.last + 1,
            touchLookSensitivity = TouchInput.lookSensitivityRange.endInclusive + 1f,
            touchMenuScrollSpeed = TouchInput.menuScrollSpeedRange.endInclusive + 1f,
        )
        assertEquals(TouchInput.holdMsRange.last, high.effectiveTouchHoldMs)
        assertEquals(TouchInput.lookSensitivityRange.endInclusive, high.effectiveTouchLookSensitivity, 0.0001f)
        assertEquals(TouchInput.menuScrollSpeedRange.endInclusive, high.effectiveTouchMenuScrollSpeed, 0.0001f)

        val nonFinite = RuntimeGameSettingsData(touchLookSensitivity = Float.NaN, touchMenuScrollSpeed = Float.POSITIVE_INFINITY)
        assertEquals(TouchInput.DEFAULT_LOOK_SENSITIVITY, nonFinite.effectiveTouchLookSensitivity, 0.0001f)
        assertEquals(TouchInput.DEFAULT_MENU_SCROLL_SPEED, nonFinite.effectiveTouchMenuScrollSpeed, 0.0001f)
    }

    @Test fun renderScaleClampsOutOfRangeAndNonFiniteValues() {
        assertEquals(DisplayTuning.renderScaleRange.start, GameSettingsData(renderScale = 0.1f).effectiveRenderScale, 0.0001f)
        assertEquals(DisplayTuning.renderScaleRange.endInclusive, GameSettingsData(renderScale = 2.0f).effectiveRenderScale, 0.0001f)
        assertEquals(DisplayTuning.DEFAULT_RENDER_SCALE, GameSettingsData(renderScale = Float.NaN).effectiveRenderScale, 0.0001f)
        assertEquals(DisplayTuning.DEFAULT_RENDER_SCALE, GameSettingsData(renderScale = Float.POSITIVE_INFINITY).effectiveRenderScale, 0.0001f)
    }

    @Test fun warnOnMeteredNetworkDefaultsToTrueAndRoundTripsFalse() = runBlocking {
        val legacy = read("""{"download":{"game":"DEFAULT","fabric":"DEFAULT","neoForge":"BMCLAPI"}}""")
        assertTrue(legacy.download.warnOnMeteredNetwork)

        val settings = SettingsData(download = legacy.download.copy(warnOnMeteredNetwork = false))
        val output = ByteArrayOutputStream()
        SettingsSerializer.writeTo(settings, output)
        val restored = SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
        assertFalse(restored.download.warnOnMeteredNetwork)
    }

    private suspend fun read(json: String) = SettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
}
