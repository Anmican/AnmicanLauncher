/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.R
import org.anmican.launcher.appString

enum class CheckState { UNTESTED, PASSED, STALE, MISSING }

@Serializable
enum class ComponentOperation { IMPORTING, CHECKING, DELETING }

@Serializable
enum class FileState { PRESENT, MISSING }

interface ComponentDetails {
    val removable: Boolean
    fun isProbeCurrent(probe: ProbeRecord): Boolean = true
}

@Serializable
data class ProbeRecord(
    val environment: String,
    val payload: JsonObject,
)

@Serializable
data class ComponentRecord<D : ComponentDetails>(
    val id: String,
    val name: String,
    val details: D,
    val sha256: String? = null,
    val sizeBytes: Long = 0,
    val importedAt: Long = System.currentTimeMillis(),
    // Ignore legacy "probe" entries that stored an outcome and text without a payload.
    @SerialName("verifiedProbe") val probe: ProbeRecord? = null,
    val files: FileState = FileState.PRESENT,
    val fileProblem: String? = null,
    val operation: ComponentOperation? = null,
) {
    val removable get() = details.removable
    fun canUse(environment: String): Boolean =
        usableWith(effectiveState(environment))

    internal fun usableWith(state: CheckState) = operation == null && state == CheckState.PASSED

    fun effectiveState(environment: String): CheckState = when {
        files == FileState.MISSING -> CheckState.MISSING
        probe == null -> CheckState.UNTESTED
        probe.environment != environment || !details.isProbeCurrent(probe) -> CheckState.STALE
        else -> CheckState.PASSED
    }
}

internal inline fun <D : ComponentDetails> ComponentRecord<D>.readFiles(inspect: () -> ComponentRecord<D>): ComponentRecord<D> =
    try {
        val current = inspect()
        current.copy(
            files = FileState.PRESENT,
            fileProblem = null,
            probe = probe.takeIf { current.sha256 == sha256 },
        )
    } catch (error: Exception) {
        copy(probe = null, files = FileState.MISSING, fileProblem = error.message ?: appString(R.string.cannot_read_component))
    }
