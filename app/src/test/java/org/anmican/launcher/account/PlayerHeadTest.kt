package org.anmican.launcher.account

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PlayerHeadTest {
    @Test fun existingAccountsStillDecode() {
        assertNull(Json.decodeFromString<LauncherAccount>("""{"id":"x","name":"Alex","type":"MICROSOFT"}""").skinHash)
    }

    @Test fun acceptsOnlyOfficialTextures() {
        assertEquals("abc", textureHash("http://textures.minecraft.net/texture/abc"))
        assertNull(textureHash("https://textures.minecraft.net.example.com/texture/abc"))
        assertNull(textureHash("https://textures.minecraft.net/texture/../abc"))
    }

    @Test fun blendsHatOverFaceWithoutMirroring() {
        val head = playerHead(false) { x, y ->
            when {
                x == 40 && y == 8 -> 0x80ff0000.toInt()
                x == 15 && y == 15 -> -1
                x in 8..15 -> 0xff0000ff.toInt()
                else -> 0
            }
        }
        assertEquals(0xff80007f.toInt(), head.first())
        assertEquals(-1, head.last())
    }

    @Test fun ignoresOpaqueLegacyBackground() {
        assertEquals(-1, playerHead(true) { x, _ -> if (x < 32) -1 else 0xff000000.toInt() }.first())
    }
}
