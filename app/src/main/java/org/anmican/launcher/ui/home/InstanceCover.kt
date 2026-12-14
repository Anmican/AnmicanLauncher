/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random
import org.anmican.launcher.R
import org.anmican.launcher.ui.versions.VersionIcon
import org.anmican.launcher.version.InstalledInstance

internal const val LANDSCAPE_GRID = 128

internal data class SkyFeature(
    val x: Int,
    val y: Int,
    val width: Int,
)

internal data class ReflectionStreak(
    val shift: Float,
    val width: Float,
)

internal data class LandscapeSpec(
    val sunX: Float,
    val sunY: Float,
    val warmth: Float,
    val mountainHeights: List<List<Float>>,
    val mountainJitters: List<List<Float>>,
    val shorelineJitters: List<Float>,
    val treeHeights: List<Float>,
    val stars: List<SkyFeature>,
    val clouds: List<SkyFeature>,
    val ripples: List<SkyFeature>,
    val reflectionOffsets: List<ReflectionStreak>,
)

private val TreePositions = listOf(8, 18, 28, 35, 84, 93)

internal fun landscapeSpec(seed: Int): LandscapeSpec {
    val random = Random(seed)
    val sunX = random.nextInt(26, 102).toFloat()
    val norm = (sunX - 64f) / 38f
    val sunY = (20f + norm * norm * 14f + random.nextInt(-2, 3)).coerceIn(18f, 38f)
    val warmth = random.nextFloat()

    val clouds = List(9) {
        SkyFeature(random.nextInt(118), random.nextInt(12, 45), random.nextInt(6, 22))
    }
    val stars = List(40) {
        SkyFeature(random.nextInt(124), random.nextInt(8, 48), 1)
    }

    val mountainHeights = List(3) {
        List(10) { random.nextInt(1, 19).toFloat() }
    }
    val mountainJitters = List(3) {
        List(LANDSCAPE_GRID / 2) { random.nextInt(3).toFloat() }
    }
    val ripples = List(65) {
        SkyFeature(random.nextInt(128), random.nextInt(81, 128), random.nextInt(2, 13))
    }
    val reflectionOffsets = List(10) {
        ReflectionStreak(random.nextInt(8).toFloat(), random.nextInt(3, 12).toFloat())
    }
    val shorelineJitters = List(40) {
        random.nextInt(3).toFloat()
    }
    val treeHeights = List(TreePositions.size) {
        random.nextInt(24, 48).toFloat()
    }

    return LandscapeSpec(
        sunX = sunX,
        sunY = sunY,
        warmth = warmth,
        mountainHeights = mountainHeights,
        mountainJitters = mountainJitters,
        shorelineJitters = shorelineJitters,
        treeHeights = treeHeights,
        stars = stars,
        clouds = clouds,
        ripples = ripples,
        reflectionOffsets = reflectionOffsets,
    )
}

