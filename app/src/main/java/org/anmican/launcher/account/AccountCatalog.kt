/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import java.util.UUID
import kotlinx.serialization.Serializable
import org.anmican.launcher.Messages

/** Account metadata and selection. Microsoft credentials belong in a separate store. */
@Serializable
data class AccountCatalog(
    val entries: List<LauncherAccount> = emptyList(),
    val selectedId: String? = null,
    internal val pendingCredentialDeletes: Set<String> = emptySet(),
) {
    val selected: LauncherAccount? get() = entries.firstOrNull { it.id == selectedId }

    internal fun select(id: String): AccountCatalog {
        require(entries.any { it.id == id }) { Messages.accountDoesNotExist }
        return copy(selectedId = id)
    }

    fun offlineNameError(id: String?, name: String): String? {
        val normalized = name.trim()
        return when {
            normalized.isEmpty() || name.any { it.isISOControl() } -> Messages.enterAValidPlayerName
            entries.any { it.id != id && it.type == AccountType.OFFLINE && it.name == normalized } -> Messages.duplicateOfflineName
            else -> null
        }
    }

    internal fun saveOffline(id: String?, name: String): AccountCatalog {
        offlineNameError(id, name)?.let { throw IllegalArgumentException(it) }
        val normalized = name.trim()
        if (id == null) {
            return copy(
                entries = entries + LauncherAccount(
                    UUID.randomUUID().toString(),
                    normalized,
                    AccountType.OFFLINE
                )
            )
        }
        require(entries.any { it.id == id && it.type == AccountType.OFFLINE }) { Messages.offlineAccountMissing }
        return copy(entries = entries.map { if (it.id == id) it.copy(name = normalized) else it })
    }

    internal fun saveMicrosoft(account: LauncherAccount): AccountCatalog {
        val index = entries.indexOfFirst { it.id == account.id }
        val updated = if (index < 0) entries + account else entries.map { if (it.id == account.id) account else it }
        return copy(entries = updated, pendingCredentialDeletes = pendingCredentialDeletes - account.id)
    }

    internal fun remove(id: String): AccountCatalog = copy(
        pendingCredentialDeletes = if (entries.any { it.id == id && it.type == AccountType.MICROSOFT })
            pendingCredentialDeletes + id else pendingCredentialDeletes,
        entries = entries.filterNot { it.id == id },
        selectedId = selectedId.takeUnless { it == id },
    )
}
