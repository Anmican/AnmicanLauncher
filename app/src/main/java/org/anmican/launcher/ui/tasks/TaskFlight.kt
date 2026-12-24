/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.ui.versions.ModIcon
import org.anmican.launcher.ui.versions.VersionIcon

internal data class TaskFlight(
    val id: Long,
    val icon: TaskIcon,
    val start: Offset,
    val end: Offset,
)

internal class TaskFlightController {
    private var nextId = 0L
    private var lastOrigin: Pair<Offset, Long>? = null
    private var targetCenter: Offset? = null
    private var rootSize: IntSize = IntSize.Zero

    val flights = mutableStateListOf<TaskFlight>()
    var arrivalPulse by mutableIntStateOf(0)
        private set

    fun recordOrigin(centerInRoot: Offset) {
        if (centerInRoot.isSpecified) {
            lastOrigin = centerInRoot to SystemClock.uptimeMillis()
        }
    }

    fun updateTarget(centerInRoot: Offset) {
        if (centerInRoot.isSpecified) {
            targetCenter = centerInRoot
        }
    }

    fun updateRootSize(size: IntSize) {
        rootSize = size
    }

    fun launch(icon: TaskIcon) {
        val end = targetCenter ?: return
        val now = SystemClock.uptimeMillis()
        val origin = lastOrigin?.takeIf { now - it.second <= 1500L }?.first
        lastOrigin = null
        val start = origin ?: if (rootSize.width > 0 && rootSize.height > 0) {
            Offset(rootSize.width * 0.5f, rootSize.height * 0.72f)
        } else {
            return
        }
        flights.add(TaskFlight(++nextId, icon, start, end))
    }

    fun complete(flightId: Long) {
        if (flights.removeAll { it.id == flightId }) {
            arrivalPulse++
        }
    }

    private val Offset.isSpecified: Boolean
        get() = x.isFinite() && y.isFinite()
}

internal val LocalTaskFlight = staticCompositionLocalOf<TaskFlightController?> { null }

internal class TaskOriginHandle(
    private val controller: TaskFlightController?,
) {
    private var center: Offset? = null

    fun update(offset: Offset) {
        center = offset
    }

    fun capture() {
        center?.let { controller?.recordOrigin(it) }
    }
}

@Composable
internal fun rememberTaskOrigin(): TaskOriginHandle {
    val controller = LocalTaskFlight.current
    return remember(controller) { TaskOriginHandle(controller) }
}

internal fun Modifier.taskOrigin(handle: TaskOriginHandle): Modifier =
    onGloballyPositioned { coords -> handle.update(coords.boundsInRoot().center) }

@Composable
internal fun TaskIconView(icon: TaskIcon, size: Dp) {
    when (icon) {
        is TaskIcon.Version -> VersionIcon(icon.loaderName, size)
        is TaskIcon.Mod -> ModIcon(icon.title, icon.iconUrl, size = size)
        is TaskIcon.Drawable -> Surface(
            modifier = Modifier.size(size),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(icon.resId),
                    contentDescription = null,
                    modifier = Modifier.size(size * 0.62f),
                )
            }
        }
    }
}

@Composable
internal fun TaskFlightOverlay(controller: TaskFlightController) {
    if (controller.flights.isEmpty()) return
    val view = LocalView.current
    val halfBadgePx = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        for (flight in controller.flights) {
            key(flight.id) {
                val progress = remember(flight.id) { Animatable(0f) }
                LaunchedEffect(flight.id) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
                    )
                    val arrivalHaptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.CONFIRM
                    } else {
                        HapticFeedbackConstants.VIRTUAL_KEY
                    }
                    view.performHapticFeedback(arrivalHaptic)
                    controller.complete(flight.id)
                }
                val t = progress.value
                val inv = 1f - t
                val control = Offset(
                    x = (flight.start.x + flight.end.x) * 0.5f,
                    y = minOf(flight.start.y, flight.end.y) - 96f,
                )
                val x = inv * inv * flight.start.x + 2f * inv * t * control.x + t * t * flight.end.x
                val y = inv * inv * flight.start.y + 2f * inv * t * control.y + t * t * flight.end.y
                val scale = if (t < 0.4f) {
                    1f + (t / 0.4f) * 0.14f
                } else {
                    1.14f - ((t - 0.4f) / 0.6f) * 0.59f
                }
                val alpha = if (t > 0.88f) ((1f - t) / 0.12f).coerceIn(0f, 1f) else 1f
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(40.dp)
                        .graphicsLayer {
                            translationX = x - halfBadgePx
                            translationY = y - halfBadgePx
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        TaskIconView(flight.icon, 28.dp)
                    }
                }
            }
        }
    }
}
