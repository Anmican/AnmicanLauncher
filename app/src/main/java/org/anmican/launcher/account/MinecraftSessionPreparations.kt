/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async

/** The account owns preparation. Cancelling an individual awaiter leaves the shared request intact. */
internal class MinecraftSessionPreparations(
    private val scope: CoroutineScope,
    private val refresh: suspend (LauncherAccount) -> MinecraftSession,
) {
    private val sessionMonitor = Any()
    private val sessions = mutableMapOf<String, Deferred<Result<MinecraftSession>>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun prepare(account: LauncherAccount): Deferred<Result<MinecraftSession>>? {
        if (account.type != AccountType.MICROSOFT) return null
        return synchronized(sessionMonitor) {
            val existing = sessions[account.id]
            if (existing != null && !existing.isCancelled &&
                (!existing.isCompleted || existing.getCompleted().let {
                    it.isFailure || it.getOrNull()?.refreshAfter?.hasNotPassedNow() == true
                })
            ) {
                existing
            } else {
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        Result.success(refresh(account))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }.also { sessions[account.id] = it }
            }
        }.also { it.start() }
    }

    suspend fun await(account: LauncherAccount, preparation: Deferred<Result<MinecraftSession>>): MinecraftSession {
        val result = preparation.await()
        if (result.isFailure) synchronized(sessionMonitor) {
            if (sessions[account.id] === preparation) sessions.remove(account.id)
        }
        return result.getOrThrow()
    }

    fun invalidate(id: String) {
        synchronized(sessionMonitor) { sessions.remove(id) }?.cancel()
    }

    fun remember(session: MinecraftSession) {
        synchronized(sessionMonitor) {
            sessions.put(session.account.id, CompletableDeferred(Result.success(session)))
        }?.cancel()
    }
}