internal fun interpolateLandscape(
    a: LandscapeSpec,
    b: LandscapeSpec,
    fraction: Float
): LandscapeSpec {
    val t = fraction.coerceIn(0f, 1f)
    if (t <= 0f) return a
    if (t >= 1f) return b
    return LandscapeSpec(
        sunX = lerpFloat(a.sunX, b.sunX, t),
        sunY = lerpFloat(a.sunY, b.sunY, t),
        warmth = lerpFloat(a.warmth, b.warmth, t),
        mountainHeights = a.mountainHeights.zip(b.mountainHeights) { la, lb ->
            la.zip(lb) { va, vb -> lerpFloat(va, vb, t) }
        },
        mountainJitters = a.mountainJitters.zip(b.mountainJitters) { la, lb ->
            la.zip(lb) { va, vb -> lerpFloat(va, vb, t) }
        },
        shorelineJitters = a.shorelineJitters.zip(b.shorelineJitters) { va, vb ->
            lerpFloat(va, vb, t)
        },
        treeHeights = a.treeHeights.zip(b.treeHeights) { va, vb -> lerpFloat(va, vb, t) },
        stars = a.stars,
        clouds = a.clouds,
        ripples = a.ripples,
        reflectionOffsets = a.reflectionOffsets.zip(b.reflectionOffsets) { ra, rb ->
            ReflectionStreak(
                shift = lerpFloat(ra.shift, rb.shift, t),
                width = lerpFloat(ra.width, rb.width, t),
            )
        },
    )
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun swipeScrollPosition(currentPage: Int, offsetFraction: Float, count: Int): Float {
    if (count <= 1) return 0f
    return (currentPage + offsetFraction).coerceIn(0f, (count - 1).toFloat())
}

@Composable
internal fun InstanceCover(
    version: InstalledInstance?,
    modifier: Modifier,
    onClick: () -> Unit,
    position: String? = null,
) {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < .4f
    val specs = remember(version?.id) { listOf(landscapeSpec(version?.id.hashCode())) }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = bg,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.select_version),
                    onClick = onClick,
                ),
        ) {
            ProceduralLandscapeCanvas(
                specs = specs,
                position = { 0f },
                dark = dark,
                modifier = Modifier.fillMaxSize(),
            )
            CoverScrim(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 156.dp)
                    .fillMaxHeight(0.85f),
            )
            CoverCaption(
                version = version,
                position = position,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun SwipeableInstanceCover(
    choices: List<InstalledInstance>,
    pager: PagerState,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < .4f
    val specs = remember(choices) { choices.map { landscapeSpec(it.id.hashCode()) } }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = bg,
    ) {
        Box(Modifier.fillMaxSize()) {
            ProceduralLandscapeCanvas(
                specs = specs,
                position = {
                    swipeScrollPosition(
                        pager.currentPage,
                        pager.currentPageOffsetFraction,
                        specs.size
                    )
                },
                dark = dark,
                modifier = Modifier.fillMaxSize(),
            )
            CoverScrim(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 156.dp)
                    .fillMaxHeight(0.85f),
            )
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { choices[it].id },
            ) { index ->
                val version = choices[index]
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = stringResource(R.string.select_version),
                            onClick = onClick,
                        ),
                ) {
                    CoverCaption(
                        version = version,
                        position = "${index + 1} / ${choices.size}",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverScrim(modifier: Modifier) {
    Box(
        modifier.background(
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 42.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                version?.id ?: stringResource(R.string.select_game_version),
                Modifier.weight(1f),
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (position != null) {
                Text(
                    position,
                    Modifier.padding(start = 10.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (version != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VersionIcon(version.loaderName, 24.dp)
                Text(
                    version.subtitle(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun ProceduralLandscapeCanvas(
    specs: List<LandscapeSpec>,
    position: () -> Float,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.clipToBounds()) {
        if (specs.isEmpty()) return@Canvas
        val scrollPos = position().coerceIn(0f, specs.lastIndex.toFloat())
        val leftIndex = floor(scrollPos).toInt().coerceIn(0, specs.lastIndex)
        val rightIndex = ceil(scrollPos).toInt().coerceIn(0, specs.lastIndex)
        val fraction = (scrollPos - leftIndex).coerceIn(0f, 1f)
        val primary = specs[leftIndex]
        val secondary = specs[rightIndex]
        val current = interpolateLandscape(primary, secondary, fraction)
        val palette = landscapePalette(dark, current.warmth)
        val scale = maxOf(size.width / LANDSCAPE_GRID, size.height / LANDSCAPE_GRID)
        val offsetX = (size.width - LANDSCAPE_GRID * scale) / 2f
        val offsetY = (size.height - LANDSCAPE_GRID * scale) / 2f

        fun pixelRect(gx: Float, gy: Float, gw: Float, gh: Float, color: Color) {
            val left = floor(offsetX + gx * scale)
            val top = floor(offsetY + gy * scale)
            val right = ceil(offsetX + (gx + gw) * scale)
            val bottom = ceil(offsetY + (gy + gh) * scale)
            drawRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
            )
        }

        // Sky gradient quantized into 4-pixel pixel-art bands.
        for (band in 0 until 20) {
            val tint = lerp(palette.skyTop, palette.skyHorizon, band / 20f)
            pixelRect(0f, (band * 4).toFloat(), LANDSCAPE_GRID.toFloat(), 4f, tint)
        }

        // Cross-fade sky details (stars at night, clouds in daylight) so features never jump.
        if (dark) {
            drawSkyFeatures(primary.stars, 1f - fraction, palette.celestial, ::pixelRect)
            if (fraction > 0f) {
                drawSkyFeatures(secondary.stars, fraction, palette.celestial, ::pixelRect)
            }
        } else {
            drawSkyFeatures(primary.clouds, 1f - fraction, palette.celestial, ::pixelRect)
            if (fraction > 0f) {
                drawSkyFeatures(secondary.clouds, fraction, palette.celestial, ::pixelRect)
            }
        }

        // Celestial body: square pixel moon with craters in dark mode, warm sun in light mode.
        val cx = current.sunX - 6f
        val cy = current.sunY - 6f
        pixelRect(cx - 2f, cy - 2f, 16f, 16f, palette.celestial.copy(alpha = 0.22f))
        pixelRect(cx, cy, 12f, 12f, palette.celestial)
        if (dark) {
            val crater = lerp(palette.celestial, palette.skyTop, 0.22f)
            pixelRect(cx + 2f, cy + 2f, 3f, 2f, crater)
            pixelRect(cx + 7f, cy + 5f, 3f, 3f, crater)
            pixelRect(cx + 3f, cy + 8f, 2f, 2f, crater)
        }

        // Three parallax mountain ridge layers morphing smoothly between instances.
        for (layer in 0 until 3) {
            val heights = current.mountainHeights[layer]
            val jitters = current.mountainJitters[layer]
            val layerColor = palette.mountains[layer]
            for (stepIndex in 0 until LANDSCAPE_GRID / 2) {
                val x = (stepIndex * 2).toFloat()
                val i = (stepIndex * 2) / 16
                val local = ((stepIndex * 2) % 16) / 16f
                val ridge = heights[i] + (heights[i + 1] - heights[i]) * local
                val y =
                    (62f + layer * 11f - ridge - abs(x - current.sunX) / 6f + jitters[stepIndex])
                        .coerceAtMost(79f)
                pixelRect(x, y, 2f, 80f - y, layerColor)
            }
        }

        // Lake surface + ripples + tracking reflection directly underneath the celestial body.
        pixelRect(0f, 80f, LANDSCAPE_GRID.toFloat(), 48f, palette.water)
        drawSkyFeatures(primary.ripples, 1f - fraction, palette.ripple, ::pixelRect)
        if (fraction > 0f) {
            drawSkyFeatures(secondary.ripples, fraction, palette.ripple, ::pixelRect)
        }
        drawReflection(
            sunX = current.sunX,
            offsets = current.reflectionOffsets,
            color = palette.celestial,
            draw = ::pixelRect,
        )

        // Foreground shoreline slope and six pine trees morphing cleanly in place.
        for (i in 0 until 40) {
            val x = (i * 2).toFloat()
            val y = 90f + x / 3f + current.shorelineJitters[i]
            pixelRect(x, y, 2f, 128f - y, palette.foreground)
        }
        TreePositions.forEachIndexed { idx, treeX ->
            val base = if (treeX < 40) 94f + treeX / 3f else 128f
            val h = current.treeHeights[idx]
            val topY = base - h
            pixelRect(treeX.toFloat(), topY, 2f, h, palette.foreground)
            val canopyLimit = (h - 5f).toInt()
            for (dy in 1 until canopyLimit) {
                val width = dy / 7 + dy % 5 / 2
                pixelRect(
                    (treeX - width).toFloat(),
                    topY + dy,
                    (2 * width + 2).toFloat(),
                    1f,
                    palette.foreground
                )
            }
        }
    }
}

private inline fun DrawScope.drawSkyFeatures(
    features: List<SkyFeature>,
    alpha: Float,
    color: Color,
    draw: (Float, Float, Float, Float, Color) -> Unit,
) {
    if (alpha <= 0.01f) return
    val tinted = color.copy(alpha = color.alpha * alpha)
    for (feature in features) {
        draw(feature.x.toFloat(), feature.y.toFloat(), feature.width.toFloat(), 1f, tinted)
    }
}

private inline fun DrawScope.drawReflection(
    sunX: Float,
    offsets: List<ReflectionStreak>,
    color: Color,
    draw: (Float, Float, Float, Float, Color) -> Unit,
) {
    offsets.forEachIndexed { idx, streak ->
        val y = (81 + idx * 3).toFloat()
        draw(sunX - streak.shift, y, streak.width, 1f, color)
    }
}

private data class LandscapePalette(
    val skyTop: Color,
    val skyHorizon: Color,
    val celestial: Color,
    val mountains: List<Color>,
    val ripple: Color,
    val foreground: Color,
    val water: Color,
)

private fun landscapePalette(dark: Boolean, warmth: Float): LandscapePalette {
    val w = warmth.coerceIn(0f, 1f)
    return if (dark) {
        LandscapePalette(
            skyTop = lerp(Color(0xFF1E2B4A), Color(0xFF2E3559), w),
            skyHorizon = lerp(Color(0xFF545E7D), Color(0xFF825D76), w),
            celestial = lerp(Color(0xFFF3E8D2), Color(0xFFFFE5B8), w),
            mountains = listOf(
                lerp(Color(0xFF535D7F), Color(0xFF6B5C80), w),
                lerp(Color(0xFF39496B), Color(0xFF4B4E73), w),
                lerp(Color(0xFF283A5A), Color(0xFF363E62), w),
            ),
            ripple = lerp(Color(0xFF39496B), Color(0xFF4B4E73), w),
            foreground = lerp(Color(0xFF152940), Color(0xFF1C2C46), w),
            water = lerp(Color(0xFF445D84), Color(0xFF58658B), w),
        )
    } else {
        LandscapePalette(
            skyTop = lerp(Color(0xFF8CC0E8), Color(0xFFA8C6E4), w),
            skyHorizon = lerp(Color(0xFFFAE6CF), Color(0xFFFFD5B0), w),
            celestial = lerp(Color(0xFFFFF8DC), Color(0xFFFFEDC0), w),
            mountains = listOf(
                lerp(Color(0xFF9CB2CE), Color(0xFFB3B4CC), w),
                lerp(Color(0xFF6E95B8), Color(0xFF8599B8), w),
                lerp(Color(0xFF497996), Color(0xFF5E7E98), w),
            ),
            ripple = lerp(Color(0xFF6E95B8), Color(0xFF8599B8), w),
            foreground = lerp(Color(0xFF2B596E), Color(0xFF375C70), w),
            water = lerp(Color(0xFF89BED0), Color(0xFF9CC2D2), w),
        )
    }
}
