/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import org.anmican.launcher.R

@Composable
internal fun VersionIcon(loader: String?, size: Dp) {
    val modifier = Modifier.size(size)
    when {
        // Isometric projection of Java 26.3 grass_block_top, side and side_overlay textures.
        loader == null ->
            Image(
                ImageBitmap.imageResource(R.drawable.ic_grass),
                null,
                modifier,
                filterQuality = FilterQuality.Medium
            )
        // Fabric project logo from https://fabricmc.net/assets/logo.png
        loader.equals("Fabric", ignoreCase = true) ->
            Image(
                ImageBitmap.imageResource(R.drawable.ic_fabric),
                null,
                modifier,
                filterQuality = FilterQuality.None
            )
        // Official NeoForge 26.3.0.119 installer, icons/neoforged_16x16.png.
        loader.equals("NeoForge", ignoreCase = true) ->
            Image(
                ImageBitmap.imageResource(R.drawable.ic_neoforge),
                null,
                modifier,
                filterQuality = FilterQuality.None
            )

        else -> Icon(painterResource(R.drawable.ic_layers), null, modifier)
    }
}
