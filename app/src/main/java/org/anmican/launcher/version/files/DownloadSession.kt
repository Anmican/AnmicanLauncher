/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.files

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.DownloadHandle
import org.anmican.launcher.download.DownloadNetworkGuard
import org.anmican.launcher.download.DownloadProgress
import org.anmican.launcher.download.DownloadResult
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.utils.writeAtomically

/** One cancellable operation shared by metadata fetches and instance file preparation. */
class DownloadSession(
    val cacheDir: Path,
    val concurrency: Int = 16,
    val onLog: (String) -> Unit = {},
    val onPhase: (InstallPhase) -> Unit = {},
    val onDownloadProgress: (DownloadProgress) -> Unit = {},
    private val engine: DownloadEngine = DownloadEngine.shared,
    private val networkGuard: DownloadNetworkGuard? = null,
) {
    @Volatile
    private var activeDownload: DownloadHandle? = null
    private val cancelRequested = AtomicBoolean(false)
    val cancelled: Boolean get() = cancelRequested.get()

    fun cancel() {
        cancelRequested.set(true)
        activeDownload?.cancel()
    }

    fun resumeFromMeteredApproval() {
        activeDownload?.let(engine::resumeFromMeteredApproval)
    }

    fun checkActive() {
        if (cancelled) throw CancellationException(appString(R.string.canceled))
    }

    fun metadataPath(url: String): Path = cacheDir.resolve("version-metadata")
        .resolve(Sha1.hex(url.toByteArray()) + ".json")

    /** Callers choose whether to refresh. Hash-bearing metadata always verifies cached bytes. */
    suspend fun metadata(
        url: String,
        refresh: Boolean = true,
        hash: ExpectedHash? = null,
        validate: ((ByteArray) -> Boolean)? = null,
        onUpdate: (suspend (String) -> Unit)? = null,
    ): String = metadataBytes(
        url = url,
        refresh = refresh,
        hash = hash,
        validate = validate,
        onUpdate = onUpdate?.let { callback ->
            { bytes -> callback(bytes.decodeToString(throwOnInvalidSequence = true)) }
        },
    ).decodeToString(throwOnInvalidSequence = true)

    internal suspend fun metadataBytes(
        url: String,
        refresh: Boolean = true,
        hash: ExpectedHash? = null,
        validate: ((ByteArray) -> Boolean)? = null,
        onUpdate: (suspend (ByteArray) -> Unit)? = null,
    ): ByteArray {
        checkActive()
        val target = metadataPath(url)
        if (Files.isRegularFile(target) && (!refresh || hash != null)) {
            val cached = Files.readAllBytes(target)
            val hashOk = hash == null || hash.algorithm.hexOf(cached).equals(hash.hex, ignoreCase = true)
            val validOk = hash != null || validate?.invoke(cached) != false
            if (hashOk && validOk) return cached
        }
        val bytes = engine.fetch(
            url = url,
            expectedHash = hash,
            validate = validate,
            onUpdate = if (onUpdate != null && hash == null) {
                { updated ->
                    if (!cancelled) {
                        target.writeAtomically(updated)
                        onUpdate(updated)
                    }
                }
            } else {
                null
            },
        )
        checkActive()
        target.writeAtomically(bytes)
        return bytes
    }

    suspend fun download(task: DownloadTask): DownloadResult = coroutineScope {
        checkActive()
        val handle = engine.submit(task, networkGuard)
        activeDownload = handle
        handle.start()
        if (cancelled) handle.cancel()
        val observer =
            launch(start = CoroutineStart.UNDISPATCHED) { handle.progress.collect(onDownloadProgress) }
        try {
            handle.awaitResult()
        } finally {
            observer.cancel()
            handle.cancel()
            activeDownload = null
        }
    }
}
