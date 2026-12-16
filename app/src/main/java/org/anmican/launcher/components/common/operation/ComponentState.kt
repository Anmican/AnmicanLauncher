/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.operation

import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.storage.ComponentCatalog

internal sealed interface ComponentReadiness {
    val summary: String
    val detail: String? get() = null

    data class Ready(override val summary: String) : ComponentReadiness
    data class Busy(override val summary: String, override val detail: String? = null) : ComponentReadiness
    data class Unavailable(
        override val summary: String,
        override val detail: String? = null,
        val isError: Boolean = false,
    ) : ComponentReadiness
}

internal data class ComponentState<D : ComponentDetails>(
    val loaded: Boolean = false,
    val initializing: Boolean = true,
    val initializationProblem: String? = null,
    val probeId: String? = null,
    val operating: Boolean = false,
    val progress: String? = null,
    val operationMessage: String? = null,
    val catalog: ComponentCatalog<D> = ComponentCatalog(),
    val environment: String = "",
) {
    val records get() = catalog.records
    val idle get() = loaded && !busy
    val busy: Boolean get() = initializing || operating

    fun launchReadiness(
        initializingSummary: String,
        initFailedSummary: String,
        probingSummary: String,
        operatingSummary: String,
        resolve: () -> ComponentReadiness,
    ): ComponentReadiness = when {
        initializing -> ComponentReadiness.Busy(initializingSummary, progress)
        !loaded -> ComponentReadiness.Unavailable(initFailedSummary, initializationProblem, isError = true)
        operating -> ComponentReadiness.Busy(if (probeId != null) probingSummary else operatingSummary, progress)
        else -> resolve()
    }
}
