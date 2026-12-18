/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.HomeLandscapeRadius
import org.anmican.launcher.ui.KEY_LAUNCH_CAPTION
import org.anmican.launcher.ui.landscape.Landscape
import org.anmican.launcher.ui.landscape.rememberLandscapeImage
import org.anmican.launcher.ui.landscapeCaptionOverlay
import org.anmican.launcher.ui.launchScrimOverlay
import org.anmican.launcher.ui.launcherSharedElement
import org.anmican.launcher.ui.sharedLandscape
import org.anmican.launcher.ui.versions.VersionIcon
import org.anmican.launcher.version.InstalledInstance

internal fun swipeScrollPosition(currentPage: Int, offsetFraction: Float, count: Int): Float {
    if (count <= 1) return 0f
    return (currentPage + offsetFraction).coerceIn(0f, (count - 1).toFloat())
}

@Composable
internal fun InstanceCover(
    version: InstalledInstance?,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: ((InstalledInstance) -> Boolean)?,
    instanceSelectionReady: Boolean,
    choices: List<InstalledInstance> = emptyList(),
    pager: PagerState? = null,
    swipeEnabled: Boolean = false,
) {
    Box(modifier) {
        val seeds = remember(version?.id, choices, pager != null) {
            if (pager == null) listOf(version?.id.hashCode())
            else choices.map { it.id.hashCode() }
        }
        val images = if (!instanceSelectionReady) {
            mapOf(0 to LandscapeImage.LoadingSettings)
        } else if (pager == null) {
            mapOf(0 to rememberLandscapeImage(version?.directory))
        } else {
            val page = pager.currentPage.coerceIn(choices.indices)
            (maxOf(0, page - 1)..minOf(choices.lastIndex, page + 1)).associateWith {
                rememberLandscapeImage(choices[it].directory)
            }
        }
        Landscape(
            seeds = seeds,
            images = images,
            position = {
                if (pager == null) 0f
                else swipeScrollPosition(pager.currentPage, pager.currentPageOffsetFraction, seeds.size)
            },
            modifier = Modifier.matchParentSize().sharedLandscape(version?.id),
        )

        if (!instanceSelectionReady) return@Box
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(HomeLandscapeRadius))) {
            if (pager == null) {
                CoverActions(version, null, onClick, onEdit, sharedCaption = true)
            } else {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = swipeEnabled,
                    modifier = Modifier.fillMaxSize(),
                    key = { choices[it].id },
                ) { index ->
                    val instance = choices[index]
                    CoverActions(
                        instance,
                        "${index + 1} / ${choices.size}",
                        onClick = { if (!pager.isScrollInProgress) onClick() },
                        onEdit = onEdit?.let { edit ->
                            { if (!pager.isScrollInProgress && pager.settledPage == index) edit(it) else false }
                        },
                        sharedCaption = index == pager.currentPage,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverActions(
    version: InstalledInstance?,
    position: String?,
    onClick: () -> Unit,
    onEdit: ((InstalledInstance) -> Boolean)?,
    sharedCaption: Boolean,
) {
    val haptics = LocalHapticFeedback.current
    val edit by rememberUpdatedState(onEdit)
    val editLabel = stringResource(R.string.landscape_edit)
    val openEditor = { version != null && edit?.invoke(version) == true }
    val feedback = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    Box(Modifier.fillMaxSize()) {
        if (version != null && onEdit != null) {
            Box(
                Modifier.matchParentSize()
                    .semantics {
                        onLongClick(label = editLabel) {
                            openEditor().also { if (it) feedback() }
                        }
                    }
                    .pointerInput(version.directory, haptics) {
                        detectTapGestures(onLongPress = { if (openEditor()) feedback() })
                    },
            )
        }
        Box(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .landscapeCaptionOverlay(enabled = sharedCaption)
                .clickable(
                    onClickLabel = stringResource(R.string.select_version),
                    onClick = onClick,
                ),
        ) {
            CoverScrim(Modifier.matchParentSize(), shared = sharedCaption)
            CoverCaption(
                version = version,
                position = position,
                shared = sharedCaption,
            )
        }
    }
}

@Composable
internal fun CoverScrim(modifier: Modifier, curtain: Boolean = false, shared: Boolean = true) {
    val placement = if (shared) modifier.launchScrimOverlay(curtain) else modifier
    Box(
        placement.background(
            Brush.verticalGradient(
                0f to Color.Transparent,
                .34f to Color.Black.copy(alpha = .56f),
                1f to Color.Black.copy(alpha = .82f),
            ),
        ),
    )
}

@Composable
private fun CoverCaption(
    version: InstalledInstance?,
    position: String?,
    shared: Boolean,
) {
    Row(
        Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 42.dp, bottom = 18.dp),
    ) {
        VersionCaption(
            version = version,
            title = version?.id ?: stringResource(R.string.select_game_version),
            modifier = Modifier.weight(1f),
            shared = shared,
        )
        if (position != null) Text(
            position, Modifier.padding(start = 10.dp, top = 8.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
internal fun VersionCaption(
    version: InstalledInstance?,
    title: String,
    modifier: Modifier = Modifier,
    shared: Boolean = true,
) {
    VersionCaption(title, version?.loaderName, version?.subtitle(), modifier, shared)
}

@Composable
internal fun VersionCaption(
    title: String,
    loaderName: String?,
    subtitle: String?,
    modifier: Modifier = Modifier,
    shared: Boolean = true,
) {
    Column(
        modifier.launcherSharedElement(
            KEY_LAUNCH_CAPTION, enabled = subtitle != null && shared, zIndexInOverlay = 1f,
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VersionIcon(loaderName, 24.dp)
                Text(
                    subtitle,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
