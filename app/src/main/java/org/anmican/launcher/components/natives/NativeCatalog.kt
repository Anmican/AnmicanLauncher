/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.anmican.launcher.R
import org.anmican.launcher.appString

@Serializable
internal data class NativeCatalog(
    val jna: List<JnaMavenCentral.Release>,
) {
    companion object {
        val current by lazy {
            val stream = NativeCatalog::class.java.getResourceAsStream(
                "/org/anmican/launcher/components/natives/native-library-catalog.json",
            )
            checkNotNull(stream) { appString(R.string.jna_catalog_missing) }
            Json.decodeFromString<NativeCatalog>(stream.bufferedReader().use { it.readText() })
        }
    }
}
