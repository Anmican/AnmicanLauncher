/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import kotlinx.serialization.Serializable
import org.anmican.launcher.components.probe.ProbeState

enum class JreSource { BUNDLED, IMPORTED }

@Serializable
internal data class ImportedJreRecord(
    val id: String,
    val name: String,
    val version: String? = null,
    val majorVersion: Int? = null,
    val sha256: String,
    val sizeBytes: Long = 0,
    val importedAt: Long = System.currentTimeMillis(),
)

internal data class JreItem(
    val id: String,
    val name: String,
    val source: JreSource,
    val version: String? = null,
    val majorVersion: Int? = null,
    val sizeBytes: Long = 0,
    val probeFingerprint: String = "",
    val probeState: ProbeState = ProbeState.Pending,
) {
    val removable: Boolean get() = source == JreSource.IMPORTED
    val usable: Boolean get() = probeState is ProbeState.Ready

    val probedJavaVersion: String?
        get() = (probeState as? ProbeState.Ready)?.payload?.probedJavaVersion

    val effectiveMajorVersion: Int?
        get() = majorVersion ?: probedJavaVersion?.let(::parseJavaMajorVersion)
}

internal data class JreState(
    val items: List<JreItem> = emptyList(),
    val loaded: Boolean = false,
    val syncing: Boolean = true,
    val probingId: String? = null,
    val operating: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
    val operationMessage: String? = null,
) {
    val busy: Boolean get() = syncing || operating || probingId != null
    val idle: Boolean get() = loaded && !busy
}

private fun parseJavaMajorVersion(version: String): Int? {
    val parts = version.trim().split('.', '-', '+')
    val token = if (parts.firstOrNull() == "1") parts.getOrNull(1) else parts.firstOrNull()
    return token?.toIntOrNull()
}
