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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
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
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.ui.LaunchActionButton
import org.anmican.launcher.ui.LaunchCheckStatus
import org.anmican.launcher.ui.LaunchFixAction
import org.anmican.launcher.ui.LaunchGateState
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LocalLaunchPresentation
import org.anmican.launcher.ui.LocalSceneInteractive
import org.anmican.launcher.ui.Skeleton
import org.anmican.launcher.ui.landscape.LocalOpenLandscapeEditor
import org.anmican.launcher.ui.theme.success
import org.anmican.launcher.ui.versions.ImportPackButton
import org.anmican.launcher.ui.versions.VersionRoute

@Composable
internal fun HomePage(
    catalog: AccountCatalog?,
    state: LauncherUiState,
    launchGate: LaunchGateState,
    onLaunch: () -> Unit,
    onSelectVersion: (String) -> Unit,
) {
    val navigator = LocalNavigator.current
    val openLandscapeEditor = LocalOpenLandscapeEditor.current
    val launch = LocalLaunchPresentation.current
    val interactive = LocalSceneInteractive.current
    val versions = state.installedVersions
    val id = launch?.instance?.id ?: state.launchVersionId
    val version = launch?.instance ?: versions.firstOrNull { it.id == id }
    var showReadiness by rememberSaveable { mutableStateOf(false) }

    val pick = { navigator.open(VersionRoute.Overview) }
    val install = { navigator.open(VersionRoute.Install) }
    if (state.installedVersionsReady && versions.isEmpty() && launch == null) {
        Row(
            Modifier.fillMaxSize().padding(top = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1.5f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.welcome_game), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.first_install_hint))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = install, enabled = !state.scanningInstalled) {
                        Text(stringResource(R.string.install_game))
                    }
                    ImportPackButton(
                        directory = state.versionDirectory,
                        snapshotReady = state.installedVersionsReady,
                        enabled = !state.scanningInstalled,
                    )
                }
            }
            AccountButton(catalog, Modifier.weight(1f), false) { navigator.open(HomeRoute.Accounts) }
        }
        return
    }

    val runFixAction: (LaunchFixAction) -> Unit = { action ->
        when (action) {
            is LaunchFixAction.Navigate -> navigator.open(action.destination)
            LaunchFixAction.SelectVersion -> pick()
            LaunchFixAction.OpenTasks -> navigator.openTasks()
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
        val choices = launch?.swipeVersions ?: remember(versions) { swipeChoices(versions) }
        val ids = remember(choices) { choices.map { it.id } }
        val selected = ids.indexOf(id)
        val hasPager = (state.instanceSelectionReady || launch != null) &&
            selected >= 0 && choices.size > 1
        val swipe = hasPager && interactive && launch == null && !state.busy && !state.scanningInstalled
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
            InstanceCover(
                version = version,
                modifier = modifier,
                onClick = {
                    if (version != null && !state.busy && launch == null) navigator.open(VersionRoute.Manage(version.id))
                    else if (version == null) pick()
                },
                onEdit = openLandscapeEditor.takeUnless { state.busy },
                instanceSelectionReady = state.instanceSelectionReady || launch != null,
                choices = choices,
                pager = pager.takeIf { hasPager },
                swipeEnabled = swipe,
            )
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
                    AccountButton(catalog, Modifier.fillMaxWidth(), tight) { navigator.open(HomeRoute.Accounts) }
                    val primary = launchGate.primaryBlocker
                    val [statusText, isError] = when {
                        primary != null -> primary.status.summary to (primary.status is LaunchCheckStatus.Blocked)
                        else -> stringResource(R.string.ready_to_launch) to false
                    }
                    val tint = when {
                        isError -> colors.error
                        launchGate.canLaunch -> colors.success
                        else -> colors.primary
                    }
                    TextButton(
                        onClick = { showReadiness = true },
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
                if (launch == null) Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(onClick = pick, modifier = Modifier.weight(1f), enabled = !state.busy) {
                        Text(stringResource(R.string.switch_game), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalIconButton(onClick = install, enabled = !state.busy) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.install_game))
                    }
                }
                val buttonModifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (tight) 48.dp else 60.dp)
                val blockers = launchGate.blockers
                val pagePending = hasPager && isPagerLaunchPending(
                    pager.isScrollInProgress, pager.settledPage, selected, id, launchGate.targetInstanceId,
                )
                val canLaunch = interactive && launch == null && !state.busy &&
                    launchGate.canLaunch && id == launchGate.targetInstanceId && !pagePending
                if (launchGate.canLaunch || pagePending || launch != null) {
                    LaunchActionButton(
                        onClick = {
                            if (canLaunch && (!hasPager || !isPagerLaunchPending(
                                    pager.isScrollInProgress, pager.settledPage, selected, id, launchGate.targetInstanceId,
                                ))
                            ) onLaunch()
                        },
                        enabled = canLaunch,
                        curtain = false,
                        modifier = buttonModifier,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_play_arrow),
                            null,
                            Modifier.padding(end = 8.dp),
                        )
                        Text(stringResource(R.string.launch), style = type.titleMedium)
                    }
                } else {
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

    if (showReadiness && launchGate.items.isNotEmpty()) {
        LaunchReadinessDialog(
            items = launchGate.orderedItems,
            onAction = runFixAction,
            onDismiss = { showReadiness = false },
        )
    }
}

internal fun isPagerLaunchPending(
    scrolling: Boolean,
    settledPage: Int,
    selectedPage: Int,
    selectedId: String?,
    gateId: String?,
): Boolean = scrolling || settledPage != selectedPage || selectedId != gateId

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
            if (catalog == null) Skeleton(Modifier.size(28.dp)) else if (account != null) PlayerAvatar(account, 28.dp)
            Column(Modifier.weight(1f)) {
                if (catalog == null) {
                    Skeleton(Modifier.fillMaxWidth(.55f).height(14.dp))
                } else {
                    Text(
                        account?.name ?: stringResource(R.string.select_account),
                        style = type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (account != null) Text(
                        account.type.label,
                        style = type.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
            Icon(painterResource(R.drawable.ic_next), null)
        }
    }
}

internal fun swipeChoices(instances: List<org.anmican.launcher.version.GameInstance>) =
    instances.filter { it.launchable }
