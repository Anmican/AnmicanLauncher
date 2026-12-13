/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import org.anmican.launcher.components.common.storage.ComponentDirectoryStorage

internal data class LocalMod(val filename: String) {
    val enabled: Boolean get() = !filename.endsWith(".disabled", true)
    val jarName: String get() = if (enabled) filename else filename.dropLast(".disabled".length)

    companion object {
        fun visible(filename: String): Boolean =
            filename.endsWith(".jar", true) || filename.endsWith(".jar.disabled", true)
    }
}

internal class InstanceModFiles(private val instanceDirectory: Path) {
    private val directory = instanceDirectory.resolve("mods")

    fun list(): List<LocalMod> {
        checkDirectory()
        if (Files.notExists(directory, NOFOLLOW_LINKS)) return emptyList()
        return Files.list(directory).use { paths ->
            paths.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }
                .map { it.fileName.toString() }
                .filter(LocalMod::visible)
                .map(::LocalMod)
                .toList()
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.jarName })
        }
    }

    fun path(mod: LocalMod): Path {
        check(LocalMod.visible(mod.filename))
        val path = child(mod.filename)
        check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "模组文件已不存在" }
        return path
    }

    fun setEnabled(mod: LocalMod, enabled: Boolean) {
        if (mod.enabled == enabled) return
        val source = path(mod)
        val destination = child(if (enabled) mod.jarName else "${mod.jarName}.disabled")
        check(list().none { it.filename.equals(destination.fileName.toString(), true) }) {
            "同名文件已存在，无法更改启用状态"
        }
        Files.move(source, destination)
    }

    fun remove(mod: LocalMod) {
        Files.delete(path(mod))
    }

    fun importJar(filename: String, checkActive: () -> Unit = {}, open: () -> InputStream) {
        destination(filename)
        staging { stage ->
            val jar = stage.resolve("import.jar")
            open().use { Files.copy(it, jar) }
            checkActive()
            publish(filename, jar)
        }
    }

    suspend fun <T> stageDownload(action: suspend (Path) -> T): T =
        staging { action(it) }

    fun destination(filename: String): Path {
        check(filename.endsWith(".jar", true)) { "请选择 JAR 模组文件" }
        val destination = child(filename)
        check(list().none { it.jarName.equals(filename, true) } && Files.notExists(destination, NOFOLLOW_LINKS)) {
            "已有同名模组：$filename"
        }
        return destination
    }

    fun publish(filename: String, source: Path) {
        val destination = destination(filename)
        ZipFile(source.toFile()).use { check(it.size() > 0) { "空的 JAR 文件：$filename" } }
        Files.createDirectories(directory)
        Files.move(source, destination)
    }

    private inline fun <T> staging(action: (Path) -> T): T {
        checkDirectory()
        val stage = Files.createTempDirectory(instanceDirectory, ".mod-install-")
        try {
            return action(stage)
        } finally {
            ComponentDirectoryStorage.deleteTree(stage)
        }
    }

    private fun child(name: String): Path {
        require(name.isNotBlank() && name.none { it.isISOControl() || it in "<>:\"/\\|?*" }) { "无效的模组文件名" }
        val path = directory.resolve(name).normalize()
        require(path.parent == directory) { "无效的模组文件名" }
        checkDirectory()
        return path
    }

    private fun checkDirectory() {
        check(Files.isDirectory(instanceDirectory, NOFOLLOW_LINKS)) { "实例的路径不是可用文件夹" }
        check(Files.notExists(directory, NOFOLLOW_LINKS) || Files.isDirectory(directory, NOFOLLOW_LINKS)) {
            "实例的 mods 路径不是普通文件夹"
        }
    }
}
