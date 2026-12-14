/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import kotlinx.serialization.Serializable

/** Describes where the launcher's component file comes from. */
@Serializable
enum class VulkanSource {
    SYSTEM, BUNDLED, IMPORTED
}
