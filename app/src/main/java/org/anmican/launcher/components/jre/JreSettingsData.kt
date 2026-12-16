/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import kotlinx.serialization.Serializable
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.operation.ComponentState
import org.anmican.launcher.components.common.storage.ComponentCatalog

@Serializable
data class JreDetails(
    val version: String? = null, val majorVersion: Int? = null,
) : ComponentDetails {
    override val removable get() = true
    override fun isProbeCurrent(probe: ProbeRecord) = !probe.probedJavaVersion.isNullOrBlank()
}

typealias JreRecord = ComponentRecord<JreDetails>
typealias JreSettingsData = ComponentCatalog<JreDetails>

internal typealias JreState = ComponentState<JreDetails>

internal val JreRecord.effectiveMajorVersion: Int?
    get() = details.majorVersion ?: probe?.probedJavaVersion?.let(::parseJavaMajorVersion)

internal sealed interface JreResolution {
    data class Matched(val record: JreRecord, val automatic: Boolean) : JreResolution
    data class Failed(val summary: String, val detail: String? = null) : JreResolution
}

internal fun JreSettingsData.resolveForLaunch(
    environment: String,
    minimumJavaMajor: Int? = null,
    preferredId: String? = null,
): JreResolution {
    if (preferredId != null) {
        val record = records.firstOrNull { it.id == preferredId }
            ?: return JreResolution.Failed(appString(R.string.pinned_jre_missing))
        if (!record.canUse(environment)) {
            return JreResolution.Failed(
                summary = appString(R.string.set_up_java),
                detail = appString(R.string.failed_check, record.name),
            )
        }
        val actual = record.effectiveMajorVersion
        if (minimumJavaMajor != null && actual != null && actual < minimumJavaMajor) {
            return JreResolution.Failed(
                summary = appString(R.string.jre_version_too_low, minimumJavaMajor, actual),
                detail = record.name,
            )
        }
        return JreResolution.Matched(record, automatic = false)
    }

    val usable = records.filter { it.canUse(environment) }
    if (usable.isEmpty()) {
        return JreResolution.Failed(
            summary = appString(R.string.set_up_java),
            detail = appString(R.string.select_a_working_java_runtime),
        )
    }
    val candidates = if (minimumJavaMajor != null) {
        usable.filter { (it.effectiveMajorVersion ?: 0) >= minimumJavaMajor }.ifEmpty {
            val highest = usable.mapNotNull { it.effectiveMajorVersion }.maxOrNull()
            return if (highest != null) {
                JreResolution.Failed(appString(R.string.jre_version_too_low, minimumJavaMajor, highest))
            } else {
                JreResolution.Failed(
                    summary = appString(R.string.set_up_java),
                    detail = appString(R.string.select_a_working_java_runtime),
                )
            }
        }
    } else usable
    val best = candidates.maxWith(jrePriority)
    return JreResolution.Matched(best, automatic = true)
}

internal fun JreSettingsData.requireForLaunch(
    environment: String,
    minimumJavaMajor: Int? = null,
    preferredId: String? = null,
): JreRecord = when (val resolved = resolveForLaunch(environment, minimumJavaMajor, preferredId)) {
    is JreResolution.Matched -> resolved.record
    is JreResolution.Failed -> error(listOfNotNull(resolved.summary, resolved.detail).joinToString(": "))
}

private val jrePriority = compareBy<JreRecord>(
    { it.effectiveMajorVersion ?: -1 },
    { it.details.version.orEmpty() },
    { it.name },
)

private fun parseJavaMajorVersion(version: String): Int? {
    val parts = version.trim().split('.', '-', '+')
    val token = if (parts.firstOrNull() == "1") parts.getOrNull(1) else parts.firstOrNull()
    return token?.toIntOrNull()
}
