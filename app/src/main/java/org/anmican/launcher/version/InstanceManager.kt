/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.version.metadata.SupportedVersions
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest

/** Resolve the configured root once per operation. Callers identify instances only by ID. */
class InstanceManager(
    private val root: Path,
    private val versions: Path = root.resolve("versions")
) {
    fun get(instanceId: String): GameInstance = GameInstance(
        root.toAbsolutePath().normalize(), instanceId,
        instanceDir(instanceId).toAbsolutePath().normalize()
    )

    fun create(instanceId: String): GameInstance {
        createInstance(instanceId)
        return get(instanceId)
    }

    fun installation(id: String): InstalledInstance? =
        runCatching { describe(id) }.getOrNull()?.takeIf { it.configurationError == null }

    private fun describe(id: String): InstalledInstance {
        val instance = get(id)
        val version = instance.versionJson
        val validation = runCatching {
            instance.metadataError?.let { throw it }
            checkNotNull(version) {
                if (Files.notExists(instance.jsonPath)) appString(R.string.missing_version_json) else appString(R.string.cannot_read_version_json)
            }.validate()
        }
        return InstalledInstance(
            id,
            instance.minecraftVersion,
            directory = instance.directory,
            loaderName = instance.modLoader?.displayName,
            loaderVersion = instance.loaderVersion,
            configurationError = validation.exceptionOrNull()?.message,
            launchable = validation.isSuccess && version != null && SupportedVersions.isSupported(
                version
            ),
        )
    }

    fun scan(): InstanceDirectorySnapshot {
        val names = directoryNames()
        val versions = names.sorted().mapNotNull { name ->
            if (GameInstance.validateName(name) != null || !Files.isDirectory(instanceDir(name))) null
            else describe(name)
        }
        return InstanceDirectorySnapshot(versions, names)
    }

    fun installed(): List<InstalledInstance> =
        scan().versions.filter { it.configurationError == null }


    suspend fun findVanillaUpdates(manifest: VersionManifest): List<VanillaUpdate> {
        val releases = manifest.versions.orEmpty().associateBy { it.id }
        return directoryNames().sorted().mapNotNull { name ->
            runCatching {
                val directory = instanceDir(name)
                if (!Files.isRegularFile(directory.resolve(GameInstance.VANILLA_JSON)) ||
                    !InstanceSettings.autoCheckVanillaUpdates(directory)
                ) return@runCatching null
                val instance = get(name)
                val bytes = instance.readVanilla() ?: return@runCatching null
                val id = VersionJson.fromJsonObject(GameInstance.parseMetadata(bytes)).id
                val summary = releases[id] ?: return@runCatching null
                val remoteSha1 = summary.sha1 ?: return@runCatching null
                val localSha1 = Sha1.hex(bytes)
                if (localSha1.equals(remoteSha1, ignoreCase = true)) null
                else VanillaUpdate(name, instance.directory, localSha1, summary)
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
    }

    /** Saves, options, mods and resource packs belong to the instance. */
    fun instanceDir(id: String): Path {
        GameInstance.validateName(id)?.let { throw GameInstance.InvalidNameException(it) }
        return versions.resolve(id)
    }

    class NameOccupiedException : IllegalStateException()

    internal fun availableInstanceDir(name: String): Path {
        val dir = instanceDir(name)
        if (directoryNames().containsInstanceName(name)) throw NameOccupiedException()
        return dir
    }

    private fun createInstance(name: String): Path {
        val dir = availableInstanceDir(name)
        Files.createDirectories(dir.parent)
        try {
            Files.createDirectory(dir)
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            throw NameOccupiedException()
        }
        return dir
    }

    private fun directoryNames(): Set<String> {
        val parent = versions
        if (!Files.isDirectory(parent)) return emptySet()
        return Files.list(parent)
            .use { it.map { path -> path.fileName.toString() }.toList().toSet() }
    }

    /** Delete an instance directory and its contents. */
    fun delete(name: String) {
        synchronized(InstanceSettings) {
            val directory = instanceDir(name)
            if (Files.notExists(directory)) return
            InstanceSettings.close(directory)
            Files.walkFileTree(directory, object : java.nio.file.SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attributes: java.nio.file.attribute.BasicFileAttributes
                ): java.nio.file.FileVisitResult {
                    Files.delete(file)
                    return java.nio.file.FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    dir: Path,
                    failure: java.io.IOException?
                ): java.nio.file.FileVisitResult {
                    if (failure != null) throw failure
                    Files.delete(dir)
                    return java.nio.file.FileVisitResult.CONTINUE
                }
            })
        }
    }

    fun rename(old: String, name: String) {
        synchronized(InstanceSettings) {
            if (old == name) return
            val source = instanceDir(old)
            val destination = availableInstanceDir(name)
            if (!Files.isDirectory(source)) throw InvalidState(R.string.version_directory_missing)
            val split = get(old).isSplit
            InstanceSettings.close(source)
            try {
                Files.move(source, destination)
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                throw NameOccupiedException()
            }
            if (split) return
            val renamed = mutableListOf<Pair<Path, Path>>()
            try {
                for (suffix in listOf(".json", ".jar", ".jar.part")) {
                    val before = destination.resolve("$old$suffix")
                    val after = destination.resolve("$name$suffix")
                    if (Files.exists(before)) {
                        Files.move(before, after)
                        renamed += before to after
                    }
                }
            } catch (failure: Exception) {
                for ((before, after) in renamed.asReversed()) {
                    runCatching { Files.move(after, before) }.exceptionOrNull()
                        ?.let(failure::addSuppressed)
                }
                runCatching { Files.move(destination, source) }.exceptionOrNull()
                    ?.let(failure::addSuppressed)
                throw failure
            }
        }
    }

}

data class VanillaUpdate(
    val instanceId: String,
    val directory: Path,
    val localSha1: String,
    val summary: VersionManifest.VersionSummary,
)

/** Instance identity is separate from its Minecraft version and loader. */
data class InstalledInstance(
    val id: String,
    val minecraftVersion: String?,
    val directory: Path,
    val loaderName: String? = null,
    val loaderVersion: String? = null,
    val configurationError: String? = null,
    val launchable: Boolean = configurationError == null,
)

class InstanceDirectorySnapshot internal constructor(
    val versions: List<InstalledInstance> = emptyList(),
    private val names: Set<String> = emptySet(),
) {
    fun isNameOccupied(name: String): Boolean = names.containsInstanceName(name)
}

private fun Set<String>.containsInstanceName(name: String): Boolean =
    any { it.equals(name, ignoreCase = true) }
