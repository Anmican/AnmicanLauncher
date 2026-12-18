/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.view.WindowInsets
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.home.CoverScrim
import org.anmican.launcher.ui.home.VersionCaption
import org.anmican.launcher.ui.landscape.Landscape
import org.anmican.launcher.utils.ScreenEdges

/** Shared presentation. Lifecycle, startup status, input and actions are owned by the host. */
@Composable
internal fun GameCurtainContent(
    instanceId: String?,
    minecraftVersion: String?,
    loaderName: String?,
    loaderVersion: String?,
    hasVersion: Boolean,
    image: LandscapeImage,
    windowInsets: WindowInsets?,
    status: String?,
    showProgress: Boolean,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onBackgroundClick: (() -> Unit)? = null,
    onActionBounds: ((Rect) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val margins = with(density) {
        val padding = ScreenEdges.launcherPaddingPx(
            insets = windowInsets,
            baseHorizontalPx = 20.dp.roundToPx(),
            baseVerticalPx = 16.dp.roundToPx(),
        )
        Modifier.absolutePadding(
            left = padding.left.toDp(),
            right = padding.right.toDp(),
            top = padding.top.toDp(),
            bottom = padding.bottom.toDp(),
        )
    }

    val subtitle = if (hasVersion) {
        val loader = loaderName?.let { "$it ${loaderVersion.orEmpty()}".trim() }
            ?: stringResource(R.string.vanilla)
        stringResource(R.string.minecraft_version, minecraftVersion ?: stringResource(R.string.unknown), loader)
    } else null
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().then(
            if (onBackgroundClick != null) Modifier.clickable(indication = null, interactionSource = null, onClick = onBackgroundClick)
            else Modifier,
        )) {
            Landscape(
                id = instanceId, image = image,
                modifier = Modifier.fillMaxSize().sharedLandscape(instanceId, restingRadius = 0.dp),
            )
            CoverScrim(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 188.dp).fillMaxHeight(.45f),
                curtain = true,
            )
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(margins),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VersionCaption(
                        title = instanceId ?: stringResource(R.string.game_running),
                        loaderName = loaderName,
                        subtitle = subtitle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (status != null) Text(
                        status,
                        color = Color.White.copy(alpha = .85f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (showProgress) LinearProgressIndicator(
                        Modifier.widthIn(max = 260.dp).fillMaxWidth(),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = .28f),
                    )
                }
                val actionSize = Modifier.widthIn(min = 160.dp, max = 260.dp).heightIn(min = 56.dp)
                LaunchActionButton(
                    onClick = onAction, enabled = actionEnabled, curtain = true,
                    modifier = if (onActionBounds == null) actionSize else actionSize.onGloballyPositioned {
                        onActionBounds(it.boundsInWindow(clipBounds = false))
                    },
                ) {
                    Text(
                        actionLabel, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
