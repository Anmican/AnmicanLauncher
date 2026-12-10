package org.anmican.launcher

import org.anmican.launcher.settings.SettingsSerializer
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.settings.RuntimeGameSettingsSerializer
import androidx.datastore.core.CorruptionException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.anmican.launcher.game.BackKeyMode
import org.anmican.launcher.game.MemoryPolicy
import org.anmican.launcher.game.PreTouchPolicy
import org.anmican.launcher.game.DisplayTuning
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.RuntimeGameSettingsData
import org.anmican.launcher.game.TouchInput
import org.anmican.launcher.game.effectiveRenderScale
import org.anmican.launcher.game.effectiveTouchLookSensitivity
import org.anmican.launcher.game.effectiveTouchMenuScrollSpeed
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.vulkan.VulkanDetails
import org.anmican.launcher.components.jre.JreSettingsData
import org.anmican.launcher.components.vulkan.VulkanSettingsData
import org.anmican.launcher.components.vulkan.VulkanSource
import org.anmican.launcher.download.DownloadSource
import org.anmican.launcher.version.VersionSettingsData
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class SettingsSerializerTest {
    @Test fun preservesLaunchConfigurationAndReportsAcrossSerialization() = runBlocking {
        for (driver in VulkanSource.entries) {
            val accounts = AccountCatalog().saveOffline(null, "玩家测试").saveOffline(null, "Other")
            val settings = SettingsData(
                download = SettingsData().download.copy(game = DownloadSource.BMCLAPI),
                account = accounts.select(accounts.entries.last().id),
                version = VersionSettingsData(
                    selectedInstanceId = "26.3", defaultGameLanguage = "en_us",
                    autoFillLanguage = false, autoFillFullscreen = false),
                game = GameSettingsData(memory = MemoryPolicy.Fixed(3072), preTouch = PreTouchPolicy.Off,
                    sidePaddingPx = 82, autoShowKeyboard = true, renderScale = 0.75f),
                jre = JreSettingsData(selectedId = "jre25-android-arm64"),
                vulkan = VulkanSettingsData(selectedId = "driver-1",
                    records = listOf(
                        ComponentRecord("driver-1",
                    "libvulkan_freedreno.so", VulkanDetails(driver), sha256 = "a".repeat(64))
                    )),
            )
            val output = ByteArrayOutputStream()
            SettingsSerializer.writeTo(settings, output)
            assertEquals(settings, SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray())))
        }
    }

    @Test fun missingDriverSelectionRequiresDetectionRatherThanForcingTurnip() = runBlocking {
        val settings = read("""{"futureField":true}""")
        assertEquals("zh_cn", settings.version.defaultGameLanguage)
        assertEquals(true, settings.version.autoFillLanguage)
        assertEquals(true, settings.version.autoFillFullscreen)
        assertNull(settings.game.sidePaddingPx)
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

    private suspend fun read(json: String) = SettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))

    @Test fun rootContainsOnlyModuleSettings() = runBlocking {
        val output = ByteArrayOutputStream()
        SettingsSerializer.writeTo(SettingsData(), output)
        val root = Json.parseToJsonElement(output.toString("UTF-8")).jsonObject
        assertEquals(setOf("account", "download", "version", "jre", "vulkan", "game"), root.keys)
        assertEquals(
            setOf("memory", "garbageCollector", "preTouch", "sidePaddingPx", "autoShowKeyboard", "renderScale"),
            root.getValue("game").jsonObject.keys,
        )
    }

    @Test fun obsoletePlayerNameDoesNotCreateAnAccount() = runBlocking {
        val settings = read("""{"playerName":"Existing"}""")
        assertTrue(settings.account.entries.isEmpty())
        assertNull(settings.account.selectedId)
    }

    @Test fun runtimeSettingsRoundTripIndependently() = runBlocking {
        val expected = RuntimeGameSettingsData(
            touchMouseHintShown = true,
            backKeyMode = BackKeyMode.Legacy,
            touchHoldMs = 250,
            touchLookSensitivity = 1.4f,
            touchMenuScrollSpeed = 0.8f,
            selectedControlLayoutId = "layout-1",
        )
        val output = ByteArrayOutputStream()
        RuntimeGameSettingsSerializer.writeTo(expected, output)
        assertEquals(expected, RuntimeGameSettingsSerializer.readFrom(output.toByteArray().inputStream()))
    }

    @Test fun touchTuningClampsOutOfRangeAndNonFiniteValues() {
        val low = RuntimeGameSettingsData(touchLookSensitivity = 0.01f, touchMenuScrollSpeed = -1f)
        assertEquals(TouchInput.lookSensitivityRange.start, low.effectiveTouchLookSensitivity, 0.0001f)
        assertEquals(TouchInput.menuScrollSpeedRange.start, low.effectiveTouchMenuScrollSpeed, 0.0001f)

        val high = RuntimeGameSettingsData(touchLookSensitivity = 10f, touchMenuScrollSpeed = 9f)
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
}
