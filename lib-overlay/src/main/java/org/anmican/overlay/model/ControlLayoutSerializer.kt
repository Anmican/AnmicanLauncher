/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlinx.serialization.json.Json

object ControlLayoutSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(layout: ControlLayout): String = json.encodeToString(layout)

    fun decode(rawJson: String): ControlLayout {
        val layout = json.decodeFromString<ControlLayout>(rawJson)
        require(layout.editorVersion == SUPPORTED_EDITOR_VERSION) {
            "Unsupported control layout editorVersion: ${layout.editorVersion} (expected $SUPPORTED_EDITOR_VERSION)"
        }
        return layout
    }
}
