/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import androidx.annotation.StringRes
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.settings.InstanceSerializer
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionManifest

data class InstanceLock(
    val instanceId: String,
    @StringRes val labelRes: Int,
    val taskId: TaskId? = null,
    val forLaunch: Boolean = false,
)

internal fun Map<String, InstanceLock>.activeLock(name: String): InstanceLock? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

internal fun Map<String, InstanceLock>.isBusy(name: String): Boolean = activeLock(name) != null

class InstanceManager(val root: Path) {
    val versions: Path = root.resolve("versions")
    private val lifecycle = Mutex()
    private val _instances = MutableStateFlow<List<GameInstance>?>(null)
    val instances = _instances.asStateFlow()
    private val creating = mutableSetOf<String>()

    private fun open(id: String) = GameInstance(root, id, versions.resolve(id)).apply { load() }

    fun get(id: String): GameInstance {
        val list = _instances.value ?: initialSnapshot().versions
        return list.firstOrNull { it.id == id } ?: throw InvalidState(R.string.version_directory_missing)
    }

    fun requireCurrent(instance: GameInstance): GameInstance {
        check(_instances.value.orEmpty().any { it === instance }) { appString(R.string.reopen_instance_management) }
        return instance
    }

    private fun publish(list: List<GameInstance>) {
        val active = list.toSet()
        val obsolete = synchronized(monitor) {
            val stale = verifications.filterValues { it.instance !in active }
            verifications.keys.removeAll(stale.keys)
            stale.values
        }
        _instances.value = list.sortedBy { it.id }
        obsolete.forEach { it.result.cancel() }
    }

