/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class McmodTest {
    private val sodium = ModrinthProject("AANobbMI", "sodium", "Sodium")

    @Test
    fun prioritizesTheExactNameFromTheLiveSearchMarkup() {
        val page = """
            <a href="/class/100.html">Navigation</a>
            ${searchResult(3701, "钠 · 扩展", "Sodium Extra")}
            ${searchResult(2785, "钠", "Sodium")}
            ${searchResult(3413, "铟", "Indium")}
            ${searchResult(3551, "更好的钠视频设置按钮", "Better Sodium Video Settings Button")}
        """.trimIndent()
        assertEquals(
            listOf(McmodEntry(2785, "钠"), McmodEntry(3701, "钠 · 扩展"), McmodEntry(3413, "铟")),
            mcmodCandidates(page, sodium),
        )
        assertTrue(mcmodCandidates("<p>检索速度过快</p>", sodium).isEmpty())
    }

    @Test
    fun onlyVerifiesTheSameModrinthProjectInPrimaryLinks() {
        assertTrue(matchesMcmodPage(anchor("https://modrinth.com/mod/sodium"), sodium))
        assertTrue(matchesMcmodPage(anchor("https://modrinth.com/project/AANobbMI"), sodium))
        assertFalse(matchesMcmodPage(anchor("https://modrinth.com/mod/sodium-extra"), sodium))
        assertFalse(matchesMcmodPage(anchor("https://example.net/mod/sodium"), sodium))
        assertFalse(matchesMcmodPage(anchor("https://modrinth.com/resourcepack/sodium"), sodium))
        assertFalse(matchesMcmodPage(anchor("https://modrinth.com/mod/sodium")
            .replace("Modrinth", "Modrinth: optional addon"), sodium))
    }

    @Test
    fun extractsChineseAndEnglishNamesForSearchBridge() {
        val page = """
            ${searchResult(2785, "钠", "Sodium")}
            ${searchResult(3701, "钠 · 扩展", "Sodium Extra")}
            ${searchResult(2785, "钠", "Sodium")}
        """.trimIndent()
        val hits = mcmodSearchHits(page)
        assertEquals(
            listOf(
                McmodSearchHit(McmodEntry(2785, "钠"), "Sodium"),
                McmodSearchHit(McmodEntry(3701, "钠 · 扩展"), "Sodium Extra"),
            ),
            hits,
        )
        assertTrue(containsCjk("钠"))
        assertTrue(containsCjk("Sodium 钠"))
        assertFalse(containsCjk("Sodium"))
    }

    private fun anchor(url: String): String {
        val encoded = Base64.getEncoder().encodeToString(url.encodeToByteArray())
        return """<a data-original-title="Modrinth" href="//link.mcmod.cn/target/$encoded">Modrinth</a>"""
    }

    private fun searchResult(id: Long, name: String, original: String): String = """
        <div class="title"><p class="name"><a href="/class/$id.html" target="_blank">$name</a></p>
        <p class="ename"><a href="/class/$id.html" target="_blank">$original</a></p></div>
    """.trimIndent()
}
