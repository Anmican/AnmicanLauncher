/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R

@Composable
internal fun RefreshIconButton(
    refreshing: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = !refreshing,
    iconSize: Dp = 24.dp,
    tonal: Boolean = false,
) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(durationMillis = 900, easing = LinearEasing),
                )
            }
        } else {
            val remainder = rotation.value % 360f
            if (remainder > 0.5f) {
                val delta = 360f - remainder
                val duration = (delta / 360f * 450f).toInt().coerceAtLeast(120)
                rotation.animateTo(
                    targetValue = rotation.value + delta,
                    animationSpec = tween(durationMillis = duration, easing = FastOutSlowInEasing),
                )
            }
            rotation.snapTo(0f)
        }
    }

    val icon: @Composable () -> Unit = {
        Icon(
            painterResource(R.drawable.ic_refresh),
            contentDescription = contentDescription,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer { rotationZ = rotation.value },
        )
    }
    if (tonal) {
        FilledTonalIconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = icon)
    } else {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = icon)
    }
}
