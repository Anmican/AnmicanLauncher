/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.storage

import org.anmican.launcher.utils.FileLease
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** One independently removable component, stored as a file or directory. */
internal class ComponentStorage(val path: Path) {
    private val lockFile = path.resolveSibling(".${path.fileName}.lock")

    fun acquireUse(): FileLease = acquire(true, "此组件正在安装或删除中，请稍后再试。")
    private fun acquire(shared: Boolean, busyMessage: String): FileLease =
        FileLease.acquire(lockFile, shared, busyMessage)

    private fun <T> exclusive(busyMessage: String, action: () -> T): T =
        acquire(false, busyMessage).use { action() }

    fun createDirectory(populate: (Path) -> Unit) = exclusive("此组件正在使用、检测或安装中，请稍后再试。") {
        if (Files.isDirectory(path, NOFOLLOW_LINKS) && Files.exists(path.resolve(".importing"), NOFOLLOW_LINKS)) {
            deleteTree(path)
        }
        check(!Files.exists(path, NOFOLLOW_LINKS)) { "名称已存在" }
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

    fun <T> createFile(write: (OutputStream) -> T): T = exclusive("此组件正在使用、检测或安装中，请稍后再试。") {
        check(!Files.exists(path, NOFOLLOW_LINKS)) { "名称已存在" }
        withStagingDirectory(path.parent) { staging ->
            val file = staging.resolve(path.fileName)
            val result = Files.newOutputStream(file).use(write)
            Files.move(file, path)
            result
        }
    }

    fun remove() = exclusive("此组件正在使用、检测或安装中，请完成操作或退出游戏后再删除。") {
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
