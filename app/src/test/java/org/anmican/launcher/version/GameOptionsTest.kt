package org.anmican.launcher.version

import java.nio.file.Files
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameOptionsTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun initializesMissingAndEmptyOptionsFiles() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        fun checkDefaults() {
            assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
            assertEquals("lang:zh_cn\nfullscreen:true\n", Files.readString(options))
        }
        checkDefaults()
        Files.writeString(options, "")
        checkDefaults()
    }

    @Test fun repairAppendsOnlyMissingOptionsOnceAndPreservesOriginalBytes() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        fun checkRepair(original: ByteArray, suffix: String) {
            Files.write(options, original)
            assertEquals(suffix.isNotEmpty(), GameOptions.ensureDefaults(directory, "zh_cn", useOpenGl = true))
            assertFalse(GameOptions.ensureDefaults(directory, "en_us", useOpenGl = true))
            assertArrayEquals(original + suffix.toByteArray(), Files.readAllBytes(options))
        }

        checkRepair("lang:en_us\nfullscreen:false\nmipmapLevels:4".toByteArray(), "")
        checkRepair("lang:\nfullscreen:\nmipmapLevels:".toByteArray(), "")
        checkRepair("mipmapLevels:4\n".toByteArray(), "lang:zh_cn\nfullscreen:true\n")
        checkRepair("lang:en_us".toByteArray(), "\nfullscreen:true\nmipmapLevels:0\n")
        checkRepair("lang:  \r\nmipmapLevels:\r\nfov:0.5".toByteArray(), "\r\nfullscreen:true\r\n")
        checkRepair("fullscreen:\r\nother:".toByteArray() + byteArrayOf(-1), "\r\nlang:zh_cn\r\nmipmapLevels:0\r\n")
    }

    @Test fun appliesLanguageFullscreenAndOpenGlDefaultsIndependently() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        assertFalse(GameOptions.ensureDefaults(directory, " ", autoFillFullscreen = false))
        assertFalse(Files.exists(options))

        assertTrue(GameOptions.ensureDefaults(directory, "en_us", autoFillFullscreen = false))
        assertEquals("lang:en_us\n", Files.readString(options))
        Files.writeString(options, "")
        assertTrue(GameOptions.ensureDefaults(directory, ""))
        assertEquals("fullscreen:true\n", Files.readString(options))
        Files.writeString(options, "")
        assertTrue(GameOptions.ensureDefaults(directory, "", autoFillFullscreen = false, useOpenGl = true))
        assertEquals("mipmapLevels:0\n", Files.readString(options))
    }

    @Test fun acceptsCustomCodeAndNormalizesCaseAndWhitespace() {
        val directory = temporary.newFolder().toPath()
        assertTrue(GameOptions.ensureDefaults(directory, " EN_US "))
        assertEquals("lang:en_us\nfullscreen:true\n", Files.readString(directory.resolve("options.txt")))
        assertEquals("", GameOptions.language(" "))
    }

    @Test fun rejectsAdditionalOptionLinesBeforeCreatingAFile() {
        val directory = temporary.newFolder().toPath()
        assertThrows(IllegalArgumentException::class.java) {
            GameOptions.ensureDefaults(directory, "zh_cn\nfov:1")
        }
        assertFalse(Files.exists(directory.resolve("options.txt")))
    }

    @Test fun readsHudOptionsWithDefaultsWhenMissingOrMalformed() {
        val directory = temporary.newFolder().toPath()
        assertEquals(GameOptions.HudOptions(guiScale = 0, forceUnicodeFont = false), GameOptions.readHudOptions(directory))

        val options = directory.resolve("options.txt")
        Files.writeString(options, "\uFEFFguiScale:3\nforceUnicodeFont:true\n")
        assertEquals(GameOptions.HudOptions(guiScale = 3, forceUnicodeFont = true), GameOptions.readHudOptions(directory))

        Files.writeString(options, "guiScale:-2\nforceUnicodeFont:FALSE\n")
        assertEquals(GameOptions.HudOptions(guiScale = 0, forceUnicodeFont = false), GameOptions.readHudOptions(directory))
    }

    @Test fun readsActionKeyBindingsWithDefaultsAndUnknowns() {
        val directory = temporary.newFolder().toPath()
        assertEquals(GameOptions.ActionKeyBindings(), GameOptions.readActionKeyBindings(directory))

        val options = directory.resolve("options.txt")
        Files.writeString(
            options,
            "\uFEFF" +
                "key_key.hotbar.1:key.keyboard.z\n" +
                "key_key.hotbar.9:key.mouse.4\n" +
                "key_key.swapOffhand:key.mouse.right\n" +
                "key_key.drop:key.keyboard.unknown\n" +
                "key_key.inventory:key.keyboard.tab\n" +
                "key_key.chat:key.keyboard.enter\n"
        )
        val parsed = GameOptions.readActionKeyBindings(directory)
        assertEquals("Z", parsed.hotbarSlots[0])
        assertEquals("2", parsed.hotbarSlots[1])
        assertEquals("MOUSE_X1", parsed.hotbarSlots[8])
        assertEquals("MOUSE_RIGHT", parsed.swapOffhand)
        assertNull(parsed.drop)
        assertEquals("TAB", parsed.inventory)
        assertEquals("RETURN", parsed.chat)
    }
}