    // No half-built instance is published, even if a refresh happens during a download.
    suspend fun create(id: String, initialize: suspend (GameInstance) -> Unit): GameInstance {
        val instance = lifecycle.withLock {
            if (_instances.value == null) initialSnapshot()
            val directory = createInstance(id)
            creating.add(id)
            GameInstance(root, id, directory)
        }
        try {
            initialize(instance)
            instance.load()
            lifecycle.withLock {
                creating.remove(id)
                publish(_instances.value.orEmpty() + instance)
            }
            return instance
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) {
                instance.close()
                lifecycle.withLock {
                    creating.remove(id)
                    runCatching { deleteDirectory(instance.directory) }.exceptionOrNull()?.let(failure::addSuppressed)
                }
            }
            throw failure
        }
    }

    @Synchronized
    private fun initialSnapshot(): InstanceDirectorySnapshot {
        val current = _instances.value
        if (current != null) return InstanceDirectorySnapshot(current, occupied)
        return discover().also { publish(it.versions) }
    }

    @Volatile private var occupied: Set<String> = emptySet()

    internal fun snapshot(list: List<GameInstance>) = InstanceDirectorySnapshot(list, occupied)

    private fun discover(): InstanceDirectorySnapshot {
        val names = directoryNames()
        val previous = _instances.value.orEmpty().associateBy { it.id }
        val next = names.sorted().mapNotNull { id ->
            if (id in creating ||
                !Files.isDirectory(versions.resolve(id), java.nio.file.LinkOption.NOFOLLOW_LINKS)
            ) return@mapNotNull null
            val current = previous[id]
            if (current != null && isBusy(id)) current else open(id)
        }
        occupied = names - creating - next.map { it.id }.toSet()
        return InstanceDirectorySnapshot(next, names)
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (_instances.value == null) return@withLock initialSnapshot()
            val next = discover()
            withContext(NonCancellable) {
                val retained = next.versions.toSet()
                _instances.value.orEmpty().filterNot { it in retained }.forEach { it.close() }
                publish(next.versions)
            }
            next
        }
    }

    suspend fun findVanillaUpdates(manifest: VersionManifest): List<VanillaUpdate> {
        val releases = manifest.versions.orEmpty().associateBy { it.id }
        return (_instances.value ?: initialSnapshot().versions).mapNotNull { instance ->
            val name = instance.id
            runCatching {
                val directory = instance.directory
                if (!Files.isRegularFile(directory.resolve(GameInstance.VANILLA_JSON)) ||
                    !InstanceSettings.autoCheckVanillaUpdates(directory)
                ) return@runCatching null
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

    internal suspend fun delete(instance: GameInstance, cleanup: (String?) -> Unit = {}) =
        withLock(instance.id, labelRes = R.string.instance_lock_deleting) {
            withContext(Dispatchers.IO + NonCancellable) {
                lifecycle.withLock {
                    requireCurrent(instance)
                    instance.close()
                    val image = runCatching {
                        Files.newInputStream(instance.directory.resolve(".anmican/settings.json")).use {
                            InstanceSerializer.readFrom(it).landscapeImageId
                        }
                    }.getOrNull()
                    try {
                        deleteDirectory(instance.directory)
                        cleanup(image)
                    } finally {
                        replaceClosed(instance)
                    }
                }
            }
        }

    private fun replaceClosed(old: GameInstance, replacement: GameInstance? = null) {
        val next = replacement ?: if (Files.isDirectory(old.directory)) open(old.id) else null
        publish(_instances.value.orEmpty() - old + listOfNotNull(next))
    }

    private fun deleteDirectory(directory: Path) {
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

    suspend fun rename(instance: GameInstance, name: String): GameInstance {
        if (instance.id == name) return requireCurrent(instance)
        return withLock(instance.id, name, labelRes = R.string.instance_lock_renaming) {
            withContext(Dispatchers.IO + NonCancellable) {
                lifecycle.withLock {
                    requireCurrent(instance)
                    val destination = availableInstanceDir(name)
                    instance.close()
                    try {
                        moveDirectory(instance, destination, name)
                        open(name).also { replaceClosed(instance, it) }
                    } catch (failure: Exception) {
                        replaceClosed(instance)
                        throw failure
                    }
                }
            }
        }
    }

    private fun moveDirectory(instance: GameInstance, destination: Path, name: String) {
        val source = instance.directory
        val old = instance.id
        val split = instance.isSplit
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

    private val monitor = Any()
    private val mutableLocks = MutableStateFlow<Map<String, InstanceLock>>(emptyMap())
    private val mutableRevision = MutableStateFlow(0L)
    private val mutableVerificationRevision = MutableStateFlow(0L)
    private data class Verification(val instance: GameInstance, val result: Deferred<Result<Unit>>)
    private val verifications = mutableMapOf<String, Verification>()

    val locks = mutableLocks.asStateFlow()
    val revision = mutableRevision.asStateFlow()
    val verificationRevision = mutableVerificationRevision.asStateFlow()

    fun activeLock(name: String): InstanceLock? = mutableLocks.value.activeLock(name)

    fun isBusy(name: String): Boolean = activeLock(name) != null

    internal fun tryAcquire(
        vararg names: String,
        @StringRes labelRes: Int,
        taskId: TaskId? = null,
    ): Boolean = acquire(names, labelRes, taskId, forLaunch = false)

    private fun acquire(
        names: Array<out String>, @StringRes labelRes: Int, taskId: TaskId?, forLaunch: Boolean,
    ): Boolean {
        val invalidated = synchronized(monitor) {
            if (names.any(::isBusy)) return false
            // Remove the old generation before publishing the lock. Its Deferred is never reused.
            val previous = if (forLaunch) emptyList() else names.mapNotNull {
                verifications.remove(it.lowercase())?.result
            }
            mutableLocks.update { current ->
                current + names.associateWith { InstanceLock(it, labelRes, taskId, forLaunch) }
            }
            if (!forLaunch) mutableVerificationRevision.update { it + 1 }
            previous
        }
        invalidated.forEach { it.cancel() }
        return true
    }

    fun verifyResources(
        instance: GameInstance,
        scope: CoroutineScope,
        verify: suspend () -> Unit,
    ): Deferred<Result<Unit>>? {
        val key = instance.id.lowercase()
        var obsolete: Deferred<Result<Unit>>? = null
        val result = synchronized(monitor) {
            if (activeLock(instance.id)?.forLaunch == false) return null
            val existing = verifications[key]
            if (existing?.instance === instance && !existing.result.isCancelled) {
                existing.result
            } else {
                obsolete = existing?.result
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        verify()
                        Result.success(Unit)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }.also { verifications[key] = Verification(instance, it) }
            }
        }
        obsolete?.cancel()
        result.start()
        return result
    }

    internal fun bindTask(name: String, taskId: TaskId) = synchronized(monitor) {
        mutableLocks.update { current ->
            val existing = current[name] ?: return@update current
            current + (name to existing.copy(taskId = taskId))
        }
    }

    fun release(vararg names: String) = synchronized(monitor) {
        val releasedModification = names.any { mutableLocks.value[it]?.forLaunch == false }
        mutableLocks.update { current -> current - names.toSet() }
        if (releasedModification) mutableVerificationRevision.update { it + 1 }
    }

    fun notifyChanged() {
        mutableRevision.update { it + 1 }
    }

    internal suspend fun <T> withLock(
        vararg names: String,
        @StringRes labelRes: Int,
        taskId: TaskId? = null,
        forLaunch: Boolean = false,
        action: suspend () -> T,
    ): T {
        check(acquire(names, labelRes, taskId, forLaunch)) {
            appString(R.string.instance_busy_try_again_later)
        }
        try {
            return action()
        } finally {
            release(*names)
        }
    }
}

data class VanillaUpdate(
    val instanceId: String,
    val directory: Path,
    val localSha1: String,
    val summary: VersionManifest.VersionSummary,
)

class InstanceDirectorySnapshot internal constructor(
    val versions: List<GameInstance> = emptyList(),
    private val names: Set<String> = emptySet(),
) {
    fun isNameOccupied(name: String): Boolean = names.containsInstanceName(name) || versions.any { it.id.equals(name, ignoreCase = true) }
}

private fun Set<String>.containsInstanceName(name: String): Boolean =
    any { it.equals(name, ignoreCase = true) }
