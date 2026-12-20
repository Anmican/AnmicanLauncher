/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.landscape

import android.net.Uri
import android.view.WindowInsets
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import org.anmican.launcher.R
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.EditorLandscapeRadius
import org.anmican.launcher.ui.landscapeScrim
import org.anmican.launcher.ui.sharedLandscape
import org.anmican.launcher.utils.ScreenEdges
import org.anmican.launcher.version.GameInstance

internal val LocalOpenLandscapeEditor =
    staticCompositionLocalOf<((GameInstance) -> Boolean)?> { null }

internal enum class LandscapeEditStatus { Idle, Saving, Failed }

@Composable
internal fun LandscapeEditor(
    instance: GameInstance?,
    directory: Path,
    windowInsets: WindowInsets?,
    status: LandscapeEditStatus,
    canEdit: Boolean,
    active: Boolean,
    onSetImage: (Uri?) -> Unit,
    onClose: () -> Unit,
) {
    val instanceId = directory.fileName.toString()
    val image = rememberLandscapeImage(instance)
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) onSetImage(uri)
    }
    BackHandler(enabled = active, onBack = onClose)

    val safeArea = with(LocalDensity.current) {
        val padding = ScreenEdges.launcherPaddingPx(
            insets = windowInsets,
            baseHorizontalPx = 20.dp.roundToPx(),
            baseVerticalPx = 16.dp.roundToPx(),
        )
        Modifier.absolutePadding(
            left = padding.left.toDp(), right = padding.right.toDp(),
            top = padding.top.toDp(), bottom = padding.bottom.toDp(),
        )
    }
    val actions: @Composable (Modifier) -> Unit = { modifier ->
        Column(
            modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(R.string.landscape_edit), style = MaterialTheme.typography.headlineSmall)
            val enabled = active && canEdit && status != LandscapeEditStatus.Saving && !image.loading
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
            ) {
                Text(stringResource(
                    if (image.id == null) R.string.landscape_import else R.string.landscape_replace
                ))
            }
            OutlinedButton(
                onClick = { onSetImage(null) },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && image.id != null,
            ) {
                Text(stringResource(R.string.landscape_restore))
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth(), enabled = active) {
                Text(stringResource(R.string.landscape_close))
            }
            when {
                status == LandscapeEditStatus.Saving -> LinearProgressIndicator(Modifier.fillMaxWidth())
                status == LandscapeEditStatus.Failed -> Text(
                    stringResource(R.string.landscape_save_failed),
                    color = MaterialTheme.colorScheme.error,
                )
                image is LandscapeImage.Unavailable && image.id != null -> Text(
                    stringResource(R.string.landscape_image_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().then(safeArea)) {
        val preview: @Composable (Modifier) -> Unit = { modifier ->
            Landscape(
                instanceId, image,
                modifier.sharedLandscape(instanceId, restingRadius = EditorLandscapeRadius)
                    .landscapeScrim(restingAlpha = 0f),
            )
        }
        if (maxWidth >= 520.dp && maxWidth >= maxHeight) {
            val panelWidth = (maxWidth * .32f).coerceIn(220.dp, 320.dp)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                preview(Modifier.weight(1f).fillMaxHeight())
                actions(Modifier.width(panelWidth).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                preview(Modifier.fillMaxWidth().weight(1f))
                actions(Modifier.fillMaxWidth().weight(0.85f))
            }
        }
    }
}
