/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.utils

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal fun Path.writeAtomically(bytes: ByteArray) {
    val parent = toAbsolutePath().parent
    Files.createDirectories(parent)
    val temp = Files.createTempFile(parent, ".metadata-", ".tmp")
    try {
        Files.write(temp, bytes)
        Files.move(temp, this, ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temp)
    }
}
