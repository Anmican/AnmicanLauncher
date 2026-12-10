/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import java.io.File

object NativeLayout {
    const val JNI_LIBRARIES = "jniLibs/arm64-v8a"
    const val LICENSES_PATH = "native-licenses"
}

internal fun recordNativeSource(destination: File, component: String, archive: File, url: String) {
    File(destination, "assets/${NativeLayout.LICENSES_PATH}/$component/sources.txt")
        .writeText("$url\nSHA-256 ${sha256Of(archive)}\n")
}

internal fun checkArm64Elf(file: File) {
    val header = ByteArray(20)
    file.inputStream().use { check(it.read(header) == header.size) { "Truncated ELF: $file" } }
    check(
        header.take(6) == listOf<Byte>(0x7f, 0x45, 0x4c, 0x46, 2, 1) &&
                header[18] == 0xb7.toByte() && header[19] == 0.toByte()
    ) { "Not a little-endian ELF64 AArch64 library: $file" }
}
