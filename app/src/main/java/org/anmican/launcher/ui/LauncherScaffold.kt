/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.tasks.TaskFlightController
import org.anmican.launcher.ui.tasks.TaskFlightOverlay
import org.anmican.launcher.ui.theme.success
import org.anmican.launcher.utils.ScreenEdges

@Composable
internal fun LauncherScaffold(
    windowInsets: android.view.WindowInsets?,
    page: LauncherPages,
    tasks: List<TaskSnapshot>,
    title: String,
    taskFlight: TaskFlightController? = null,
    taskContent: @Composable (Dp) -> Unit,
    content: @Composable () -> Unit
) {
    val navigator = LocalNavigator.current
    val showTasks = navigator.showTasks
    val density = LocalDensity.current
    val taskTitle = stringResource(R.string.background_tasks)
    val edgePadding = with(density) {
        ScreenEdges.launcherPaddingPx(
            insets = windowInsets,
            baseHorizontalPx = 12.dp.roundToPx(),
            baseVerticalPx = 8.dp.roundToPx(),
        )
    }
    val margins = with(density) {
        Modifier.absolutePadding(
            left = edgePadding.left.toDp(),
            right = edgePadding.right.toDp(),
            top = edgePadding.top.toDp(),
            bottom = edgePadding.bottom.toDp(),
        )
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onSizeChanged { taskFlight?.updateRootSize(it) }
    ) {
        val rightInsetDp = with(density) { edgePadding.right.toDp() }
        val topInsetDp = with(density) { edgePadding.top.toDp() }
        val bottomInsetDp = with(density) { edgePadding.bottom.toDp() }
        val maxSheetWidth = (maxWidth - 48.dp).coerceAtLeast(240.dp)
        val maxTaskContentWidth = (maxSheetWidth - 24.dp - rightInsetDp).coerceAtLeast(200.dp)
        val pulseScale = remember { androidx.compose.animation.core.Animatable(1f) }
        val arrivalPulse = taskFlight?.arrivalPulse ?: 0
        LaunchedEffect(arrivalPulse) {
            if (arrivalPulse > 0) {
                pulseScale.snapTo(1f)
                pulseScale.animateTo(1.22f, tween(90))
                pulseScale.animateTo(1f, tween(180))
            }
        }
        val context = LocalContext.current
        val guide = remember { LauncherGuide() }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .then(margins)
                .then(if (showTasks) Modifier.clearAndSetSemantics {} else Modifier)) {
            CompositionLocalProvider(LocalMenuWidth provides 112.dp, LocalGuide provides guide) {
                Box(Modifier.fillMaxSize()) { content() }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (navigator.canGoBack) IconButton(onClick = navigator::back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                }
                Box(Modifier.weight(1f)) {
                    if (title.isNotEmpty()) Crossfade(title, label = "page title") {
                        Text(
                            it, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
                FloatingControl(
                    label = taskTitle,
                    click = {
                        guide.complete(context, GuideTip.DOWNLOAD)
                        navigator.openTasks()
                    },
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            val bounds = coords.boundsInRoot()
                            guide.tasks = bounds
                            taskFlight?.updateTarget(bounds.center)
                        }
                        .graphicsLayer {
                            scaleX = pulseScale.value
                            scaleY = pulseScale.value
                        },
                ) { TaskStatusIcon(tasks) }
                Spacer(Modifier.width(8.dp))
                val inSettings = page == LauncherPages.SETTINGS
                FloatingControl(
                    label = stringResource(if (inSettings) R.string.back else R.string.settings),
                    selected = inSettings,
                    click = {
                        if (inSettings) navigator.back()
                        else navigator.selectPrimaryPage(LauncherPages.SETTINGS)
                    },
                ) {
                    Icon(painterResource(R.drawable.ic_settings), null)
                }
            }
        }
        if (!showTasks && LocalSceneInteractive.current) {
            GuideOverlay(guide, tasks, page)
        }
        var dragPx by remember { mutableFloatStateOf(0f) }
        var drawerWidth by remember { mutableIntStateOf(1) }
        var rebound by remember { mutableStateOf<Job?>(null) }
        LaunchedEffect(showTasks) {
            rebound?.cancel()
            if (showTasks) dragPx = 0f
        }
        AnimatedVisibility(showTasks, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = (1f - dragPx / drawerWidth).coerceIn(0f, 1f)
                    }
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .4f))
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = stringResource(R.string.dismiss_task)
                    ) {
                        navigator.closeTasks()
                    })
        }
        AnimatedVisibility(
            showTasks,
            Modifier.align(androidx.compose.ui.AbsoluteAlignment.CenterRight),
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it }) {
            val scope = rememberCoroutineScope()
            Surface(
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = maxSheetWidth)
                    .onSizeChanged { drawerWidth = it.width.coerceAtLeast(1) }
                    .graphicsLayer { translationX = dragPx }
                    .draggable(
                        state = rememberDraggableState { delta ->
                            dragPx = (dragPx + delta).coerceIn(0f, drawerWidth.toFloat())
                        },
                        orientation = Orientation.Horizontal,
                        enabled = showTasks,
                        onDragStarted = { rebound?.cancel() },
                        onDragStopped = { velocity ->
                            if (dismissTasks(dragPx / drawerWidth, velocity / density.density)) {
                                navigator.closeTasks()
                            } else {
                                rebound = scope.launch {
                                    animate(
                                        dragPx,
                                        0f,
                                        animationSpec = tween(180)
                                    ) { value, _ -> dragPx = value }
                                }
                            }
                        }
                    )
                    .semantics { paneTitle = taskTitle },
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                tonalElevation = 2.dp,
                shadowElevation = 8.dp,
            ) {
                Row(
                    Modifier
                        .fillMaxHeight()
                        .padding(top = topInsetDp, bottom = bottomInsetDp, end = rightInsetDp),
                ) {
                    Box(
                        Modifier
                            .width(20.dp)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .width(4.dp)
                                .height(36.dp)
                                .background(
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    CircleShape,
                                )
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .padding(top = 8.dp, bottom = 8.dp, end = 4.dp),
                    ) {
                        taskContent(maxTaskContentWidth)
                    }
                }
            }
        }
        if (taskFlight != null) {
            TaskFlightOverlay(taskFlight)
        }
    }
}

