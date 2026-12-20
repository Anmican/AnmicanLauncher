/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class InstanceSettingsStoreTest {
    @Test fun reopeningKeepsSettingsAndCoordinationFilesInsideInstanceFolder() = runBlocking {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val path = Files.createTempDirectory(cache.toPath(), "instance-settings")
        var store = InstanceSettings(path)
        try {
            assertEquals(InstanceSettingsData(), store.data.first())
            val saved = store.updateData { it.copy(autoCheckVanillaUpdates = false) }
            repeat(2) {
                store.close()
                store = InstanceSettings(path)
                assertEquals(saved, store.data.first())
                assertEquals(listOf(".anmican"), path.toFile().list()!!.toList())
            }
        } finally {
            store.close()
            path.toFile().deleteRecursively()
        }
    }
}
