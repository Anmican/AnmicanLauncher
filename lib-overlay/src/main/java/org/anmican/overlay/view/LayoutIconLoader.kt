/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.caverock.androidsvg.RenderOptions
import com.caverock.androidsvg.SVG
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import org.anmican.overlay.io.ControlPackSource
import org.anmican.overlay.io.LayoutResourcePath

/**
 * Drawable backed by a parsed [SVG].
 * - When [setExplicitTint] receives a non-null ARGB color, the SVG is rendered with white
 *   `currentColor` into a layer tinted via [ColorMatrixColorFilter], so both `currentColor`
 *   icons and single-color hardcoded SVGs adopt the requested tint while preserving opacity.
 * - When [setExplicitTint] receives `null`, the SVG renders without color filtering so
 *   multi-color SVGs retain their original palette (and `currentColor` defaults to white).
 */
internal class SvgIconDrawable(
    private val svg: SVG,
) : Drawable() {
    private var explicitTintColor: Int? = null
    private var drawableAlpha = 255
    private var externalColorFilter: ColorFilter? = null
    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedTintColor: Int? = null
    private var cachedTintFilter: ColorMatrixColorFilter? = null

    init {
        if (svg.documentViewBox == null) {
            val w = svg.documentWidth
            val h = svg.documentHeight
            if (w > 0f && h > 0f) {
                svg.setDocumentViewBox(0f, 0f, w, h)
            }
        }
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")
    }

    fun setExplicitTint(color: Int?) {
        if (explicitTintColor != color) {
            explicitTintColor = color
            cachedTintFilter = if (color != null) buildTintFilter(color) else null
            cachedTintColor = color
            invalidateSelf()
        }
    }

    override fun setTint(tintColor: Int) {
        setExplicitTint(tintColor)
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        externalColorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun mutate(): Drawable = SvgIconDrawable(svg)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val tint = explicitTintColor
        val tintAlpha = if (tint != null) Color.alpha(tint) else 255
        val effectiveAlpha = (drawableAlpha * tintAlpha) / 255
        if (effectiveAlpha <= 0) return

        val options = RenderOptions.create()
            .viewPort(0f, 0f, b.width().toFloat(), b.height().toFloat())
            .css("svg { color: #FFFFFF; }")

        val useLayer = tint != null || externalColorFilter != null || effectiveAlpha < 255
        val count = if (useLayer) {
            layerPaint.reset()
            layerPaint.isAntiAlias = true
            layerPaint.alpha = drawableAlpha
            layerPaint.colorFilter = when {
                tint != null -> {
                    if (cachedTintColor != tint || cachedTintFilter == null) {
                        cachedTintColor = tint
                        cachedTintFilter = buildTintFilter(tint)
                    }
                    cachedTintFilter
                }
                else -> externalColorFilter
            }
            canvas.saveLayer(
                b.left.toFloat(),
                b.top.toFloat(),
                b.right.toFloat(),
                b.bottom.toFloat(),
                layerPaint,
            )
        } else {
            canvas.save()
        }
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        svg.renderToCanvas(canvas, options)
        canvas.restoreToCount(count)
    }

    private fun buildTintFilter(argb: Int): ColorMatrixColorFilter {
        val r = Color.red(argb).toFloat()
        val g = Color.green(argb).toFloat()
        val b = Color.blue(argb).toFloat()
        val aScale = Color.alpha(argb) / 255f
        val matrix = ColorMatrix(
            floatArrayOf(
                0f, 0f, 0f, 0f, r,
                0f, 0f, 0f, 0f, g,
                0f, 0f, 0f, 0f, b,
                0f, 0f, 0f, aScale, 0f,
            ),
        )
        return ColorMatrixColorFilter(matrix)
    }
}

internal object LayoutIconLoader {
    fun decodeSvg(relativePath: String, input: InputStream): SVG? {
        if (!relativePath.endsWith(".svg", ignoreCase = true)) return null
        return runCatching {
            SVG.getFromInputStream(input)
        }.getOrNull()
    }
}

/**
 * Loads ACL 1.0 SVG icons from any [ControlPackSource] (directory or APK assets).
 */
class ControlPackIconProvider(
    private val source: ControlPackSource,
) : OverlayIconProvider {
    private val cache = ConcurrentHashMap<String, SVG>()

    override fun resolve(context: Context, iconKey: String): Drawable? {
        val segments = LayoutResourcePath.normalizeRelativePath(iconKey) ?: return null
        val normalizedKey = segments.joinToString("/")
        if (!normalizedKey.endsWith(".svg", ignoreCase = true)) return null
        val cached = cache[normalizedKey] ?: run {
            val decoded = source.open(normalizedKey)?.use { input ->
                LayoutIconLoader.decodeSvg(normalizedKey, input)
            } ?: return null
            cache.putIfAbsent(normalizedKey, decoded) ?: decoded
        }
        return SvgIconDrawable(cached)
    }
}
