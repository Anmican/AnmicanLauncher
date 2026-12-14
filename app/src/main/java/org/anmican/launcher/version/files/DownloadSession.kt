/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.files

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.download.DownloadHandle
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadNetworkGuard
import org.anmican.launcher.download.DownloadProgress
import org.anmican.launcher.download.DownloadResult
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.Sha1

/** One cancellable operation shared by metadata downloads and instance file preparation. */
class DownloadSession(
    val cacheDir: Path,
    val concurrency: Int = 8,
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
        cancelRequested.set(true); activeDownload?.cancel()
    }

    fun resumeFromMeteredApproval() {
        activeDownload?.let(engine::resumeFromMeteredApproval)
    }

    fun checkActive() {
        if (cancelled) throw kotlinx.coroutines.CancellationException(appString(R.string.canceled))
    }

    fun metadataPath(url: String): Path = cacheDir.resolve("version-metadata")
        .resolve(Sha1.hex(url.toByteArray()) + ".json")

    /** Callers choose whether to issue a task. Hash-bearing tasks always verify cached bytes. */
    suspend fun metadata(
        url: String,
        refresh: Boolean = true,
        hash: ExpectedHash? = null
    ): String {
        return metadataBytes(url, refresh, hash).decodeToString(throwOnInvalidSequence = true)
    }

    internal suspend fun metadataBytes(
        url: String,
        refresh: Boolean = true,
        hash: ExpectedHash? = null,
    ): ByteArray {
        checkActive()
        val target = metadataPath(url)
        if (hash != null || refresh || !Files.isRegularFile(target)) {
            val result = download(DownloadTask(listOf(DownloadItem(url, target, hash))))
            checkActive()
            check(result.ok) {
                result.items.firstNotNullOfOrNull { it.error } ?: appString(R.string.metadata_download_failed, url)
            }
        }
        return Files.readAllBytes(target)
    }

    suspend fun download(task: DownloadTask): DownloadResult = coroutineScope {
        checkActive()
        val handle = engine.submit(task, onLog, networkGuard)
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
