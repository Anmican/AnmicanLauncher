/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import androidx.annotation.StringRes
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.tasks.TaskId

data class InstanceLock(
    val instanceId: String,
    @StringRes val labelRes: Int,
    val taskId: TaskId? = null,
    val forLaunch: Boolean = false,
)

internal fun Map<String, InstanceLock>.activeLock(name: String): InstanceLock? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

internal fun Map<String, InstanceLock>.isBusy(name: String): Boolean = activeLock(name) != null

internal class InstanceOperations {
    private val monitor = Any()
    private val mutableLocks = MutableStateFlow<Map<String, InstanceLock>>(emptyMap())
    private val mutableRevision = MutableStateFlow(0L)
    private val mutableVerificationRevision = MutableStateFlow(0L)
    private data class Verification(val directory: Path, val result: Deferred<Result<Unit>>)
    private val verifications = mutableMapOf<String, Verification>()

    val locks = mutableLocks.asStateFlow()
    val revision = mutableRevision.asStateFlow()
    val verificationRevision = mutableVerificationRevision.asStateFlow()

    fun activeLock(name: String): InstanceLock? = mutableLocks.value.activeLock(name)

    fun isBusy(name: String): Boolean = activeLock(name) != null

    fun tryAcquire(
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
        instance: InstalledInstance,
        scope: CoroutineScope,
        verify: suspend () -> Unit,
    ): Deferred<Result<Unit>>? {
        val key = instance.id.lowercase()
        var obsolete: Deferred<Result<Unit>>? = null
        val result = synchronized(monitor) {
            if (activeLock(instance.id)?.forLaunch == false) return null
            val existing = verifications[key]
            if (existing?.directory == instance.directory && !existing.result.isCancelled) {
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
                }.also { verifications[key] = Verification(instance.directory, it) }
            }
        }
        obsolete?.cancel()
        result.start()
        return result
    }

    fun bindTask(name: String, taskId: TaskId) = synchronized(monitor) {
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

    suspend fun <T> withLock(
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
