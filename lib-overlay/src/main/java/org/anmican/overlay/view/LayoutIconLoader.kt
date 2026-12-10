/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.caverock.androidsvg.RenderOptions
import com.caverock.androidsvg.SVG
import org.anmican.overlay.io.LayoutResourcePath
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Drawable backed by a parsed [SVG]. Applies `currentColor` CSS tinting when [setTint] is called
 * so monochrome SVGs match button `contentColor` while explicitly colored SVGs keep their own palette.
 */
internal class SvgIconDrawable(
    private val svg: SVG,
) : Drawable() {
    private var tintRgb = 0xFFFFFF
    private var tintAlpha = 255
    private var drawableAlpha = 255
    private var colorFilter: ColorFilter? = null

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

    override fun setTint(tintColor: Int) {
        tintRgb = tintColor and 0x00FFFFFF
        tintAlpha = Color.alpha(tintColor)
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        this.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun mutate(): Drawable = SvgIconDrawable(svg)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val effectiveAlpha = (drawableAlpha * tintAlpha) / 255
        if (effectiveAlpha <= 0) return

        val options = RenderOptions.create()
            .viewPort(0f, 0f, b.width().toFloat(), b.height().toFloat())
            .css(String.format("svg { color: #%06X; }", tintRgb))

        val count = if (effectiveAlpha < 255) {
            canvas.saveLayerAlpha(
                b.left.toFloat(),
                b.top.toFloat(),
                b.right.toFloat(),
                b.bottom.toFloat(),
                effectiveAlpha,
            )
        } else {
            canvas.save()
        }
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        svg.renderToCanvas(canvas, options)
        canvas.restoreToCount(count)
    }
}

/**
 * BitmapDrawable that preserves original PNG/WebP RGB colors even when the host button calls
 * [setTint], applying only the tint's alpha channel.
 */
internal class UntintedBitmapDrawable(
    resources: Resources,
    bitmap: Bitmap,
) : BitmapDrawable(resources, bitmap) {
    override fun setTint(tintColor: Int) {
        alpha = Color.alpha(tintColor)
    }
}

internal object LayoutIconLoader {
    sealed interface CachedIcon {
        data class Vector(val svg: SVG) : CachedIcon
        data class Raster(val bitmap: Bitmap) : CachedIcon
    }

    fun decode(relativePath: String, input: InputStream): CachedIcon? {
        val ext = relativePath.substringAfterLast('.', "").lowercase()
        return if (ext == "svg") {
            runCatching {
                CachedIcon.Vector(SVG.getFromInputStream(input))
            }.getOrNull()
        } else {
            runCatching {
                BitmapFactory.decodeStream(input)?.let { CachedIcon.Raster(it) }
            }.getOrNull()
        }
    }

    fun CachedIcon.toDrawable(context: Context): Drawable = when (this) {
        is CachedIcon.Vector -> SvgIconDrawable(svg)
        is CachedIcon.Raster -> UntintedBitmapDrawable(context.resources, bitmap)
    }
}

/**
 * Loads button SVG/PNG/WebP icons from a layout directory without resolving symbolic links.
 */
class DirectoryIconProvider(
    private val layoutDir: File,
) : OverlayIconProvider {
    private val cache = ConcurrentHashMap<String, LayoutIconLoader.CachedIcon>()

    override fun resolve(context: Context, iconKey: String): Drawable? {
        if (iconKey.isBlank()) return null
        val cached = cache[iconKey] ?: run {
            val filePath = LayoutResourcePath.resolveRegularFileNoFollow(layoutDir, iconKey) ?: return null
            val decoded = runCatching {
                LayoutResourcePath.openNoFollow(filePath).use { input ->
                    LayoutIconLoader.decode(iconKey, input)
                }
            }.getOrNull() ?: return null
            cache.putIfAbsent(iconKey, decoded) ?: decoded
        }
        return with(LayoutIconLoader) { cached.toDrawable(context) }
    }
}

/**
 * Loads button SVG/PNG/WebP icons from an APK assets subdirectory (e.g. bundled default layout).
 */
class AssetDirectoryIconProvider(
    private val assetSubDir: String,
) : OverlayIconProvider {
    private val cache = ConcurrentHashMap<String, LayoutIconLoader.CachedIcon>()

    override fun resolve(context: Context, iconKey: String): Drawable? {
        val segments = LayoutResourcePath.normalizeRelativePath(iconKey) ?: return null
        val normalizedKey = segments.joinToString("/")
        val cached = cache[normalizedKey] ?: run {
            val fullAssetPath = "$assetSubDir/$normalizedKey"
            val decoded = runCatching {
                context.assets.open(fullAssetPath).use { input ->
                    LayoutIconLoader.decode(normalizedKey, input)
                }
            }.getOrNull() ?: return null
            cache.putIfAbsent(normalizedKey, decoded) ?: decoded
        }
        return with(LayoutIconLoader) { cached.toDrawable(context) }
    }
}
