/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.landscape

import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random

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
    val seed: Int,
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
        seed = seed,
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

internal data class LandscapeViewport(val width: Float, val height: Float) {
    val scale = height / LANDSCAPE_GRID
    val left = (LANDSCAPE_GRID - width / scale) / 2f
    val right = LANDSCAPE_GRID - left

    fun screenX(worldX: Float): Float = (worldX - left) * scale
}

internal data class LandscapeTree(val x: Int, val base: Float, val height: Float)

internal data class LandscapeTile(
    val stars: List<SkyFeature>,
    val clouds: List<SkyFeature>,
    val ripples: List<SkyFeature>,
    val mountainRidges: List<List<Float>>,
    val shoreline: List<Float>,
    val trees: List<LandscapeTree>,
)

private const val TERRAIN_STEP = 2
private const val RIDGE_KNOT_STEP = 16
private const val STEPS_PER_TILE = LANDSCAPE_GRID / TERRAIN_STEP
private const val HORIZON = 80f

// The signed tile index is part of the seed. Changing the viewport cannot change an existing tile.
internal fun landscapeTile(spec: LandscapeSpec, index: Int): LandscapeTile {
    val start = index * LANDSCAPE_GRID
    val random = Random(mixSeed(spec.seed, index))
    val mountainRidges = spec.mountainHeights.indices.map { layer ->
        List(STEPS_PER_TILE) { step ->
            val x = start + step * TERRAIN_STEP
            val knot = Math.floorDiv(x, RIDGE_KNOT_STEP)
            val blend = Math.floorMod(x, RIDGE_KNOT_STEP) / RIDGE_KNOT_STEP.toFloat()
            val ridge = lerpFloat(mountainKnot(spec, layer, knot), mountainKnot(spec, layer, knot + 1), blend)
            val jitter = if (index == 0) spec.mountainJitters[layer][step] else random.nextInt(3).toFloat()
            ridge - jitter
        }
    }
    if (index == 0) {
        return LandscapeTile(
            stars = spec.stars,
            clouds = spec.clouds,
            ripples = spec.ripples,
            mountainRidges = mountainRidges,
            shoreline = List(STEPS_PER_TILE) { step ->
                if (step < spec.shorelineJitters.size) {
                    90f + step * TERRAIN_STEP / 3f + spec.shorelineJitters[step]
                } else LANDSCAPE_GRID.toFloat()
            },
            trees = TreePositions.mapIndexed { i, x ->
                LandscapeTree(x, if (x < 40) 94f + x / 3f else LANDSCAPE_GRID.toFloat(), spec.treeHeights[i])
            },
        )
    }

    val shoreline = List(STEPS_PER_TILE) { step ->
        val x = start + step * TERRAIN_STEP
        val knot = Math.floorDiv(x, 32)
        val blend = Math.floorMod(x, 32) / 32f
        val coast = lerpFloat(coastKnot(spec.seed, knot), coastKnot(spec.seed, knot + 1), blend)
        val edge = if (x < 0) 90f + spec.shorelineJitters.first() else LANDSCAPE_GRID.toFloat()
        val distance = if (x < 0) -x else x - LANDSCAPE_GRID
        lerpFloat(edge, coast + random.nextInt(3), (distance / 44f).coerceAtMost(1f))
    }
    return LandscapeTile(
        stars = List(40) { SkyFeature(random.nextInt(LANDSCAPE_GRID), random.nextInt(8, 48), 1) },
        clouds = List(9) { SkyFeature(random.nextInt(LANDSCAPE_GRID), random.nextInt(12, 45), random.nextInt(6, 22)) },
        ripples = List(65) { SkyFeature(random.nextInt(LANDSCAPE_GRID), random.nextInt(81, 128), random.nextInt(2, 13)) },
        mountainRidges = mountainRidges,
        shoreline = shoreline,
        trees = List(3) { i ->
            val x = i * 40 + random.nextInt(9, 31)
            val base = (shoreline[x / TERRAIN_STEP] + 3f).coerceAtMost(LANDSCAPE_GRID.toFloat())
            LandscapeTree(x, base, random.nextInt(24, 48).toFloat())
        },
    )
}

internal fun mountainKnot(spec: LandscapeSpec, layer: Int, knot: Int): Float =
    spec.mountainHeights[layer].getOrNull(knot)
        ?: (1 + Math.floorMod(mixSeed(spec.seed + layer * 97, knot), 18)).toFloat()

private fun coastKnot(seed: Int, knot: Int): Float =
    96f + Math.floorMod(mixSeed(seed xor 0x3ae174, knot), 23)

