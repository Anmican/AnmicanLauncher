/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.content.res.AssetManager
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.storage.ComponentDirectoryStorage
import org.anmican.launcher.jre.JreArchive
import org.anmican.launcher.jre.JreImage
import org.anmican.launcher.resolveString

internal class JreStorage(private val root: Path) {
    fun image(id: String): JreImage {
        if (!validId(id)) throw InvalidInput(R.string.invalid_jre_name)
        return JreImage(root.resolve(id), resolveString)
    }

    fun installedIds(): List<String> = entries { path ->
        val id = path.fileName.toString()
        validId(id) && Files.isDirectory(path, NOFOLLOW_LINKS) &&
                !Files.exists(path.resolve(".importing"), NOFOLLOW_LINKS)
    }.sorted()

    fun acquireForLaunch(image: JreImage, minimumJavaVersion: Int): AutoCloseable {
        val lease = acquireUse(image)
        try {
            if (Files.exists(image.home.resolve(".importing")))
                throw InvalidState(R.string.jre_import_incomplete)
            image.requireLaunchable(minimumJavaVersion)
            return lease
        } catch (error: Throwable) {
            runCatching { lease.close() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    fun acquireUse(image: JreImage) = ComponentDirectoryStorage(image.home).acquireUse()

    fun remove(id: String) = ComponentDirectoryStorage(image(id).home).remove()

    fun bundledNames(assets: AssetManager): List<String> =
        bundledArchiveEntries(assets.list("jre")).keys.toList()

    fun installBundled(assets: AssetManager, name: String, id: String, progress: (String) -> Unit) {
        val assetPath = requireNotNull(bundledArchiveEntries(assets.list("jre"))[name]) { appString(R.string.bundled_jre_not_found) }
        assets.open(assetPath).use { input ->
            importArchive(input, id, progress)
        }
    }

    fun importArchive(input: InputStream, id: String, progress: (String) -> Unit = {}): JreImage =
        install(id) { JreArchive.unpackInto(input, it, resolveString, progress) }

    private fun install(id: String, populate: (Path) -> Unit): JreImage {
        val image = image(id)
        val occupied = entries { path ->
            val name = path.fileName.toString()
            !name.startsWith('.') && !Files.exists(path.resolve(".importing"), NOFOLLOW_LINKS)
        }
        if (occupied.any { it.equals(id, ignoreCase = true) })
            throw InvalidState(R.string.name_already_in_use)
        ComponentDirectoryStorage(image.home).create(populate)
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
