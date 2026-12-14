/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Path
import java.security.MessageDigest
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.utils.FileLease

// Keep the lock path compatible across launcher versions.
internal fun acquireInstanceLock(noBackupDir: Path, id: String): FileLease {
    val key = MessageDigest.getInstance("SHA-256").digest("version:$id".toByteArray())
        .joinToString("") { "%02x".format(it) }
    return FileLease.acquire(
        noBackupDir.resolve("component-locks").resolve(key),
        shared = false,
        busyMessage = appString(R.string.instance_busy_try_again_later)
    )
}