@Composable
private fun FloatingControl(
    label: String,
    click: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: @Composable () -> Unit,
) {
    Surface(
        onClick = click,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .size(48.dp)
            .semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { icon() }
    }
}

internal fun dismissTasks(fraction: Float, velocityDp: Float): Boolean =
    fraction > 0f && velocityDp > -650f && (fraction >= .33f || velocityDp >= 650f)

@Composable
internal fun TaskStatusIcon(tasks: List<TaskSnapshot>) {
    val active = tasks.filterNot { it.finished }
    val running = active.filter { it.state is TaskState.Running || it.state is TaskState.Cancelling }
    val count = active.size.takeIf { it > 0 } ?: tasks.size
    BadgedBox(badge = { if (count > 1) Badge { Text(count.toString()) } }) {
        val failed = tasks.any { it.state is TaskState.Failed }
        if (running.isNotEmpty()) {
            val fraction = when (val state = running.singleOrNull()?.state) {
                is TaskState.Running -> state.fraction
                is TaskState.Cancelling -> state.fraction
                else -> null
            }
            if (fraction != null) CircularProgressIndicator(
                progress = { fraction },
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp
            )
            else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        } else if (active.isNotEmpty()) Icon(
            painterResource(R.drawable.ic_list_alt),
            stringResource(R.string.tasks_need_attention)
        ) else if (failed) Icon(
            painterResource(R.drawable.ic_warning),
            stringResource(R.string.task_failed),
            tint = MaterialTheme.colorScheme.error
        )
        else if (tasks.any { it.state is TaskState.Succeeded })
            Icon(
                painterResource(R.drawable.ic_check),
                stringResource(R.string.task_complete),
                tint = MaterialTheme.colorScheme.success
            )
        else Icon(painterResource(R.drawable.ic_list_alt), contentDescription = null)
    }
}
