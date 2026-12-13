/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import java.util.Locale

internal object Messages {
    // Resolve on access so existing screens and background tasks can follow locale changes.
    private val chinese get() = Locale.getDefault().language == "zh"

    val incompleteDriverFile: String get() =
        if (chinese) "驱动文件不完整"
        else "Incomplete driver file"

    val driverFormatHint: String get() =
        if (chinese) "请选择 arm64 的 ELF64 小端共享库（.so），不支持 ZIP 或其他架构"
        else "Choose a little-endian ARM64 ELF64 shared library (.so). ZIP files and other architectures are unsupported."

    val driverExceeds128Mib: String get() =
        if (chinese) "驱动超过 128 MiB"
        else "Driver exceeds 128 MiB"
}
