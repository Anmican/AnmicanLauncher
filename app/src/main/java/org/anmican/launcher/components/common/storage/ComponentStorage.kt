/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.storage

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.utils.FileLease

/** One independently removable component, stored as a file or directory. */
internal class ComponentStorage(val path: Path) {
    private val lockFile = path.resolveSibling(".${path.fileName}.lock")

    fun acquireUse(): FileLease = acquire(true, appString(R.string.component_in_use))
    private fun acquire(shared: Boolean, busyMessage: String): FileLease =
        FileLease.acquire(lockFile, shared, busyMessage)

    private fun <T> exclusive(busyMessage: String, action: () -> T): T =
        acquire(false, busyMessage).use { action() }

    fun createDirectory(populate: (Path) -> Unit) = exclusive(appString(R.string.component_in_use)) {
        if (Files.isDirectory(path, NOFOLLOW_LINKS) && Files.exists(path.resolve(".importing"), NOFOLLOW_LINKS)) {
            deleteTree(path)
        }
        check(!Files.exists(path, NOFOLLOW_LINKS)) { appString(R.string.name_already_in_use) }
        Files.createDirectories(path.parent)
        Files.createDirectory(path)
        try {
            Files.createFile(path.resolve(".importing"))
            populate(path)
            Files.delete(path.resolve(".importing"))
        } catch (error: Throwable) {
            try {
                deleteTree(path)
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    fun <T> createFile(write: (OutputStream) -> T): T = exclusive(appString(R.string.component_in_use)) {
        check(!Files.exists(path, NOFOLLOW_LINKS)) { appString(R.string.name_already_in_use) }
        withStagingDirectory(path.parent) { staging ->
            val file = staging.resolve(path.fileName)
            val result = Files.newOutputStream(file).use(write)
            Files.move(file, path)
            result
        }
    }

    fun remove() = exclusive(appString(R.string.component_busy)) {
        deleteTree(path)
        Unit
    }
}

internal fun <T> withStagingDirectory(root: Path, action: (Path) -> T): T {
    Files.createDirectories(root)
    val staging = Files.createTempDirectory(root, ".staging-")
    try {
        return action(staging)
    } finally {
        deleteTree(staging)
    }
}

/** Delete a component or staging tree without following symbolic links. */
internal fun deleteTree(path: Path): Boolean {
    if (!Files.exists(path, NOFOLLOW_LINKS)) return false
    if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
        Files.newDirectoryStream(path).use { children ->
            for (child in children) deleteTree(child)
        }
    }
    return Files.deleteIfExists(path)
}
