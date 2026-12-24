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
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.storage.deleteTree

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

    fun listInstalled(): List<InstalledMod> =
        list().mapNotNull { mod ->
            val file = runCatching { path(mod) }.getOrNull() ?: return@mapNotNull null
            InstalledMod(mod, ModFileCache.metadata(file))
        }

    fun path(mod: LocalMod): Path {
        check(LocalMod.visible(mod.filename))
        val path = child(mod.filename)
        check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { appString(R.string.mod_file_missing) }
        return path
    }

    fun setEnabled(mod: LocalMod, enabled: Boolean) {
        if (mod.enabled == enabled) return
        val source = child(mod.filename)
        val destination = child(if (enabled) mod.jarName else "${mod.jarName}.disabled")
        if (Files.isRegularFile(source, NOFOLLOW_LINKS)) {
            check(list().none { it.filename.equals(destination.fileName.toString(), true) }) {
                appString(R.string.mod_file_conflict_toggle)
            }
            Files.move(source, destination)
        } else if (!Files.isRegularFile(destination, NOFOLLOW_LINKS)) {
            throw IllegalStateException(appString(R.string.mod_file_missing))
        }
    }

    fun enableExclusively(target: LocalMod, groupPeers: List<LocalMod>) {
        for (peer in groupPeers) {
            if (!peer.filename.equals(target.filename, ignoreCase = true) && peer.enabled) {
                if (Files.isRegularFile(child(peer.filename), NOFOLLOW_LINKS)) {
                    setEnabled(peer, false)
                }
            }
        }
        if (!target.enabled) {
            setEnabled(target, true)
        }
    }

    fun disableAll(mods: List<LocalMod>) {
        for (mod in mods) {
            if (mod.enabled && Files.isRegularFile(child(mod.filename), NOFOLLOW_LINKS)) {
                setEnabled(mod, false)
            }
        }
    }

    fun disableMatchingModIds(modIds: Set<String>, excludeFilenames: Set<String> = emptySet()) {
        if (modIds.isEmpty()) return
        val normalizedIds = modIds.map { it.lowercase() }.toSet()
        val normalizedExcludes = excludeFilenames.map { it.lowercase() }.toSet()
        for (mod in listInstalled()) {
            val id = mod.metadata.modId?.lowercase() ?: continue
            if (mod.enabled && id in normalizedIds && mod.jarName.lowercase() !in normalizedExcludes) {
                setEnabled(mod.file, false)
            }
        }
    }

    fun remove(mod: LocalMod) {
        check(LocalMod.visible(mod.filename))
        Files.deleteIfExists(child(mod.filename))
    }

    fun importJar(filename: String, checkActive: () -> Unit = {}, open: () -> InputStream) {
        destination(filename)
        staging { stage ->
            val jar = stage.resolve("import.jar")
            open().use { Files.copy(it, jar) }
            checkActive()
            ZipFile(jar.toFile()).use {
                check(it.size() > 0) { appString(R.string.mod_empty_jar_file, filename) }
            }
            val importedModId = readLocalModMetadata(jar.toFile()).modId
            if (!importedModId.isNullOrBlank()) {
                disableMatchingModIds(setOf(importedModId), setOf(filename))
            }
            publish(filename, jar)
        }
    }

    suspend fun <T> stageDownload(action: suspend (Path) -> T): T =
        staging { action(it) }

    fun destination(filename: String): Path {
        check(filename.endsWith(".jar", true)) { appString(R.string.mod_select_jar_file) }
        val destination = child(filename)
        check(list().none { it.jarName.equals(filename, true) } && Files.notExists(destination, NOFOLLOW_LINKS)) {
            appString(R.string.mod_file_already_exists, filename)
        }
        return destination
    }

    fun publish(filename: String, source: Path) {
        val destination = destination(filename)
        ZipFile(source.toFile()).use {
            check(it.size() > 0) { appString(R.string.mod_empty_jar_file, filename) }
        }
        Files.createDirectories(directory)
        Files.move(source, destination)
    }

    private inline fun <T> staging(action: (Path) -> T): T {
        checkDirectory()
        val stage = Files.createTempDirectory(instanceDirectory, ".mod-install-")
        try {
            return action(stage)
        } finally {
            deleteTree(stage)
        }
    }

    private fun child(name: String): Path {
        require(name.isNotBlank() && name.none { it.isISOControl() || it in "<>:\"/\\|?*" }) {
            appString(R.string.mod_invalid_filename)
        }
        val path = directory.resolve(name).normalize()
        require(path.parent == directory) { appString(R.string.mod_invalid_filename) }
        checkDirectory()
        return path
    }

    private fun checkDirectory() {
        check(Files.isDirectory(instanceDirectory, NOFOLLOW_LINKS)) {
            appString(R.string.mod_invalid_instance_dir)
        }
        check(Files.notExists(directory, NOFOLLOW_LINKS) || Files.isDirectory(directory, NOFOLLOW_LINKS)) {
            appString(R.string.mod_invalid_mods_dir)
        }
    }
}
