/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.files

import androidx.annotation.StringRes
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadResult
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.version.metadata.MinecraftJson
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext

enum class InstallPhase(@StringRes val labelRes: Int) {
    MANIFEST(R.string.reading_version_manifest),
    VERSION_JSON(R.string.reading_version_configuration),
    LOADER_METADATA(R.string.reading_mod_loader_configuration),
    LIBRARIES(R.string.client_and_libraries),
    ASSET_INDEX(R.string.reading_asset_index),
    ASSETS(R.string.game_asset_files),
    LOADER_FILES(R.string.processing_loader_files),
    PACK_ARCHIVE(R.string.pack_phase_archive),
    PACK_FILES(R.string.pack_phase_files),
    PACK_OVERRIDES(R.string.pack_phase_overrides),
    DONE(R.string.install_complete);

    val label get() = appString(labelRes)
}

data class InstallSummary(
    val clientAndLibs: DownloadResult,
    val assets: DownloadResult?,

    val cancelled: Boolean,
) {
    val ok: Boolean
        get() = !cancelled &&
                clientAndLibs.ok &&
                (assets?.ok == true)
}


enum class ResourceCategory(@StringRes val labelRes: Int) {
    CLIENT(R.string.client_files),
    LIBRARIES(R.string.game_libraries),
    ASSETS(R.string.game_assets),
    MOD_LOADER(R.string.mod_loader_files);

    val label get() = appString(labelRes)
}

enum class ResourceProblemKind(@StringRes val labelRes: Int) {
    MISSING(R.string.missing),
    CORRUPTED(R.string.damaged),
    UNREADABLE(R.string.unreadable);

    val label get() = appString(labelRes)
}

data class ResourceVerificationIssue(
    val category: ResourceCategory,
    val kind: ResourceProblemKind,
    val path: Path,
    val displayName: String,
    val reason: String,
)

fun List<ResourceVerificationIssue>.summaryTitle(): String {
    val categoryLabel = map { it.category }.distinct().singleOrNull()?.label ?: appString(R.string.game_files)
    val hasMissing = any { it.kind == ResourceProblemKind.MISSING }
    val hasDamaged = any { it.kind != ResourceProblemKind.MISSING }
    val suffix = when {
        hasMissing && hasDamaged -> appString(R.string.missing_or_damaged)
        hasMissing -> appString(R.string.missing)
        else -> appString(R.string.damaged)
    }
    return appString(R.string.resource_issue_title, categoryLabel, suffix)
}

private fun formatExceptionMessage(issues: List<ResourceVerificationIssue>): String {
    val first = issues.first()
    val extra = if (issues.size > 1) appString(R.string.more_issues, issues.size - 1) else ""
    return appString(R.string.game_file_check_failed, first.path, first.reason, extra)
}

internal class ResourceVerificationException(
    val issues: List<ResourceVerificationIssue>,
    cause: IOException? = null,
) : IOException(formatExceptionMessage(issues), cause) {
    init {
        require(issues.isNotEmpty())
    }

    constructor(issue: ResourceVerificationIssue, cause: IOException? = null) : this(
        listOf(issue),
        cause
    )
}

object VersionResources {
    /** Checks local files only. Installation and repair use prepare(). */
    internal suspend fun verify(
        files: VersionFiles,
        context: VersionRuleContext = VersionRuleContext.ANDROID_ARM64,
    ) {
        val version = files.version
        val root = files.root
        val plan =
            VersionFileResolver.plan(version, files.clientPath, context, includeAssets = true)
        val coroutine = currentCoroutineContext()
        val issues = mutableListOf<ResourceVerificationIssue>()
        var assetIndexFailed = false

        for (kind in VersionFileKind.entries) {
            for (file in plan.byKind(kind)) {
                val (category, displayName) = when (kind) {
                    VersionFileKind.CLIENT_JAR -> ResourceCategory.CLIENT to
                            (file.destination.fileName?.toString() ?: file.destination.toString())

                    VersionFileKind.LIBRARY -> ResourceCategory.LIBRARIES to
                            (file.destination.fileName?.toString() ?: file.destination.toString())

                    VersionFileKind.ASSET_INDEX -> ResourceCategory.ASSETS to
                            appString(R.string.asset_index, file.destination.fileName)

                    VersionFileKind.LOGGING_CONFIG -> ResourceCategory.ASSETS to appString(R.string.logging_configuration)
                }
                verifyFile(
                    root,
                    file,
                    category,
                    displayName
                ) { coroutine.ensureActive() }?.let { issue ->
                    issues += issue
                    if (kind == VersionFileKind.ASSET_INDEX) assetIndexFailed = true
                }
            }
        }

        val indexId = version.assetIndexName()
        if (indexId == null) {
            if (issues.isEmpty()) throw InvalidState(R.string.asset_index_hash_missing)
        } else if (!assetIndexFailed) {
            val indexPath = Path.of("assets/indexes/$indexId.json")
            val indexDisplayName = appString(R.string.asset_index_json, indexId)
            val index = readAssetIndex(root, indexId, indexId)
            if (index == null) {
                val exists = Files.isRegularFile(root.resolve(indexPath))
                issues += ResourceVerificationIssue(
                    category = ResourceCategory.ASSETS,
                    kind = if (exists) ResourceProblemKind.CORRUPTED else ResourceProblemKind.MISSING,
                    path = indexPath,
                    displayName = indexDisplayName,
                    reason = if (exists) appString(R.string.asset_index_damaged_or_unreadable) else appString(R.string.asset_index_missing),
                )
            } else if (!hasValidAssetObjects(index)) {
                issues += ResourceVerificationIssue(
                    category = ResourceCategory.ASSETS,
                    kind = ResourceProblemKind.CORRUPTED,
                    path = indexPath,
                    displayName = indexDisplayName,
                    reason = appString(R.string.invalid_asset_index_object),
                )
            } else {
                val namesByHash = linkedMapOf<String, MutableList<String>>()
                index.objects.orEmpty().forEach { (name, obj) ->
                    val hash = obj.hash ?: return@forEach
                    namesByHash.getOrPut(hash) { mutableListOf() }.add(name)
                }
                for (file in VersionFileResolver.planAssetObjects(index)) {
                    val names = file.sha1?.let(namesByHash::get).orEmpty()
                    val displayName = when {
                        names.size == 1 -> names.first()
                        names.size > 1 -> appString(R.string.and_others_total, names.first(), names.size)
                        else -> file.destination.fileName?.toString() ?: file.destination.toString()
                    }
                    verifyFile(root, file, ResourceCategory.ASSETS, displayName) {
                        coroutine.ensureActive()
                    }?.let { issues += it }
                }
            }
        }

        if (issues.isNotEmpty()) throw ResourceVerificationException(issues)
    }

