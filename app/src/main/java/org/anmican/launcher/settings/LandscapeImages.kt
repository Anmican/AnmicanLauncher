/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.settings

import android.content.Context
import org.anmican.launcher.version.GameInstance
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal sealed interface LandscapeImage {
    val id: String? get() = null
    val loading: Boolean get() = this is LoadingSettings || this is Decoding

    data object LoadingSettings : LandscapeImage
    data class Decoding(override val id: String) : LandscapeImage
    data object Generated : LandscapeImage
    data class Custom(override val id: String, val bitmap: Bitmap) : LandscapeImage
    data class Unavailable(override val id: String?) : LandscapeImage
}

internal object LandscapeImages {
    private const val MAX_EDGE = 2560
    private const val MAX_PIXELS = 4_000_000
    private const val MAX_FILE_BYTES = 128L * 1024 * 1024
    private val imageName = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

    private val cache = object : LruCache<Path, LandscapeImage>(48 * 1024 * 1024) {
        override fun sizeOf(key: Path, value: LandscapeImage) =
            ((value as? LandscapeImage.Custom)?.bitmap?.allocationByteCount ?: 0) + 512
    }
    // DataStore can notify readers of a new reference before updateData returns to the importer.
    private val preparedImages = ConcurrentHashMap<String, LandscapeImage.Custom>()

    fun cached(directory: Path): LandscapeImage? = cache.get(directory)

    // The game process receives an already resolved private file reference and owns its decoded bitmap.
    suspend fun loadCurtainImage(context: Context, id: String): LandscapeImage = withContext(Dispatchers.IO) {
        val bitmap = imageFile(context, id)?.let { file ->
            runCatching { decode(file) }.getOrNull()
        }
        if (bitmap != null) LandscapeImage.Custom(id, bitmap) else LandscapeImage.Unavailable(id)
    }

    fun observe(context: Context, instance: GameInstance) = flow<LandscapeImage> {
        val directory = instance.directory
        instance.settings.data
            .map { it.landscapeImageId }
            .distinctUntilChanged()
            .collect { id ->
                val resolved = if (id == null) {
                    LandscapeImage.Generated
                } else {
                    val file = imageFile(context, id)
                    val available = preparedImages[id]
                        ?: (cache.get(directory) as? LandscapeImage.Custom)?.takeIf { it.id == id }
                    when {
                        file?.isFile != true -> LandscapeImage.Unavailable(id)
                        available != null -> available
                        else -> {
                            emit(LandscapeImage.Decoding(id))
                            val bitmap = runCatching { decode(file) }.getOrNull()
                            if (bitmap == null) LandscapeImage.Unavailable(id)
                            else LandscapeImage.Custom(id, bitmap)
                        }
                    }
                }
                cache.put(directory, resolved)
                emit(resolved)
            }
    }.catch { failure ->
        if (failure !is Exception || failure is CancellationException) throw failure
        cache.remove(instance.directory)
        emit(LandscapeImage.Unavailable(null))
    }.flowOn(Dispatchers.IO)

    suspend fun update(context: Context, instance: GameInstance, uri: Uri?) {
        val directory = instance.directory
        val id = uri?.let { UUID.randomUUID().toString() }
        val file = imageFile(context, id)
        var staged: File? = null
        var committed = false
        try {
            val bitmap = if (uri != null && file != null) {
                val destination = checkNotNull(file.parentFile)
                check(destination.isDirectory || destination.mkdirs())
                val temp = File.createTempFile("landscape-", ".part", context.cacheDir)
                staged = temp
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IOException()
                input.use { source ->
                    temp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = source.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_FILE_BYTES) throw IOException()
                            output.write(buffer, 0, read)
                        }
                    }
                }
                decode(temp).also { check(temp.renameTo(file)) }
            } else null

            // Keep the file and its DataStore reference consistent if cancellation arrives at commit.
            currentCoroutineContext().ensureActive()
            val image = if (id != null && bitmap != null) LandscapeImage.Custom(id, bitmap)
                else LandscapeImage.Generated
            if (image is LandscapeImage.Custom) preparedImages[image.id] = image
            withContext(NonCancellable) {
                instance.settings.commitCover { settings ->
                    var previous: String? = null
                    settings.updateData {
                        previous = it.landscapeImageId
                        it.copy(landscapeImageId = id)
                    }
                    committed = true
                    cache.put(directory, image)
                    removeFile(context, previous)
                }
            }
        } finally {
            if (id != null) preparedImages.remove(id)
            staged?.delete()
            if (!committed) file?.delete()
        }
    }

    fun removeForDeletedInstance(context: Context, directory: Path, id: String?) {
        cache.remove(directory)
        removeFile(context, id)
    }

    private fun imageFile(context: Context, id: String?): File? =
        id?.takeIf(imageName::matches)?.let { File(context.filesDir, "landscapes/$it") }

    private fun removeFile(context: Context, id: String?) {
        imageFile(context, id)?.delete()
    }

    private fun decode(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val (width, height) = info.size.let { it.width to it.height }
            val scale = minOf(
                1.0,
                MAX_EDGE.toDouble() / maxOf(width, height),
                sqrt(MAX_PIXELS.toDouble() / (width.toDouble() * height)),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (scale < 1.0) {
                decoder.setTargetSize(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
}
