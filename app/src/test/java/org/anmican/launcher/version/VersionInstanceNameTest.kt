package org.anmican.launcher.version

import org.anmican.launcher.version.GameInstance.NameIssue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VersionInstanceNameTest {
    @Test fun validatesInstanceNamesWithoutDirectoryState() {
        assertNull(GameInstance.validateName("26.3 原版"))
        assertNull(GameInstance.validateName("测试整合包"))
        assertEquals(NameIssue.BLANK, GameInstance.validateName(" "))
        assertEquals(NameIssue.OUTER_WHITESPACE, GameInstance.validateName(" name"))
        for (name in listOf(".", "..", "name.")) {
            assertEquals(NameIssue.TRAILING_DOT, GameInstance.validateName(name))
        }
        for (name in listOf("../26.3", "a/b", "a\\b", "a:b", "a\nb")) {
            assertEquals(NameIssue.INVALID_CHARACTER, GameInstance.validateName(name))
        }
        assertNull(GameInstance.validateName("游".repeat(80)))
        assertEquals(NameIssue.TOO_LONG, GameInstance.validateName("游".repeat(81)))
    }
}
