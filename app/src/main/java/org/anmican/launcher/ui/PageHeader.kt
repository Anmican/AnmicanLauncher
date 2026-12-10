/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal val LocalMenuWidth = staticCompositionLocalOf { 258.dp }

@Composable
internal fun PageHeader(
    back: Boolean,
    minWidth: Int,
    content: @Composable RowScope.(Boolean) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val start = if (back) 48.dp else 0.dp
        val available = maxWidth - LocalMenuWidth.current - start
        val wrap = available < minWidth.dp
        val space = if (wrap) maxWidth else available
        Row(
            Modifier
                .padding(start = if (wrap) 0.dp else start, top = if (wrap) 52.dp else 0.dp)
                .width(space)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content(space >= 240.dp * LocalDensity.current.fontScale)
        }
    }
}

internal fun collapseFraction(offset: Int, height: Int): Float =
    (offset / (height.coerceAtLeast(1) * .65f)).coerceIn(0f, 1f)

@Composable
internal fun InstancePage(
    title: String,
    name: String,
    scroll: ScrollState,
    summary: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var height by remember { mutableIntStateOf(1) }
    val maxTravel = with(LocalDensity.current) { 88.dp.roundToPx() }
    val eased = {
        FastOutSlowInEasing.transform(collapseFraction(scroll.value, minOf(height, maxTravel)))
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PageHeader(true, 110) { roomy ->
            if (roomy) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier
                        .weight(1f)
                        .graphicsLayer {
                            val t = eased()
                            alpha = t
                            translationY = (1f - t) * 8.dp.toPx()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "·",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Text(
                        title,
                        Modifier.graphicsLayer {
                            val t = eased()
                            alpha = 1f - t
                            translationY = -t * 10.dp.toPx()
                        },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        name,
                        Modifier.graphicsLayer {
                            val t = eased()
                            alpha = t
                            translationY = (1f - t) * 10.dp.toPx()
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { height = it.height }
                    .graphicsLayer { alpha = 1f - 0.55f * eased() },
            ) { summary() }
            content()
            Spacer(Modifier.height(4.dp))
        }
    }
}
