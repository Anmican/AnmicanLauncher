/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import org.anmican.launcher.R
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.anmican.launcher.account.AccountType
import org.anmican.launcher.account.LauncherAccount
import org.anmican.launcher.account.playerHead
import org.anmican.launcher.account.textureHash
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@Composable
internal fun PlayerAvatar(account: LauncherAccount, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val shape = RoundedCornerShape(6.dp)
    val modifier = Modifier.size(size)
    val hash = account.skinHash.takeIf { account.type == AccountType.MICROSOFT }
    val context = LocalContext.current.applicationContext
    val head = if (hash != null) {
        key(hash) {
            val cached = remember { heads.get(hash) }
            val result by produceState<Result<Bitmap?>?>(cached?.let { Result.success(it) }) {
                if (cached == null) {
                    value = withContext(Dispatchers.IO) {
                        try {
                            Result.success(loadHead(context.cacheDir, hash)?.also { heads.put(hash, it) })
                        } catch (error: IOException) {
                            Result.failure(error)
                        } catch (error: IllegalArgumentException) {
                            Result.failure(error)
                        }
                    }
                }
            }
            if (result == null) {
                org.anmican.launcher.ui.Skeleton(modifier, shape)
                return
            }
            result?.getOrNull()
        }
    } else if (account.type == AccountType.OFFLINE) {
        remember(account.name) { defaultHead(account.name) }
    } else null
    if (head == null) {
        val colors = MaterialTheme.colorScheme
        Icon(
            painterResource(R.drawable.ic_person),
            contentDescription = null,
            modifier = modifier.background(colors.surfaceContainerHighest, shape).padding(size * .16f),
            tint = colors.onSurfaceVariant,
        )
        return
    }
    Image(head.asImageBitmap(), null, modifier.clip(shape), filterQuality = FilterQuality.None)
}

private val heads = LruCache<String, Bitmap>(64)
private val textures by lazy {
    OkHttpClient.Builder().followRedirects(false).callTimeout(12, TimeUnit.SECONDS).build()
}

private fun loadHead(directory: File, hash: String): Bitmap? {
    val url = "https://textures.minecraft.net/texture/$hash"
    if (textureHash(url) != hash) return null
    val cached = File(directory, "head-$hash.png")
    if (cached.isFile) BitmapFactory.decodeFile(cached.path)?.let { return it }

    val bytes = textures.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful) return null
        val source = response.body.source()
        if (source.request(256 * 1024L + 1)) return null
        source.readByteArray()
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outMimeType != "image/png" || bounds.outWidth != 64 ||
        (bounds.outHeight != 64 && bounds.outHeight != 32)
    ) return null
    val skin = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val head = Bitmap.createBitmap(
        playerHead(skin.height == 32, skin::getPixel),
        8,
        8,
        Bitmap.Config.ARGB_8888
    )
    try {
        val temp = File.createTempFile("head-", ".tmp", directory)
        try {
            if (temp.outputStream()
                    .use { head.compress(Bitmap.CompressFormat.PNG, 100, it) }
            ) temp.renameTo(cached)
        } finally {
            temp.delete()
        }
    } catch (_: IOException) {
        // The in-memory image remains usable when the cache is unavailable.
    }
    return head
}

private fun defaultHead(name: String): Bitmap {
    val seed = name.hashCode() * -1640531527
    val hair = listOf(0x593526, 0x302838, 0xb45734, 0xc49447)[seed ushr 30]
    val skin = listOf(0xeeb58c, 0xbf805c, 0x915a43, 0xffcfa6)[(seed ushr 24) and 3]
    val eyes = listOf(0x326695, 0x443274, 0x328067, 0x583529)[(seed ushr 16) and 3]
    val fringe = listOf("HHHSSSSH", "HSSSSHHH", "HHSHHSSH", "HSSSSSSH")[seed and 3]
    val pattern = "HHhhHHhH" + "hHHHhhHH" + fringe + "HSSSSSSH" +
            "SWESSEWS" + "sSSssSSs" + "SSSmmSSS" + "sSSSSSSs"

    fun shade(rgb: Int) = ((rgb and 0xfefefe) ushr 1) + ((rgb and 0xfcfcfc) ushr 2)
    val pixels = IntArray(64) { i ->
        (255 shl 24) or when (pattern[i]) {
            'H' -> hair
            'h' -> shade(hair)
            'W' -> 0xfff9ee
            'E' -> eyes
            's' -> shade(skin)
            'm' -> 0x733c39
            else -> skin
        }
    }
    return Bitmap.createBitmap(pixels, 8, 8, Bitmap.Config.ARGB_8888)
}
