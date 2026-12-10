/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import org.anmican.launcher.tasks.TaskDetails
import org.anmican.launcher.version.VanillaUpdate

internal class VanillaUpdateTaskDetails(val update: VanillaUpdate) : TaskDetails {
    val log = InstallTaskLog(update.instanceId)
}
