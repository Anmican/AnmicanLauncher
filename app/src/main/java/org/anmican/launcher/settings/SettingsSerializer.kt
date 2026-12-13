/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.anmican.launcher.R
import org.anmican.launcher.appString

internal val SettingsSerializer = JsonSettingsSerializer(SettingsData(), SettingsData.serializer(), writeDefaults = true)
internal val InstanceSerializer = JsonSettingsSerializer(InstanceSettingsData(), InstanceSettingsData.serializer())

internal class JsonSettingsSerializer<T>(
    override val defaultValue: T,
    private val codec: KSerializer<T>,
    writeDefaults: Boolean = false,
) : Serializer<T> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = writeDefaults
    }

    override suspend fun readFrom(input: InputStream): T = try {
        json.decodeFromString(codec, input.readBytes().decodeToString())
    } catch (error: IllegalArgumentException) {
        throw CorruptionException(appString(R.string.cannot_read_configuration), error)
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        withContext(Dispatchers.IO) {
            output.write(json.encodeToString(codec, t).encodeToByteArray())
        }
    }
}