    internal fun verifyFile(
        root: Path,
        file: VersionFile,
        category: ResourceCategory,
        displayName: String,
        checkActive: () -> Unit,
    ): ResourceVerificationIssue? {
        checkActive()
        val path = root.resolve(file.destination)
        fun issue(kind: ResourceProblemKind, reason: String) = ResourceVerificationIssue(
            category = category,
            kind = kind,
            path = file.destination,
            displayName = displayName,
            reason = reason,
        )
        return try {
            when {
                !Files.isRegularFile(path) -> issue(ResourceProblemKind.MISSING, appString(R.string.files_missing))
                file.expectedSize != null && Files.size(path) != file.expectedSize ->
                    issue(ResourceProblemKind.CORRUPTED, appString(R.string.file_size_mismatch))

                else -> {
                    val sha1 = file.sha1 ?: cachedSha1(path)
                    ?: return issue(ResourceProblemKind.CORRUPTED, appString(R.string.local_sha1_missing))
                    if (!HashAlgorithm.SHA1.ofFile(path.toFile(), checkActive)
                            .equals(sha1, ignoreCase = true)
                    ) {
                        issue(ResourceProblemKind.CORRUPTED, appString(R.string.sha1_mismatch))
                    } else null
                }
            }
        } catch (_: IOException) {
            issue(ResourceProblemKind.UNREADABLE, appString(R.string.cannot_read_file_or_checksum))
        }
    }

    suspend fun prepare(
        files: VersionFiles,
        operation: DownloadSession,
        context: VersionRuleContext = VersionRuleContext.ANDROID_ARM64,
    ): InstallSummary {
        operation.checkActive()
        val version = files.version
        val gameDir = files.root
        val plan = VersionFileResolver.plan(
            version,
            files.clientPath,
            context,
            includeAssets = true,
            onLog = operation.onLog
        )
        operation.onLog(appString(R.string.resources_target_files_mb, plan.targets.size, plan.totalBytes / 1024 / 1024))
        val first = prepareFiles(gameDir, plan.targets, InstallPhase.LIBRARIES, operation)
        operation.onLog(
            appString(R.string.install_batch_summary, first.reusedCount, first.downloadedCount),
        )
        first.items.forEach { result ->
            result.error?.let { operation.onLog("[install] ✗ ${gameDir.relativize(result.item.destination)}: $it") }
        }

        if (operation.cancelled) {
            return summaryOf(first, null, operation)
        }
        val assetsResult = when {
            !first.ok -> {
                operation.onLog(appString(R.string.skipping_assets))
                null
            }

            else -> downloadAssets(gameDir, version, operation)
        }

        val result = summaryOf(first, assetsResult, operation)
        return result
    }

