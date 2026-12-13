/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.settings.createSettingsStore
import org.anmican.launcher.ui.LauncherPages
import org.anmican.launcher.version.initialGameLanguage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale

class LanguageTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun gameLanguageUsesOnlyChineseAndEnglishDefaults() {
        assertEquals("zh_cn", initialGameLanguage(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh_cn", initialGameLanguage(Locale.TRADITIONAL_CHINESE))
        assertEquals("en_us", initialGameLanguage(Locale.UK))
        assertEquals("en_us", initialGameLanguage(Locale.JAPAN))
    }

    @Test
    fun firstReadPersistsGameLanguageAndPreservesManualOverrides() = runBlocking {
        val file = temporary.root.resolve("settings.json")
        suspend fun open(locale: Locale): String {
            val job = Job()
            val store = createSettingsStore(file, CoroutineScope(Dispatchers.IO + job)) { locale }
            try {
                return store.data.first().version.defaultGameLanguage
            } finally {
                job.cancelAndJoin()
            }
        }
        assertEquals("en_us", open(Locale.JAPAN))
        assertEquals("en_us", open(Locale.CHINA))
        file.writeText("""{"version":{"defaultGameLanguage":"fr_fr"}}""")
        assertEquals("fr_fr", open(Locale.CHINA))
        file.writeText("""{"version":{"defaultGameLanguage":""}}""")
        assertEquals("", open(Locale.US))
    }

    @Test
    fun navigationAndFormattedMessagesFollowLanguageChanges() {
        val original = Locale.getDefault()
        try {
            val page = LauncherPages.HOME
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals("首页", page.title)
            assertEquals("操作失败：demo", Messages.operationFailedWithReason("demo"))
            Locale.setDefault(Locale.US)
            assertEquals("Home", page.title)
            assertEquals("Operation failed: demo", Messages.operationFailedWithReason("demo"))
            assertEquals("No value for \${demo} in arguments. Using an empty string.", Messages.unresolvedArgument("demo"))
            Locale.setDefault(Locale.JAPAN)
            assertEquals("Home", page.title)
        } finally {
            Locale.setDefault(original)
        }
    }
}
