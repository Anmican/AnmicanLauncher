/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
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
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .then(margins)
                .then(if (showTasks) Modifier.clearAndSetSemantics {} else Modifier)) {
            val labels = maxWidth >= 400.dp && density.fontScale <= 1.35f
            val extra = if (labels) 6.dp + 44.dp * density.fontScale else 0.dp
            CompositionLocalProvider(LocalMenuWidth provides (208.dp + extra)) {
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
                    click = { navigator.openTasks() },
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            taskFlight?.updateTarget(coords.boundsInRoot().center)
                        }
                        .graphicsLayer {
                            scaleX = pulseScale.value
                            scaleY = pulseScale.value
                        },
                ) { TaskStatusIcon(tasks) }
                Spacer(Modifier.width(8.dp))
                FloatingMenu(page, labels, navigator::selectPrimaryPage)
            }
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
    icon: @Composable () -> Unit,
) {
    Surface(
        onClick = click, shape = CircleShape,
        modifier = modifier
            .size(48.dp)
            .semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { icon() }
    }
}

internal fun dismissTasks(fraction: Float, velocityDp: Float): Boolean =
    fraction > 0f && velocityDp > -650f && (fraction >= .33f || velocityDp >= 650f)

// Each tab keeps a 48dp base. The extra label space moves between adjacent tabs.
internal fun labelShare(position: Float, index: Int): Float =
    (1f - abs(position - index)).coerceIn(0f, 1f)

internal fun slidePosition(origin: Float, deltaInTabs: Float): Float =
    (origin + deltaInTabs).coerceIn(0f, LauncherPages.entries.lastIndex.toFloat())

@Composable
private fun FloatingMenu(
    current: LauncherPages,
    labels: Boolean,
    navigate: (LauncherPages) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val pages = LauncherPages.entries
    val base = 48.dp
    val extra = if (labels) 6.dp + 44.dp * LocalDensity.current.fontScale else 0.dp
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val select by rememberUpdatedState(navigate)
    val selected by rememberUpdatedState(current)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val animated by animateFloatAsState(
        dragging ?: current.ordinal.toFloat(),
        animationSpec = if (dragging != null) snap() else tween(180), label = "tab position"
    )
    val position = dragging ?: animated
    Surface(shape = CircleShape) {
        Box(
            Modifier
                .width(base * pages.size + extra)
                .height(base)
                .selectableGroup()
                .pointerInput(extra, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = if (rtl) size.width - down.position.x else down.position.x
                        val step = base.toPx()
                        val initial = animated
                        var edge = 0f
                        val touched = pages.firstOrNull {
                            edge += step + extra.toPx() * labelShare(initial, it.ordinal)
                            start < edge
                        } ?: pages.last()
                        val first =
                            awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                                ?: return@awaitEachGesture
                        var last = selected
                        fun move(x: Float) {
                            val delta = (x - down.position.x) * if (rtl) -1f else 1f
                            val next = slidePosition(touched.ordinal.toFloat(), delta / step)
                            dragging = next
                            val target = pages[next.roundToInt()]
                            if (target != last) {
                                last = target
                                select(target)
                            }
                        }
                        try {
                            move(first.position.x)
                            horizontalDrag(first.id) { change ->
                                change.consume()
                                move(change.position.x)
                            }
                        } finally {
                            dragging = null
                        }
                    }
                }) {
            Box(
                Modifier
                    .offset(x = base * position)
                    .width(base + extra)
                    .fillMaxHeight()
                    .background(colors.primaryContainer, CircleShape)
            )
            Row {
                pages.forEach { page ->
                    val share = labelShare(position, page.ordinal)
                    val tint = androidx.compose.ui.graphics.lerp(
                        colors.onSurfaceVariant,
                        colors.onPrimaryContainer,
                        share
                    )
                    Row(
                        Modifier
                            .width(base + extra * share)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .selectable(
                                selected = page == current,
                                interactionSource = null,
                                indication = null,
                                role = Role.Tab,
                                onClick = { navigate(page) }),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painterResource(page.icon),
                            stringResource(page.titleRes),
                            Modifier.size(22.dp),
                            tint = tint
                        )
                        if (labels && share > 0f) {
                            Box(
                                Modifier
                                    .width(extra * share)
                                    .graphicsLayer { clip = true; alpha = share }
                                    .clearAndSetSemantics {}, contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    stringResource(page.titleRes),
                                    Modifier
                                        .wrapContentWidth(unbounded = true)
                                        .padding(start = 6.dp),
                                    color = tint,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
