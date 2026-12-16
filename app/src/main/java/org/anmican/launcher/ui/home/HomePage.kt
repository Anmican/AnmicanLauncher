/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.ui.Destination
import org.anmican.launcher.ui.LaunchCheckStatus
import org.anmican.launcher.ui.LaunchError
import org.anmican.launcher.ui.LaunchFixAction
import org.anmican.launcher.ui.LaunchGateState
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.theme.success

@Composable
internal fun HomePage(
    catalog: AccountCatalog?,
    state: LauncherUiState,
    storageAccess: Boolean,
    launchGate: LaunchGateState,
    onLaunch: () -> Unit,
    onRepair: (String) -> Unit,
    onStoragePermission: () -> Unit,
    onSelectVersion: (String) -> Unit,
    onInstall: () -> Unit,
    onVersions: () -> Unit,
    onOpenPage: (Destination) -> Unit,
    onOpenTasks: () -> Unit,
) {
    val id = state.launchVersionId
    val version = state.installedVersions.firstOrNull { it.id == id }
    val resourceError = state.launchError as? LaunchError.ResourceVerification
    val repair = resourceError != null && id != null && id == resourceError.instanceId
    var showReadiness by rememberSaveable { mutableStateOf(false) }
    var showLaunchErrorDetails by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.launchError) {
        if (state.launchError == null) showLaunchErrorDetails = false
        if (state.launchError is LaunchError.NativePackages) showLaunchErrorDetails = true
    }

    var picking by rememberSaveable { mutableStateOf(false) }
    val pick = { picking = true }
    if (picking) InstancePicker(
        state,
        storageAccess,
        { picking = false },
        onSelectVersion,
        onVersions,
        onInstall
    )

    val runFixAction: (LaunchFixAction) -> Unit = { action ->
        when (action) {
            is LaunchFixAction.Navigate -> onOpenPage(action.destination)
            LaunchFixAction.GrantStorage -> onStoragePermission()
            LaunchFixAction.SelectVersion -> pick()
            LaunchFixAction.OpenTasks -> onOpenTasks()
        }
    }

    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val tight = maxHeight < 300.dp
        val scale = LocalDensity.current.fontScale
        val panelWidth = (maxWidth * .36f).coerceIn(260.dp, 360.dp)
        val wide = maxWidth >= panelWidth + 240.dp * scale.coerceAtLeast(1f)
        val gap = if (tight) 4.dp else 10.dp
        val choices = remember(state.installedVersions) { swipeChoices(state.installedVersions) }
        val ids = remember(choices) { choices.map { it.id } }
        val selected = ids.indexOf(id)
        val swipe =
            selected >= 0 && choices.size > 1 && storageAccess && !state.busy && !state.scanningInstalled
        val pager =
            key(ids) { rememberPagerState(initialPage = selected.coerceAtLeast(0)) { choices.size } }
        val select by rememberUpdatedState(onSelectVersion)
        LaunchedEffect(pager, selected, swipe) {
            if (!swipe) return@LaunchedEffect
            if (pager.settledPage != selected) pager.scrollToPage(selected)
            snapshotFlow { pager.settledPage }.collect { index ->
                if (index != selected) select(ids[index])
            }
        }
        val cover: @Composable (Modifier) -> Unit = { modifier ->
            if (swipe) SwipeableInstanceCover(choices, pager, modifier, pick)
            else InstanceCover(version, modifier, pick)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (wide) cover(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            Column(
                (if (wide) Modifier.width(panelWidth) else Modifier.fillMaxWidth())
                    .fillMaxHeight()
                    .padding(top = 52.dp),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                ) {
                    if (!wide) cover(
                        Modifier
                            .fillMaxWidth()
                            .height(148.dp * scale.coerceAtLeast(1f))
                    )
                    AccountButton(catalog, Modifier.fillMaxWidth(), tight) { onOpenPage(HomeRoute.Accounts) }
                    if (state.launchProgress != null) {
                        Text(stringResource(state.launchProgress), style = type.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        val launchError = state.launchError
                        val primary = launchGate.primaryBlocker
                        val (statusText, isError, onStatusClick) = when {
                            launchError != null -> Triple(
                                launchError.summary,
                                true,
                                { showLaunchErrorDetails = true },
                            )

                            primary != null -> Triple(
                                primary.status.summary,
                                primary.status is LaunchCheckStatus.Blocked,
                                { showReadiness = true },
                            )

                            else -> Triple(
                                stringResource(R.string.ready_to_launch),
                                false,
                                { showReadiness = true },
                            )
                        }
                        val tint = when {
                            isError -> colors.error
                            launchGate.canLaunch -> colors.success
                            else -> colors.primary
                        }
                        TextButton(
                            onClick = onStatusClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                painterResource(
                                    if (isError) R.drawable.ic_warning
                                    else if (launchGate.canLaunch) R.drawable.ic_check else R.drawable.ic_tune
                                ),
                                null, Modifier.size(18.dp), tint = tint
                            )
                            Text(
                                statusText,
                                Modifier
                                    .padding(horizontal = 6.dp)
                                    .weight(1f, fill = false),
                                color = tint,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                painterResource(R.drawable.ic_next),
                                null,
                                Modifier.size(18.dp),
                                tint = tint
                            )
                        }
                    }
                }
                val buttonModifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (tight) 48.dp else 60.dp)
                val blockers = launchGate.blockers
                when {
                    launchGate.canLaunch && repair -> Button(
                        onClick = { onRepair(checkNotNull(id)) },
                        shape = MaterialTheme.shapes.large,
                        modifier = buttonModifier,
                    ) {
                        Text(stringResource(R.string.repair_version), style = type.titleMedium)
                    }

                    launchGate.canLaunch -> Button(
                        onClick = { if (!pager.isScrollInProgress) onLaunch() },
                        shape = MaterialTheme.shapes.large,
                        modifier = buttonModifier,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_play_arrow),
                            null,
                            Modifier.padding(end = 8.dp),
                        )
                        Text(stringResource(R.string.launch), style = type.titleMedium)
                    }

                    else -> {
                        val primary = launchGate.primaryBlocker
                        val label = when {
                            primary == null -> stringResource(R.string.preparing)
                            blockers.size > 1 -> stringResource(
                                R.string.launch_blocker_more_count,
                                primary.status.summary,
                                blockers.size,
                            )
                            else -> primary.status.summary
                        }
                        FilledTonalButton(
                            onClick = { showReadiness = true },
                            enabled = launchGate.items.isNotEmpty(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurfaceVariant,
                            ),
                            shape = MaterialTheme.shapes.large,
                            modifier = buttonModifier,
                        ) {
                            Text(
                                text = label,
                                style = type.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showReadiness && launchGate.items.isNotEmpty()) {
        LaunchReadinessDialog(
            items = launchGate.orderedItems,
            onAction = runFixAction,
            onDismiss = { showReadiness = false },
        )
    }

    if (showLaunchErrorDetails) {
        when (val launchError = state.launchError) {
            is LaunchError.ResourceVerification -> ResourceErrorDialog(
                error = launchError,
                canRepair = id != null && id == launchError.instanceId && !state.busy,
                onDismiss = { showLaunchErrorDetails = false },
                onRepair = {
                    showLaunchErrorDetails = false
                    onRepair(launchError.instanceId)
                },
            )

            is LaunchError.General -> GeneralLaunchErrorDialog(
                error = launchError,
                onDismiss = { showLaunchErrorDetails = false },
            )

            is LaunchError.NativePackages -> AlertDialog(
                onDismissRequest = { showLaunchErrorDetails = false },
                title = { Text(launchError.summary) },
                text = {
                    Text(
                        stringResource(R.string.native_library_mismatch) +
                            launchError.requirements.joinToString("\n"),
                    )
                },
                confirmButton = { TextButton(onClick = {
                    showLaunchErrorDetails = false
                    onOpenPage(SettingsRoute.Natives)
                }) { Text(stringResource(R.string.manage_libraries)) } },
                dismissButton = { TextButton(onClick = { showLaunchErrorDetails = false }) { Text(stringResource(R.string.close)) } },
            )

            null -> Unit
        }
    }
}

@Composable
internal fun AccountButton(
    catalog: AccountCatalog?,
    modifier: Modifier,
    compact: Boolean,
    onAccounts: () -> Unit
) {
    val accountLabel = stringResource(R.string.accounts)
    val account = catalog?.selected
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(
        onClick = onAccounts,
        modifier = modifier.semantics { contentDescription = accountLabel },
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow
    ) {
        Row(
            Modifier
                .heightIn(min = if (compact) 48.dp else 64.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (account != null) PlayerAvatar(account, 28.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    account?.name ?: if (catalog == null) stringResource(R.string.loading_accounts) else stringResource(R.string.select_account),
                    style = type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (account != null) Text(
                    account.type.label,
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Icon(painterResource(R.drawable.ic_next), null)
        }
    }
}

internal fun swipeChoices(instances: List<org.anmican.launcher.version.InstalledInstance>) =
    instances.filter { it.launchable }
