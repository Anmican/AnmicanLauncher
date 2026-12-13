/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import android.os.Environment
import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.Messages

internal data class GameDirectory(val root: Path, val versions: Path) {
    fun manager() = InstanceManager(root, versions)

    fun prepare() {
        for (dir in listOf(root, versions)) {
            Files.createDirectories(dir)
            check(Files.isDirectory(dir) && Files.isReadable(dir) && Files.isWritable(dir)) {
                Messages.gameDirectoryNotReadableOrWritable(dir)
            }
        }
    }

    companion object {
        val sharedRoot: Path get() = Environment.getExternalStorageDirectory().toPath()

        fun resolve(context: android.content.Context, configured: String?): GameDirectory {
            val root =
                checkNotNull(context.getExternalFilesDir(null)) { Messages.externalAppStorageUnavailable }.toPath()
            if (!configured.isNullOrBlank()) {
                check(Environment.isExternalStorageManager()) { Messages.customFolderPermissionRequired }
            }
            return layout(root, configured)
        }

        fun layout(root: Path, configured: String?): GameDirectory {
            if (configured.isNullOrBlank()) return GameDirectory(root, root.resolve("versions"))
            val path = Path.of(configured)
            require(path.isAbsolute) { Messages.instanceFolderPathMustBeAbsolute }
            val custom = path.toFile().canonicalFile.toPath()
            val app = root.toFile().canonicalFile.toPath()
            require(!app.startsWith(custom) && !custom.startsWith(app)) { Messages.instanceFolderInsideApp }
            return GameDirectory(root, custom)
        }
    }
}
