/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class CheckState { UNTESTED, PASSED, INCOMPATIBLE, FAILED, STALE, MISSING }

@Serializable
enum class ComponentOperation { IMPORTING, CHECKING, DELETING }

@Serializable
enum class ProbeOutcome { UNTESTED, PASSED, INCOMPATIBLE, FAILED }

@Serializable
enum class FileState { PRESENT, MISSING }

interface ComponentDetails {
    val removable: Boolean
    fun isProbeCurrent(probe: ProbeRecord): Boolean = true
}

@Serializable
data class ProbeRecord(
    val outcome: ProbeOutcome = ProbeOutcome.UNTESTED,
    val contentDigest: String? = null,
    val environment: String = "",
    val checkedAt: Long = 0,
    val report: String = "尚未检测",
    // The component owns the payload's format and decides whether it is still usable.
    val payload: JsonObject? = null,
) {
    fun validFor(digest: String?, environment: String) =
        outcome == ProbeOutcome.PASSED && contentDigest == digest && this.environment == environment
}

@Serializable
data class ComponentRecord<D : ComponentDetails>(
    val id: String,
    val name: String,
    val details: D,
    val sha256: String? = null,
    val sizeBytes: Long = 0,
    val importedAt: Long = System.currentTimeMillis(),
    val probe: ProbeRecord = ProbeRecord(),
    val files: FileState = FileState.PRESENT,
    val fileProblem: String? = null,
    val operation: ComponentOperation? = null,
) {
    val removable get() = details.removable
    val report: String get() = fileProblem ?: probe.report
    fun canUse(environment: String): Boolean =
        usableWith(effectiveState(environment))

    internal fun usableWith(state: CheckState) = operation == null && state == CheckState.PASSED

    fun effectiveState(environment: String): CheckState = when {
        files == FileState.MISSING -> CheckState.MISSING
        probe.outcome == ProbeOutcome.UNTESTED -> CheckState.UNTESTED
        probe.outcome == ProbeOutcome.INCOMPATIBLE ->
            if (probe.contentDigest == sha256 && probe.environment == environment &&
                details.isProbeCurrent(probe)
            ) CheckState.INCOMPATIBLE
            else CheckState.STALE

        probe.outcome == ProbeOutcome.FAILED -> CheckState.FAILED
        !probe.validFor(sha256, environment) || !details.isProbeCurrent(probe) -> CheckState.STALE
        else -> CheckState.PASSED
    }
}

internal inline fun <D : ComponentDetails> ComponentRecord<D>.readFiles(inspect: () -> ComponentRecord<D>): ComponentRecord<D> =
    try {
        inspect().copy(files = FileState.PRESENT, fileProblem = null)
    } catch (error: Exception) {
        copy(files = FileState.MISSING, fileProblem = error.message ?: "无法读取组件")
    }
