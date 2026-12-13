/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.EntryProviderScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.components.jre.JreState
import org.anmican.launcher.components.vulkan.VulkanState
import org.anmican.launcher.ui.Destination
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionRoute

internal sealed interface HomeRoute : Destination {
    override val primaryDestination get() = Overview

    @Serializable
    data object Overview : HomeRoute

    @Serializable
    data object Accounts : HomeRoute
}

internal val homeRouteSerializers = SerializersModule {
    polymorphic(Destination::class) {
        subclass(HomeRoute.Overview::class)
        subclass(HomeRoute.Accounts::class)
    }
}

internal fun EntryProviderScope<Destination>.homeEntries(
    launcherState: State<LauncherUiState>,
    catalog: State<AccountCatalog?>,
    jre: State<JreState>,
    vulkan: State<VulkanState>,
    vm: LauncherViewModel,
    storagePermission: State<Boolean>,
    onStoragePermission: () -> Unit,
    onOpenPage: (Destination) -> Unit,
    prepareInstall: () -> Unit,
) {
    val state by launcherState
    val storageAccess by storagePermission

    entry<HomeRoute.Overview> {
        HomePage(
            catalog = catalog.value,
            jre = jre.value,
            vulkan = vulkan.value,
            state = state,
            storageAccess = storageAccess,
            onAccounts = { onOpenPage(HomeRoute.Accounts) },
            onLaunch = vm::launchGame,
            onRepair = vm::repairVersion,
            onStoragePermission = onStoragePermission,
            onSelectVersion = vm::selectInstalled,
            onInstall = {
                prepareInstall()
                onOpenPage(VersionRoute.Install)
            },
            onVersions = { onOpenPage(VersionRoute.Overview) },
            onJavaSettings = { onOpenPage(SettingsRoute.Java) },
            onVulkanSettings = { onOpenPage(SettingsRoute.Vulkan) },
            onNativeSettings = { onOpenPage(SettingsRoute.Natives) },
        )
    }

    entry<HomeRoute.Accounts> {
        val accounts = catalog.value
        if (accounts == null) {
            org.anmican.launcher.ui.PageHeader(true, 128) { Text(stringResource(R.string.loading_accounts)) }
            return@entry
        }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current.applicationContext
        val reportError: (Exception) -> Unit = { error ->
            Toast.makeText(context, error.message ?: context.getString(R.string.account_operation_failed), Toast.LENGTH_LONG).show()
        }
        val operation by AccountManager.operation.collectAsState()
        fun perform(action: suspend () -> Unit) {
            if (launcherState.value.busy || AccountManager.operation.value != AccountManager.Operation.Idle) return
            scope.launch {
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    reportError(error)
                }
            }
        }
        AccountsPage(
            accounts = accounts,
            busy = launcherState.value.busy || operation != AccountManager.Operation.Idle,
            signingIn = operation == AccountManager.Operation.SigningIn || operation == AccountManager.Operation.Verifying,
            verifying = operation == AccountManager.Operation.Verifying,
            onSelect = { id -> perform { AccountManager.select(id) } },
            onSaveOffline = { id, name, done ->
                perform {
                    AccountManager.saveOffline(id, name)
                    done()
                }
            },
            onRemove = { id, done ->
                perform {
                    AccountManager.remove(id)
                    done()
                }
            },
            onMicrosoft = { id -> perform { AccountManager.signInMicrosoft(id, reportError) } },
            onCancelSignIn = AccountManager::cancelSignIn,
        )
    }
}
