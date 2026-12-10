/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import java.io.File

sealed interface VulkanDriver {
    data object System : VulkanDriver

    /** An absolute path accepted by the Android linker. */
    class Custom(val path: String) : VulkanDriver {
        constructor(file: File) : this(file.absolutePath)
    }
}
