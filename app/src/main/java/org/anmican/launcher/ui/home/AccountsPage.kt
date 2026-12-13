/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.Messages
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.account.AccountType

internal val AccountType.label: String
    get() = when (this) {
        AccountType.OFFLINE -> Messages.offlineAccount
        AccountType.MICROSOFT -> Messages.microsoftAccount
    }

@Composable
internal fun AccountsPage(
    accounts: AccountCatalog,
    busy: Boolean,
    signingIn: Boolean,
    verifying: Boolean,
    onSelect: (String) -> Unit,
    onSaveOffline: (String?, String, () -> Unit) -> Unit,
    onRemove: (String, () -> Unit) -> Unit,
    onMicrosoft: (String?) -> Unit,
    onCancelSignIn: () -> Unit,
) {
    var choosingType by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        org.anmican.launcher.ui.PageHeader(true, 128) { roomy ->
            Text(
                Messages.accounts,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (roomy) TextButton(onClick = { choosingType = true }, enabled = !busy) {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(org.anmican.launcher.R.drawable.ic_add),
                    null
                )
                Text(Messages.addAccount)
            } else androidx.compose.material3.IconButton(
                onClick = { choosingType = true },
                enabled = !busy
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(org.anmican.launcher.R.drawable.ic_add),
                    Messages.addAccount
                )
            }
        }
        if (signingIn) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val message =
                    if (verifying) Messages.authorizedVerifyingMinecraftAccount else Messages.completeMicrosoftAuthorizationInYourBrowser
                Text(message, Modifier.weight(1f))
                TextButton(onClick = onCancelSignIn) { Text(Messages.cancelSignIn) }
            }
        }
        if (accounts.entries.isEmpty()) {
            Text(Messages.noAccountsHint, style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(accounts.entries, key = { it.id }) { account ->
                val selected = account.id == accounts.selectedId
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .widthIn(min = 220.dp)
                                .selectable(
                                    selected,
                                    enabled = !busy,
                                    role = Role.RadioButton
                                ) { onSelect(account.id) }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = !busy)
                            PlayerAvatar(account)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    account.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(account.type.label, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (account.type == AccountType.OFFLINE) {
                            TextButton(enabled = !busy, onClick = {
                                editingId = account.id
                                name = account.name
                                editing = true
                            }) { Text(Messages.rename) }
                        } else {
                            TextButton(
                                enabled = !busy,
                                onClick = { onMicrosoft(account.id) }) { Text(Messages.signInAgain) }
                        }
                        TextButton(
                            enabled = !busy,
                            onClick = { removingId = account.id }) { Text(Messages.remove) }
                    }
                }
            }
        }
    }

    if (choosingType) {
        AlertDialog(
            onDismissRequest = { choosingType = false },
            title = { Text(Messages.addAccount) },
            text = {
                Column {
                    TextButton(onClick = {
                        choosingType = false
                        editingId = null
                        name = ""
                        editing = true
                    }) { Text(Messages.createOfflineAccount) }
                    TextButton(enabled = !busy, onClick = {
                        choosingType = false
                        onMicrosoft(null)
                    }) { Text(Messages.signInWithMicrosoft) }
                }
            },
            confirmButton = { TextButton(onClick = { choosingType = false }) { Text(Messages.cancel) } },
        )
    }

    if (editing) {
        val error = accounts.offlineNameError(editingId, name)
        val showError = error != null && name.isNotEmpty()
        val canSave = !busy && error == null
        val save = { if (canSave) onSaveOffline(editingId, name) { editing = false } }
        AlertDialog(
            onDismissRequest = { if (!busy) editing = false },
            title = { Text(if (editingId == null) Messages.createOfflineAccount else Messages.changePlayerName) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(Messages.playerName) },
                    isError = showError,
                    supportingText = if (showError) ({ Text(checkNotNull(error)) }) else null,
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            },
            confirmButton = { Button(onClick = save, enabled = canSave) { Text(Messages.save) } },
            dismissButton = {
                TextButton(
                    onClick = { editing = false },
                    enabled = !busy
                ) { Text(Messages.cancel) }
            },
        )
    }

    val removing = accounts.entries.firstOrNull { it.id == removingId }
    if (removing != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) removingId = null },
            title = { Text(Messages.removeAccount) },
            text = { Text(Messages.confirmAccountRemoval(removing.name)) },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = { onRemove(removing.id) { removingId = null } }) { Text(Messages.remove) }
            },
            dismissButton = {
                TextButton(
                    onClick = { removingId = null },
                    enabled = !busy
                ) { Text(Messages.cancel) }
            },
        )
    }
}
