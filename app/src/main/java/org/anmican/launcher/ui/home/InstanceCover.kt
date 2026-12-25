/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.HomeLandscapeRadius
import org.anmican.launcher.ui.KEY_LAUNCH_CAPTION
import org.anmican.launcher.ui.landscape.Landscape
import org.anmican.launcher.ui.landscape.rememberLandscapeImage
import org.anmican.launcher.ui.landscapeCaptionOverlay
import org.anmican.launcher.ui.landscapeScrim
import org.anmican.launcher.ui.launcherSharedElement
import org.anmican.launcher.ui.sharedLandscape
import org.anmican.launcher.ui.versions.VersionIcon
import org.anmican.launcher.version.GameInstance

internal fun swipeScrollPosition(currentPage: Int, offsetFraction: Float, count: Int): Float {
    if (count <= 1) return 0f
    return (currentPage + offsetFraction).coerceIn(0f, (count - 1).toFloat())
}

@Composable
internal fun InstanceCover(
    version: GameInstance?,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: ((GameInstance) -> Boolean)?,
    instanceSelectionReady: Boolean,
    choices: List<GameInstance> = emptyList(),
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
            mapOf(0 to rememberLandscapeImage(version))
        } else {
            val page = pager.currentPage.coerceIn(choices.indices)
            (maxOf(0, page - 1)..minOf(choices.lastIndex, page + 1)).associateWith {
                rememberLandscapeImage(choices[it])
            }
        }
        val landscape = Modifier.matchParentSize().sharedLandscape(version?.id)
        Landscape(
            seeds = seeds,
            images = images,
            position = {
                if (pager == null) 0f
                else swipeScrollPosition(pager.currentPage, pager.currentPageOffsetFraction, seeds.size)
            },
            modifier = if (instanceSelectionReady) landscape.landscapeScrim() else landscape,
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
    version: GameInstance?,
    position: String?,
    onClick: () -> Unit,
    onEdit: ((GameInstance) -> Boolean)?,
    sharedCaption: Boolean,
) {
    val haptics = LocalHapticFeedback.current
    val edit by rememberUpdatedState(onEdit)
    val editLabel = stringResource(R.string.landscape_edit)
    val openEditor = { version != null && edit?.invoke(version) == true }
    val feedback = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    Box(
        Modifier.fillMaxSize().combinedClickable(
            onClickLabel = stringResource(R.string.manage),
            onClick = onClick,
            onLongClickLabel = editLabel,
            hapticFeedbackEnabled = false,
            onLongClick = if (version != null && onEdit != null) ({
                if (openEditor()) feedback()
            }) else null,
        )
    ) {
        Box(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .landscapeCaptionOverlay(enabled = sharedCaption),
        ) {
            CoverCaption(
                version = version,
                position = position,
                shared = sharedCaption,
            )
        }
    }
}

@Composable
private fun CoverCaption(
    version: GameInstance?,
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
        if (version != null) Text(
            stringResource(R.string.manage) + "  ›",
            Modifier.padding(top = 8.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
        )
        if (position != null) Text(
            position, Modifier.padding(start = 10.dp, top = 8.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
internal fun GameInstance.subtitle(): String {
    val loader = this.loader?.label ?: stringResource(R.string.vanilla)
    return stringResource(R.string.minecraft_version, minecraftVersion?.id ?: stringResource(R.string.unknown), loader)
}

@Composable
internal fun VersionCaption(
    version: GameInstance?,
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
