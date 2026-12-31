/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.probe.ProbeState

internal sealed interface JreResolution {
    data class Matched(val item: JreItem, val automatic: Boolean) : JreResolution
    data class Failed(val summary: String, val detail: String? = null) : JreResolution
}

internal fun JreState.resolveForLaunch(
    minimumJavaMajor: Int? = null,
    preferredId: String? = null,
): JreResolution = items.resolveForLaunch(minimumJavaMajor, preferredId)

internal fun List<JreItem>.resolveForLaunch(
    minimumJavaMajor: Int? = null,
    preferredId: String? = null,
): JreResolution {
    if (preferredId != null) {
        val item = firstOrNull { it.id == preferredId }
            ?: return JreResolution.Failed(appString(R.string.pinned_jre_missing))
        if (!item.usable) {
            return JreResolution.Failed(
                summary = appString(R.string.set_up_java),
                detail = (item.probeState as? ProbeState.Failed)?.reason
                    ?: (item.probeState as? ProbeState.Missing)?.reason
                    ?: appString(R.string.failed_check, item.name),
            )
        }
        val actual = item.effectiveMajorVersion
        if (minimumJavaMajor != null && actual != null && actual < minimumJavaMajor) {
            return JreResolution.Failed(
                summary = appString(R.string.jre_version_too_low, minimumJavaMajor, actual),
                detail = item.name,
            )
        }
        return JreResolution.Matched(item, automatic = false)
    }

    val usable = filter { it.usable }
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
    val best = candidates.maxWith(compareBy<JreItem> {
        val major = it.effectiveMajorVersion ?: -1
        if (minimumJavaMajor == null) major else -major
    }.thenBy { it.source == JreSource.IMPORTED }.thenBy { it.version.orEmpty() }.thenBy { it.name })
    return JreResolution.Matched(best, automatic = true)
}

internal fun JreState.requireForLaunch(
    minimumJavaMajor: Int? = null,
    preferredId: String? = null,
): JreItem = when (val resolved = resolveForLaunch(minimumJavaMajor, preferredId)) {
    is JreResolution.Matched -> resolved.item
    is JreResolution.Failed -> error(listOfNotNull(resolved.summary, resolved.detail).joinToString(": "))
}

internal fun JreState.launchReadiness(
    minimumJavaMajor: Int?,
    preferredId: String? = null,
): ComponentReadiness = when {
    syncing -> ComponentReadiness.Busy(appString(R.string.syncing_bundled_resources), progress)
    !loaded -> ComponentReadiness.Unavailable(appString(R.string.blocker_jre_init_failed), error, isError = true)
    operating -> ComponentReadiness.Busy(appString(R.string.blocker_jre_operating), progress)
    probingId != null || items.any { it.probeState is ProbeState.Pending } ->
        ComponentReadiness.Busy(appString(R.string.blocker_jre_probing), progress)
    else -> when (val resolved = resolveForLaunch(minimumJavaMajor, preferredId)) {
        is JreResolution.Matched -> ComponentReadiness.Ready(
            if (resolved.automatic) appString(R.string.auto_selected_component, resolved.item.name)
            else resolved.item.name
        )
        is JreResolution.Failed -> ComponentReadiness.Unavailable(resolved.summary, resolved.detail)
    }
}