    private suspend fun downloadAssets(
        gameDir: Path,
        version: VersionJson,
        operation: DownloadSession,
    ): DownloadResult {
        val indexId = version.assetIndexName() ?: throw InvalidState(R.string.asset_index_hash_missing)
        operation.onPhase(InstallPhase.ASSET_INDEX)
        val index = readAssetIndex(gameDir, indexId, version.assetIndex?.sha1)
        if (index == null) {
            operation.onLog(appString(R.string.asset_index_read_failure, indexId))
            throw InvalidState(R.string.reinstall_missing_assets)
        }

        if (!hasValidAssetObjects(index)) throw InvalidInput(R.string.invalid_asset_index_object)
        val notes = mutableListOf<String>()
        val objects = VersionFileResolver.planAssetObjects(index, notes = notes)
        notes.forEach { operation.onLog("[assets] $it") }
        val totalBytes = objects.sumOf { it.expectedSize ?: 0 }
        operation.onLog(
            appString(R.string.asset_index_stats, indexId, objects.size, formatByteCount(totalBytes))
        )
        val result = executeDownload(
            gameDir, objects.map(::downloadItem), ASSET_CONCURRENCY,
            InstallPhase.ASSETS, operation
        )
        operation.onLog(
            appString(R.string.assets_reused_downloaded, result.reusedCount, result.downloadedCount) +
                    appString(R.string.average, formatTransferRate(result.averageBytesPerSecond)),
        )
        result.items.forEach { file ->
            file.error?.let { operation.onLog("[assets] ✗ ${gameDir.relativize(file.item.destination)}: $it") }
        }
        return result
    }

    /** Maven profiles may omit hashes. Cache upstream checksums next to the shared library. */
    private suspend fun resolveHashes(
        root: Path,
        items: List<DownloadItem>,
        operation: DownloadSession
    ): List<DownloadItem> = items.map { item ->
        if (item.expectedHash != null) item else {
            val file = root.resolve(item.destination)
            val checksum = checksumPath(file)
            val hash = cachedSha1(file)
                ?: checkNotNull(parseSha1(operation.metadata(item.url + ".sha1"))) {
                    appString(R.string.invalid_sha1_for, item.destination)
                }.also {
                    Files.createDirectories(checksum.parent)
                    val temporary = Files.createTempFile(checksum.parent, "checksum-", ".tmp")
                    try {
                        temporary.toFile().writeText(it)
                        Files.move(
                            temporary, checksum, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING
                        )
                    } finally {
                        Files.deleteIfExists(temporary)
                    }
                }
            item.copy(expectedHash = ExpectedHash.sha1(hash))
        }
    }

    private fun checksumPath(file: Path): Path =
        file.resolveSibling(file.fileName.toString() + ".sha1")

    private fun cachedSha1(file: Path): String? {
        val checksum = checksumPath(file)
        return if (Files.isRegularFile(checksum)) parseSha1(checksum.toFile().readText()) else null
    }

    private fun parseSha1(text: String): String? =
        text.trim().substringBefore(' ').substringBefore('\t').takeIf(SHA1_PATTERN::matches)

    private fun hasValidAssetObjects(index: AssetIndex): Boolean =
        index.objects?.values?.all { it.hash?.let(SHA1_PATTERN::matches) == true } == true

    private val SHA1_PATTERN = Regex("[0-9a-fA-F]{40}")

    internal suspend fun prepareFiles(
        root: Path,
        targets: List<VersionFile>,
        phase: InstallPhase,
        operation: DownloadSession,
    ): DownloadResult {
        if (targets.isEmpty()) return DownloadResult(
            emptyList(),
            cancelled = false,
            networkBytes = 0L,
            transferElapsedMs = 0L
        )
        operation.onPhase(phase)
        return executeDownload(
            root,
            resolveHashes(root, targets.map(::downloadItem), operation),
            operation.concurrency,
            phase,
            operation,
        )
    }

    private suspend fun executeDownload(
        root: Path, targets: List<DownloadItem>, concurrency: Int,
        phase: InstallPhase, operation: DownloadSession
    ): DownloadResult {
        operation.onPhase(phase)
        return operation.download(
            DownloadTask(
                targets.map { it.copy(destination = root.resolve(it.destination)) },
                concurrency
            )
        )
    }

    private fun summaryOf(
        clientAndLibs: DownloadResult,
        assets: DownloadResult?,
        operation: DownloadSession
    ) =
        InstallSummary(clientAndLibs, assets, operation.cancelled)

    private const val ASSET_CONCURRENCY = 32

    private fun downloadItem(file: VersionFile): DownloadItem =
        DownloadItem(
            file.url,
            file.destination,
            file.sha1?.let(ExpectedHash::sha1),
            file.expectedSize
        )

    fun readAssetIndex(gameDir: Path, indexId: String, expectedSha1: String? = null): AssetIndex? {
        val file = gameDir.resolve("assets/indexes/$indexId.json")
        if (!java.nio.file.Files.isRegularFile(file)) return null
        return runCatching {
            val bytes = Files.readAllBytes(file)
            if (expectedSha1 != null && !Sha1.hex(bytes)
                    .equals(expectedSha1, ignoreCase = true)
            ) return null
            MinecraftJson.decodeFromString(
                AssetIndex.serializer(),
                bytes.decodeToString(),
            )
        }.getOrNull()
    }


}


/** asset index（assets/indexes/<id>.json） */
@Serializable
data class AssetIndex(val objects: Map<String, AssetObject>? = null) {
    @Serializable
    data class AssetObject(val hash: String? = null, val size: Long? = null)
}
