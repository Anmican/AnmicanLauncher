/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import android.os.Environment
import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString

internal data class GameDirectory(val root: Path, val versions: Path) {
    fun manager() = InstanceManager(root, versions)

    fun prepare() {
        for (dir in listOf(root, versions)) {
            Files.createDirectories(dir)
            check(Files.isDirectory(dir) && Files.isReadable(dir) && Files.isWritable(dir)) {
                appString(R.string.game_directory_not_readable_or_writable, dir)
            }
        }
    }

    companion object {
        val sharedRoot: Path get() = Environment.getExternalStorageDirectory().toPath()

        fun resolve(context: android.content.Context, configured: String?): GameDirectory {
            val root =
                (context.getExternalFilesDir(null) ?: throw InvalidState(R.string.external_app_storage_unavailable)).toPath()
            if (!configured.isNullOrBlank()) {
                if (!Environment.isExternalStorageManager())
                    throw InvalidState(R.string.custom_folder_permission_required)
            }
            return layout(root, configured)
        }

        fun layout(root: Path, configured: String?): GameDirectory {
            if (configured.isNullOrBlank()) return GameDirectory(root, root.resolve("versions"))
            val path = Path.of(configured)
            if (!path.isAbsolute) throw InvalidInput(R.string.instance_folder_path_must_be_absolute)
            val custom = path.toFile().canonicalFile.toPath()
            val app = root.toFile().canonicalFile.toPath()
            if (app.startsWith(custom) || custom.startsWith(app))
                throw InvalidInput(R.string.instance_folder_inside_app)
            return GameDirectory(root, custom)
        }
    }
}