// Mix nearby signed coordinates before taking their low bits for bounded values.
private fun mixSeed(seed: Int, coordinate: Int): Int {
    var value = seed xor (coordinate * -1640531527)
    value = (value xor (value ushr 16)) * -2048144789
    value = (value xor (value ushr 13)) * -1028477387
    return value xor (value ushr 16)
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal class LandscapeWorld(val spec: LandscapeSpec, val dark: Boolean) {
    val palette = landscapePalette(dark, spec.warmth)
    private val tiles = LruCache<Int, LandscapeTile>(24)

    fun tile(index: Int): LandscapeTile =
        tiles.get(index) ?: landscapeTile(spec, index).also { tiles.put(index, it) }
}

internal fun DrawScope.drawProceduralLandscape(
    primary: LandscapeWorld,
    secondary: LandscapeWorld,
    fraction: Float,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val viewport = LandscapeViewport(size.width, size.height)
    val scale = viewport.scale
    val dark = primary.dark
    val a = primary.spec
    val b = secondary.spec
    val palette = if (primary === secondary) primary.palette
        else landscapePalette(dark, lerpFloat(a.warmth, b.warmth, fraction))
    // Include feature overhang so clouds, ripples and tree canopies can cross tile edges.
    val firstTile = floor((viewport.left - 24f) / LANDSCAPE_GRID).toInt()
    val lastTile = floor((viewport.right + 24f) / LANDSCAPE_GRID).toInt()

    fun pixelRect(gx: Float, gy: Float, gw: Float, gh: Float, color: Color) {
        if (gx + gw <= viewport.left || gx >= viewport.right || gh <= 0f) return
        val left = floor(viewport.screenX(gx))
        val top = floor(gy * scale)
        val right = ceil(viewport.screenX(gx + gw))
        val bottom = ceil((gy + gh) * scale)
        drawRect(
            color = color,
            topLeft = Offset(left, top),
            size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
        )
    }

    val width = viewport.right - viewport.left
    for (band in 0 until 20) {
        val tint = lerp(palette.skyTop, palette.skyHorizon, band / 20f)
        pixelRect(viewport.left, (band * 4).toFloat(), width, 4f, tint)
    }

    for (index in firstTile..lastTile) {
        val origin = index * LANDSCAPE_GRID
        val first = primary.tile(index)
        drawSkyFeatures(if (dark) first.stars else first.clouds, origin, 1f - fraction, palette.celestial, ::pixelRect)
        if (fraction > 0f) {
            val second = secondary.tile(index)
            drawSkyFeatures(if (dark) second.stars else second.clouds, origin, fraction, palette.celestial, ::pixelRect)
        }
    }

    val sunX = lerpFloat(a.sunX, b.sunX, fraction)
    val cx = sunX - 6f
    val cy = lerpFloat(a.sunY, b.sunY, fraction) - 6f
    pixelRect(cx - 2f, cy - 2f, 16f, 16f, palette.celestial.copy(alpha = 0.22f))
    pixelRect(cx, cy, 12f, 12f, palette.celestial)
    if (dark) {
        val crater = lerp(palette.celestial, palette.skyTop, 0.22f)
        pixelRect(cx + 2f, cy + 2f, 3f, 2f, crater)
        pixelRect(cx + 7f, cy + 5f, 3f, 3f, crater)
        pixelRect(cx + 3f, cy + 8f, 2f, 2f, crater)
    }

    for (layer in palette.mountains.indices) {
        for (index in firstTile..lastTile) {
            val origin = index * LANDSCAPE_GRID
            val first = primary.tile(index).mountainRidges[layer]
            val second = secondary.tile(index).mountainRidges[layer]
            for (step in first.indices) {
                val x = (origin + step * TERRAIN_STEP).toFloat()
                val ridge = lerpFloat(first[step], second[step], fraction)
                // Keep the original profile around the sun without letting it slope away indefinitely.
                val distance = abs(x.coerceIn(0f, LANDSCAPE_GRID.toFloat()) - sunX)
                val y = (62f + layer * 11f - ridge - distance / 6f).coerceAtMost(HORIZON - 1f)
                pixelRect(x, y, TERRAIN_STEP.toFloat(), HORIZON - y, palette.mountains[layer])
            }
        }
    }

    pixelRect(viewport.left, HORIZON, width, LANDSCAPE_GRID - HORIZON, palette.water)
    for (index in firstTile..lastTile) {
        val origin = index * LANDSCAPE_GRID
        drawSkyFeatures(primary.tile(index).ripples, origin, 1f - fraction, palette.ripple, ::pixelRect)
        if (fraction > 0f) {
            drawSkyFeatures(secondary.tile(index).ripples, origin, fraction, palette.ripple, ::pixelRect)
        }
    }
    for (i in a.reflectionOffsets.indices) {
        val first = a.reflectionOffsets[i]
        val second = b.reflectionOffsets[i]
        val shift = lerpFloat(first.shift, second.shift, fraction)
        val streakWidth = lerpFloat(first.width, second.width, fraction)
        pixelRect(sunX - shift, (81 + i * 3).toFloat(), streakWidth, 1f, palette.celestial)
    }

    for (index in firstTile..lastTile) {
        val origin = index * LANDSCAPE_GRID
        val first = primary.tile(index)
        val second = secondary.tile(index)
        for (step in first.shoreline.indices) {
            val x = (origin + step * TERRAIN_STEP).toFloat()
            val y = lerpFloat(first.shoreline[step], second.shoreline[step], fraction)
            pixelRect(x, y, TERRAIN_STEP.toFloat(), LANDSCAPE_GRID - y, palette.foreground)
        }
        for (i in first.trees.indices) {
            val tree = first.trees[i]
            val other = second.trees[i]
            val x = origin + lerpFloat(tree.x.toFloat(), other.x.toFloat(), fraction)
            val base = lerpFloat(tree.base, other.base, fraction)
            val h = lerpFloat(tree.height, other.height, fraction)
            val top = base - h
            pixelRect(x, top, 2f, h, palette.foreground)
            for (dy in 1 until h.toInt() - 5) {
                val canopyWidth = dy / 7 + dy % 5 / 2
                pixelRect(x - canopyWidth, top + dy, (2 * canopyWidth + 2).toFloat(), 1f, palette.foreground)
            }
        }
    }
}

private inline fun drawSkyFeatures(
    features: List<SkyFeature>,
    origin: Int,
    alpha: Float,
    color: Color,
    draw: (Float, Float, Float, Float, Color) -> Unit,
) {
    if (alpha <= 0.01f) return
    val tinted = color.copy(alpha = color.alpha * alpha)
    for (feature in features) {
        draw((origin + feature.x).toFloat(), feature.y.toFloat(), feature.width.toFloat(), 1f, tinted)
    }
}

internal data class LandscapePalette(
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
