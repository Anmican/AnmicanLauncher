/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.settings.Settings

internal object AccountManager {
    private lateinit var app: Application
    private val microsoftCredentials by lazy { MicrosoftCredentials(app) }
    private val microsoftAuth by lazy { MicrosoftAuth() }
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var signIn: Job? = null
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val sessions = MinecraftSessionPreparations(sessionScope, ::refresh)

    enum class Operation { Idle, Saving, SigningIn, Verifying }
    private val status = MutableStateFlow(Operation.Idle)
    val operation = status.asStateFlow()
    val catalog: Flow<AccountCatalog> = Settings.data.map { it.account }.distinctUntilChanged()

    fun initialize(application: Application) {
        app = application
        if (Application.getProcessName() == application.applicationInfo.processName) {
            scope.launch {
                try {
                    retryPendingDeletes()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("AccountManager", appString(R.string.credential_cleanup_will_retry_on_startup), error)
                }
            }
        }
    }

    private suspend fun update(change: (AccountCatalog) -> AccountCatalog) {
        Settings.updateData { it.copy(account = change(it.account)) }
    }

    private suspend fun edit(action: suspend () -> Unit) = lock.withLock {
        status.value = Operation.Saving
        try {
            action()
        } finally {
            signIn = null
            status.value = Operation.Idle
        }
    }

    suspend fun select(id: String) = edit { update { it.select(id) } }

    suspend fun saveOffline(id: String?, name: String) = edit {
        update { it.saveOffline(id, name) }
    }

    suspend fun remove(id: String) {
        sessions.invalidate(id)
        edit {
            sessions.invalidate(id)
            // Commit the removal and cleanup marker together before touching credentials.
            update { it.remove(id) }
            cleanCredentials(id)
        }
    }

    private suspend fun retryPendingDeletes() = lock.withLock {
        for (id in Settings.data.first().account.pendingCredentialDeletes) cleanCredentials(id)
    }

    private suspend fun cleanCredentials(id: String) {
        val catalog = Settings.data.first().account
        if (id !in catalog.pendingCredentialDeletes) return
        if (catalog.entries.none { it.id == id }) microsoftCredentials.remove(id)
        update { it.copy(pendingCredentialDeletes = it.pendingCredentialDeletes - id) }
    }

    fun signInMicrosoft(expectedId: String?, onError: (Exception) -> Unit) {
        scope.launch {
            try {
                authorize(expectedId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onError(error)
            }
        }
    }

    private suspend fun authorize(expectedId: String?) = edit {
        signIn = currentCoroutineContext().job
        status.value = Operation.SigningIn
        val tokens = MicrosoftOAuthFlow.authorize(app, microsoftAuth) {
            status.value = Operation.Verifying
        }
        val session = microsoftAuth.minecraft(tokens.accessToken)
        if (expectedId != null && session.account.id != expectedId)
            throw InvalidState(R.string.original_account_required)
        val refresh = tokens.refreshToken ?: throw InvalidState(R.string.refresh_token_missing)
        status.value = Operation.Saving
        withContext(NonCancellable) {
            val id = session.account.id
            // A failed first login must also leave a recoverable cleanup marker.
            update { catalog ->
                if (catalog.entries.any { it.id == id }) catalog
                else catalog.copy(pendingCredentialDeletes = catalog.pendingCredentialDeletes + id)
            }
            microsoftCredentials.write(id, refresh)
            update { it.saveMicrosoft(session.account) }
            sessions.remember(session)
        }
    }

    fun cancelSignIn() {
        if (status.value == Operation.SigningIn || status.value == Operation.Verifying) signIn?.cancel()
    }

    private suspend fun refresh(account: LauncherAccount) = lock.withLock {
        if (Settings.data.first().account.entries.none { it.id == account.id })
            throw InvalidState(R.string.account_removed)
        val refresh = checkNotNull(microsoftCredentials.read(account.id)) {
            appString(R.string.credentials_unavailable)
        }
        val tokens = microsoftAuth.refresh(refresh)
        tokens.refreshToken?.let { microsoftCredentials.write(account.id, it) }
        microsoftAuth.minecraft(tokens.accessToken).also { session ->
            if (session.account.id != account.id)
                throw InvalidState(R.string.minecraft_profile_mismatch)
            if (session.account != account) {
                update { it.saveMicrosoft(session.account) }
            }
        }
    }
}
