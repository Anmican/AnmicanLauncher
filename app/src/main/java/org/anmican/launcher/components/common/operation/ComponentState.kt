/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.operation

import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.storage.ComponentCatalog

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
    val selectedId get() = catalog.selectedId
    val selected get() = catalog.selected
    val usable get() = loaded && selected?.canUse(environment) == true
    val idle get() = loaded && !busy
    val busy: Boolean get() = initializing || operating
}
