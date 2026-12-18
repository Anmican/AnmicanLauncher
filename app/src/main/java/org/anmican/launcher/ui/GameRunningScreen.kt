/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.view.WindowInsets
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.anmican.launcher.R
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.home.formatResourceIssueSummary
import org.anmican.launcher.ui.landscape.rememberLandscapeImage
import org.anmican.launcher.version.InstalledInstance
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun GameRunningScreen(
    state: LauncherRunState,
    instance: InstalledInstance?,
    fallbackInstanceId: String?,
    instanceDataReady: Boolean,
    windowInsets: WindowInsets?,
    onCancelLaunch: () -> Unit,
    onResumeGame: () -> Unit,
    onForceStopGame: () -> Unit,
    onActionBounds: ((Rect) -> Unit)? = null,
) {
    val interactive = LocalSceneInteractive.current

    var confirmingStop by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state !is LauncherRunState.Running || !state.handedOff) {
            confirmingStop = false
        }
    }
    LaunchedEffect(confirmingStop, state) {
        if (confirmingStop && state is LauncherRunState.Running && state.handedOff) {
            delay(3_000L.milliseconds)
            confirmingStop = false
        }
    }

    BackHandler(enabled = interactive && state.isGameActive) {
        when {
            confirmingStop -> confirmingStop = false
            state is LauncherRunState.Preparing -> onCancelLaunch()
            else -> Unit
        }
    }

    val resolvedId = instance?.id ?: fallbackInstanceId
    val canTapToResume = interactive && state is LauncherRunState.Running && state.handedOff
    val progress = when (state) {
        is LauncherRunState.Preparing -> stringResource(state.progressRes)
        is LauncherRunState.Running -> if (state.handedOff) null else stringResource(R.string.opening_game)
        else -> null
    }
    val buttonText = when (state) {
        is LauncherRunState.Preparing -> stringResource(R.string.cancel)
        is LauncherRunState.Running -> stringResource(
            when {
                !state.handedOff -> R.string.cancel
                confirmingStop -> R.string.confirm_force_stop_game
                else -> R.string.force_stop_game
            }
        )
        else -> stringResource(R.string.close)
    }
    GameCurtainContent(
        instanceId = resolvedId,
        minecraftVersion = instance?.minecraftVersion,
        loaderName = instance?.loaderName,
        loaderVersion = instance?.loaderVersion,
        hasVersion = instance != null,
        image = if (instance == null && !instanceDataReady) LandscapeImage.LoadingSettings
            else rememberLandscapeImage(instance?.directory),
        windowInsets = windowInsets,
        status = progress ?: if (canTapToResume) stringResource(R.string.game_running_tap_to_return) else null,
        showProgress = progress != null,
        actionLabel = buttonText,
        actionEnabled = interactive && (state is LauncherRunState.Preparing || canTapToResume ||
            state is LauncherRunState.Running && !state.handedOff),
        onAction = {
            when (state) {
                is LauncherRunState.Preparing -> onCancelLaunch()
                is LauncherRunState.Running -> if (state.handedOff) {
                    if (confirmingStop) {
                        confirmingStop = false
                        onForceStopGame()
                    } else {
                        confirmingStop = true
                    }
                }
                else -> Unit
            }
        },
        onBackgroundClick = if (canTapToResume) ({
            confirmingStop = false
            onResumeGame()
        }) else null,
        onActionBounds = onActionBounds,
    )
}

@Composable
internal fun GameRunResultDialog(
    state: LauncherRunState,
    onDismiss: () -> Unit,
    onRepairInstance: (String) -> Unit,
) {
    when (state) {
        is LauncherRunState.LaunchFailed -> {
            val colors = MaterialTheme.colorScheme
            val type = MaterialTheme.typography
            when (val error = state.error) {
                is LaunchError.ResourceVerification -> SceneAlertDialog(
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    modifier = Modifier
                        .widthIn(max = 540.dp)
                        .fillMaxWidth(.92f),
                    onDismissRequest = onDismiss,
                    title = { Text(stringResource(R.string.launch_failed)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = error.summary,
                                style = type.titleSmall,
                            )
                            Text(
                                text = formatResourceIssueSummary(error.issues),
                                style = type.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                itemsIndexed(
                                    error.issues,
                                    key = { index, issue -> "$index:${issue.path}" },
                                ) { _, issue ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.surfaceContainerLow,
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = issue.displayName,
                                                style = type.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${stringResource(issue.category.labelRes)} · ${issue.reason}",
                                                style = type.bodySmall,
                                                color = colors.error,
                                            )
                                            val pathText = issue.path.toString().replace('\\', '/')
                                            if (pathText != issue.displayName) {
                                                SelectionContainer {
                                                    Text(
                                                        text = pathText,
                                                        style = type.bodySmall,
                                                        color = colors.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { onRepairInstance(state.instanceId) }) {
                            Text(stringResource(R.string.repair_version))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.close))
                        }
                    },
                )

                is LaunchError.NativePackages -> SceneAlertDialog(
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth(.92f),
                    onDismissRequest = onDismiss,
                    title = { Text(error.summary) },
                    text = {
                        SelectionContainer {
                            Text(
                                text = stringResource(R.string.native_library_mismatch) +
                                    error.requirements.joinToString("\n"),
                                modifier = Modifier
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState()),
                                style = type.bodyMedium,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.close))
                        }
                    },
                )

                is LaunchError.General -> SceneAlertDialog(
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth(.92f),
                    onDismissRequest = onDismiss,
                    title = { Text(stringResource(R.string.launch_failed)) },
                    text = {
                        SelectionContainer {
                            Text(
                                text = error.detail,
                                modifier = Modifier
                                    .heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState()),
                                style = type.bodyMedium,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.close))
                        }
                    },
                )
            }
        }

        is LauncherRunState.ExitedAbnormally -> {
            val colors = MaterialTheme.colorScheme
            val type = MaterialTheme.typography
            val detail = state.detail?.trim()?.takeIf { it.isNotEmpty() }
            val context = LocalContext.current
            SceneAlertDialog(
                properties = DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(.92f),
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.game_exited_abnormally)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.instanceId != null) {
                            Text(
                                text = state.instanceId,
                                style = type.labelLarge,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = state.summary,
                            style = type.bodyMedium,
                        )
                        if (detail != null) {
                            SelectionContainer {
                                Text(
                                    text = detail,
                                    modifier = Modifier
                                        .heightIn(max = 200.dp)
                                        .verticalScroll(rememberScrollState()),
                                    style = type.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                dismissButton = {
                    if (detail != null) {
                        val label = stringResource(R.string.copy_game_exit_details)
                        TextButton(onClick = {
                            val clip = ClipData.newPlainText(label, detail)
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                            }
                            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                        }) { Text(label) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                },
            )
        }

        LauncherRunState.Idle,
        is LauncherRunState.Preparing,
        is LauncherRunState.Running,
        -> Unit
    }
}
