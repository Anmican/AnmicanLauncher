/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.anmican.launcher.R
import org.anmican.launcher.appString

internal const val IMPORTING_MARKER = ".importing"

/** Creates a directory atomically using an `.importing` marker so partial unpacks are recoverable. */
internal fun createDirectoryAtomically(path: Path, populate: (Path) -> Unit) {
    if (Files.isDirectory(path, NOFOLLOW_LINKS) && Files.exists(path.resolve(IMPORTING_MARKER), NOFOLLOW_LINKS)) {
        deleteTree(path)
    }
    check(!Files.exists(path, NOFOLLOW_LINKS)) { appString(R.string.name_already_in_use) }
    Files.createDirectories(path.parent)
    Files.createDirectory(path)
    try {
        Files.createFile(path.resolve(IMPORTING_MARKER))
        populate(path)
        Files.delete(path.resolve(IMPORTING_MARKER))
    } catch (error: Throwable) {
        try {
            deleteTree(path)
        } catch (cleanup: Throwable) {
            error.addSuppressed(cleanup)
        }
        throw error
    }
}

/** Creates a file atomically via a sibling staging directory. */
internal fun <T> createFileAtomically(path: Path, write: (OutputStream) -> T): T {
    check(!Files.exists(path, NOFOLLOW_LINKS)) { appString(R.string.name_already_in_use) }
    return withStagingDirectory(path.parent) { staging ->
        val file = staging.resolve(path.fileName)
        val result = Files.newOutputStream(file).use(write)
        Files.move(file, path)
        result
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
