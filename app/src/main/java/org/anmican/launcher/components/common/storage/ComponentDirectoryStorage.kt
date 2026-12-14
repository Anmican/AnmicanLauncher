/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.storage

import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.utils.FileLease

/** Directory transactions shared by JRE and Vulkan; format-specific population is supplied by the caller. */
internal class ComponentDirectoryStorage(
    val home: Path,
    private val lockFile: Path = home.resolveSibling(".${home.fileName}.lock")
) {
    fun acquireUse(): FileLease = acquire(true)
    private fun acquire(shared: Boolean) = FileLease.acquire(
        lockFile, shared, appString(R.string.component_busy)
    )

    private fun <T> exclusive(action: () -> T): T = acquire(false).use { action() }
    fun create(populate: (Path) -> Unit) = exclusive {
        if (Files.exists(home.resolve(".importing"))) deleteTree(home)
        if (Files.exists(home)) throw InvalidState(R.string.name_already_in_use)
        Files.createDirectories(home.parent)
        Files.createDirectory(home)
        try {
            Files.createFile(home.resolve(".importing"))
            populate(home)
            Files.delete(home.resolve(".importing"))
        } catch (error: Throwable) {
            try {
                deleteTree(home)
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    fun remove() = exclusive { deleteTree(home) }

    companion object {
        fun deleteTree(path: Path) {
            if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
            Files.walk(path).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
            }
        }
    }
}
