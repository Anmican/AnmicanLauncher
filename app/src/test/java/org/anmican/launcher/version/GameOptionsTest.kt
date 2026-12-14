package org.anmican.launcher.version

import java.nio.file.Files
import org.anmican.launcher.StringResourceTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameOptionsTest : StringResourceTest() {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun createsLanguageSettingForNewGameDirectory() {
        val directory = temporary.newFolder().toPath()
        assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
        assertEquals("lang:zh_cn\nfullscreen:true\n", Files.readString(directory.resolve("options.txt")))
    }

    @Test fun installingOrRepairingPreservesExistingOptionsByteForByte() {
        val directory = temporary.newFolder().toPath()
        val existing = "lang:en_us\r\nfullscreen:false\r\nfov:0.5\r\n".toByteArray()
        Files.write(directory.resolve("options.txt"), existing)
        assertFalse(GameOptions.ensureDefaults(directory, "zh_cn"))
        assertArrayEquals(existing, Files.readAllBytes(directory.resolve("options.txt")))
    }

    @Test fun existingEmptyFileGetsDefaultLanguage() {
        val directory = temporary.newFolder().toPath()
        Files.createFile(directory.resolve("options.txt"))
        assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
        assertEquals("lang:zh_cn\nfullscreen:true\n", Files.readString(directory.resolve("options.txt")))
    }

    @Test fun repairAddsMissingLanguageAndPreservesOtherOptions() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        for (original in listOf("fov:0.5", "fov:0.5\r\n", "fov:0.5\n")) {
            Files.writeString(options, original)
            assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
            val newline = if (original.contains("\r\n")) "\r\n" else "\n"
            assertEquals(original + (if (original.endsWith('\n')) "" else newline) + "lang:zh_cn" + newline + "fullscreen:true" + newline,
                Files.readString(options))
            assertFalse(GameOptions.ensureDefaults(directory, "en_us"))
        }
    }

    @Test fun blankLanguageIsPreservedWhenAppendingFullscreen() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        Files.writeString(options, "fov:0.5\r\nlang:  \r\nmusic:0.2")
        assertTrue(GameOptions.ensureDefaults(directory, "en_us"))
        assertEquals("fov:0.5\r\nlang:  \r\nmusic:0.2\r\nfullscreen:true\r\n", Files.readString(options))
    }

    @Test fun addsFullscreenToExistingLanguageWithoutReplacingIt() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        Files.writeString(options, "lang:en_us")
        assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
        assertEquals("lang:en_us\nfullscreen:true\n", Files.readString(options))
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

    @Test fun skipsDisabledOptionsAndDoesNotCreateAnEmptyFile() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        assertFalse(GameOptions.ensureDefaults(directory, " ", false))
        assertFalse(Files.exists(options))
        assertTrue(GameOptions.ensureDefaults(directory, "en_us", false))
        assertEquals("lang:en_us\n", Files.readString(options))
        Files.writeString(options, "")
        assertTrue(GameOptions.ensureDefaults(directory, ""))
        assertEquals("fullscreen:true\n", Files.readString(options))
    }

    @Test fun preservesEmptyKeysAndOriginalBytes() {
        val directory = temporary.newFolder().toPath()
        val options = directory.resolve("options.txt")
        val original = "fullscreen:\r\nother:".toByteArray() + byteArrayOf(-1)
        Files.write(options, original)
        assertTrue(GameOptions.ensureDefaults(directory, "zh_cn"))
        assertArrayEquals(original + "\r\nlang:zh_cn\r\n".toByteArray(), Files.readAllBytes(options))
        Files.writeString(options, "lang:\nfullscreen:")
        assertFalse(GameOptions.ensureDefaults(directory, "zh_cn"))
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
