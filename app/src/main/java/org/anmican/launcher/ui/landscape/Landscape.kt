/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.landscape

import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.nio.file.Path
import kotlin.math.ceil
import kotlin.math.floor
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.settings.LandscapeImages
import org.anmican.launcher.ui.rememberSkeletonColor

// The shared element uses the same loaded pixels on both sides of a scene change.
internal data class SelectedLandscape(val directory: Path?, val image: LandscapeImage)

internal val LocalSelectedLandscape = staticCompositionLocalOf<SelectedLandscape?> { null }

@Composable
internal fun rememberLandscapeImage(instance: org.anmican.launcher.version.GameInstance?): LandscapeImage {
    val directory = instance?.directory ?: return LandscapeImage.Generated
    val selected = LocalSelectedLandscape.current
    if (directory == selected?.directory) return selected.image
    val context = LocalContext.current.applicationContext
    return key(instance) {
        produceState(LandscapeImages.cached(directory) ?: LandscapeImage.LoadingSettings, directory) {
            LandscapeImages.observe(context, instance).collect { value = it }
        }.value
    }
}

@Composable
internal fun Landscape(id: String?, image: LandscapeImage, modifier: Modifier = Modifier) {
    val seeds = remember(id) { listOf(id.hashCode()) }
    Landscape(seeds, mapOf(0 to image), position = { 0f }, modifier)
}

private data class LandscapeFrame(
    val loading: Boolean,
    val painter: BitmapPainter?,
    val hasAlpha: Boolean,
    val placeholder: State<Float>,
)

@Composable
internal fun Landscape(
    seeds: List<Int>,
    images: Map<Int, LandscapeImage>,
    position: () -> Float,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .4f
    val worlds = remember(seeds, dark) { LruCache<Int, LandscapeWorld>(5) }
    val frames = images.mapValues { (page, image) ->
        key(page) {
            val bitmap = (image as? LandscapeImage.Custom)?.bitmap
            val painter = remember(bitmap) { bitmap?.asImageBitmap()?.let(::BitmapPainter) }
            val placeholder = animateFloatAsState(
                if (image.loading) 1f else 0f,
                animationSpec = if (image.loading) snap() else tween(160),
                label = "landscape-placeholder",
            )
            LandscapeFrame(image.loading, painter, bitmap?.hasAlpha() == true, placeholder)
        }
    }
    val skeletonVisible = remember(frames) {
        derivedStateOf { frames.values.any { it.loading || it.placeholder.value > 0f } }
    }
    val skeleton = rememberSkeletonColor(visible = skeletonVisible.value)
    Canvas(modifier.clipToBounds()) {
        if (seeds.isEmpty()) return@Canvas
        val scroll = position().coerceIn(0f, seeds.lastIndex.toFloat())
        val left = floor(scroll).toInt()
        val right = ceil(scroll).toInt()
        val fraction = scroll - left
        val first = frames[left]
        val second = frames[right]
        val firstLoading = first?.loading != false
        val secondLoading = second?.loading != false
        val firstPlaceholder = if (firstLoading) 1f else checkNotNull(first).placeholder.value
        val secondPlaceholder = if (secondLoading) 1f else checkNotNull(second).placeholder.value
        val skeletonAlpha = firstPlaceholder + (secondPlaceholder - firstPlaceholder) * fraction

        if (skeletonAlpha < 1f) {
            // A loading neighbor blends with a placeholder while the ready side keeps its own scene.
            val start = if (firstLoading) right else left
            val end = if (secondLoading) left else right
            val blend = if (start == end) 0f else fraction
            val startFrame = checkNotNull(frames[start])
            val endFrame = checkNotNull(frames[end])
            val firstPainter = startFrame.painter
            val secondPainter = endFrame.painter
            if (firstPainter == null || secondPainter == null || startFrame.hasAlpha || endFrame.hasAlpha) {
                val primary = worlds.get(start)
                    ?: LandscapeWorld(landscapeSpec(seeds[start]), dark).also { worlds.put(start, it) }
                val secondary = worlds.get(end)
                    ?: LandscapeWorld(landscapeSpec(seeds[end]), dark).also { worlds.put(end, it) }
                drawProceduralLandscape(primary, secondary, blend)
            }
            if (firstPainter != null) {
                drawCrop(firstPainter, if (secondPainter == null || endFrame.hasAlpha) 1f - blend else 1f)
            }
            if (end != start && secondPainter != null) drawCrop(secondPainter, blend)
        }
        if (skeletonAlpha > 0f) drawRect(skeleton(), alpha = skeletonAlpha)
    }
}

private fun DrawScope.drawCrop(painter: BitmapPainter, alpha: Float) {
    val source = painter.intrinsicSize
    val scale = ContentScale.Crop.computeScaleFactor(source, size)
    val scaled = Size(source.width * scale.scaleX, source.height * scale.scaleY)
    translate((size.width - scaled.width) / 2, (size.height - scaled.height) / 2) {
        with(painter) { draw(scaled, alpha = alpha) }
    }
}
