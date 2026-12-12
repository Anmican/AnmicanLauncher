/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.content.res.AssetManager
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.launcher.jre.JreArchive
import org.anmican.launcher.jre.JreImage
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path

internal class JreStorage(private val root: Path) {
    fun image(id: String): JreImage {
        require(validId(id)) { "无效的 JRE 名称" }
        return JreImage(root.resolve(id))
    }

    fun checkForLaunch(id: String, minimumJavaVersion: Int) {
        val image = image(id)
        acquireUse(image).use {
            check(!Files.exists(image.home.resolve(".importing"))) { "JRE 导入未完成" }
            image.requireLaunchable(minimumJavaVersion)
        }
    }

    fun acquireUse(image: JreImage) = ComponentStorage(image.home).acquireUse()

    fun remove(id: String) = ComponentStorage(image(id).home).remove()

    fun bundledNames(assets: AssetManager): List<String> =
        bundledArchiveEntries(assets.list("jre")).keys.toList()

    fun installBundled(assets: AssetManager, name: String, id: String, progress: (String) -> Unit) {
        val assetPath =
            requireNotNull(bundledArchiveEntries(assets.list("jre"))[name]) { "未找到此内置 JRE" }
        assets.open(assetPath).use { input ->
            importArchive(input, id, progress)
        }
    }

    fun importArchive(input: InputStream, id: String, progress: (String) -> Unit = {}): JreImage =
        install(id) { JreArchive.unpackInto(input, it, progress) }

    private fun install(id: String, populate: (Path) -> Unit): JreImage {
        val image = image(id)
        val occupied = entries { path ->
            val name = path.fileName.toString()
            !name.startsWith('.') && !Files.exists(path.resolve(".importing"), NOFOLLOW_LINKS)
        }
        check(occupied.none { it.equals(id, ignoreCase = true) }) { "名称已存在" }
        ComponentStorage(image.home).createDirectory(populate)
        return image
    }

    private fun entries(include: (Path) -> Boolean): List<String> = try {
        Files.newDirectoryStream(root).use { paths ->
            paths.filter(include).map { it.fileName.toString() }
        }
    } catch (_: NoSuchFileException) {
        emptyList()
    }

    companion object {
        internal fun bundledArchiveEntries(entries: Array<String>?): Map<String, String> =
            entries.orEmpty()
                .mapNotNull { fileName ->
                    val lower = fileName.lowercase()
                    val suffixLength = when {
                        lower.endsWith(".tar.zst") -> ".tar.zst".length
                        lower.endsWith(".tar.xz") -> ".tar.xz".length
                        else -> return@mapNotNull null
                    }
                    val displayName = fileName.dropLast(suffixLength)
                    if (!validId(displayName)) return@mapNotNull null
                    displayName to "jre/$fileName"
                }
                .sortedBy { it.first }
                .toMap(LinkedHashMap())

        private fun validId(id: String): Boolean = id.isNotBlank() && id == id.trim() &&
                !id.startsWith('.') && !id.endsWith('.') &&
                id.none { it.isISOControl() || it in "<>:\"/\\|?*" } &&
                id.toByteArray(Charsets.UTF_8).size <= 200
    }
}
