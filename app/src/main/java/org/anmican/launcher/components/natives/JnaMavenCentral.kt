/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadItem
import org.anmican.launcher.download.DownloadTask
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.metadata.MavenLibrary
import org.anmican.launcher.version.metadata.NativeRequirements
import java.nio.file.Files
import java.util.zip.ZipFile

internal object JnaMavenCentral {
    @Serializable
    data class Release(
        val maven: String,
        val filename: String,
        val compatibleVersions: List<String>,
        val aar: FileIdentity,
        val library: FileIdentity,
        val minAndroidApi: Int,
    ) {
        @Transient
        private val coordinate = MavenLibrary.parse("$maven@aar").also {
            require("${it.group}:${it.artifact}" == NativeRequirements.JNA && it.classifier == null) {
                appString(R.string.jna_invalid_coordinate, maven)
            }
        }
        fun matches(installed: RuntimeNativePackages.InstalledLibrary): Boolean =
            installed.record.artifact == NativeRequirements.JNA && installed.id == library.sha256

        val version get() = coordinate.version
        val aarName get() = coordinate.path.substringAfterLast('/')
        fun url(useAliyun: Boolean): String {
            val repository = if (useAliyun) "https://maven.aliyun.com/repository/central"
                else "https://repo.maven.apache.org/maven2"
            return "$repository/${coordinate.path}"
        }
    }

    @Serializable
    data class FileIdentity(val size: Long, val sha256: String)

    val releases get() = NativeCatalog.current.jna

    private val byRequestedVersion by lazy {
        buildMap {
            for (release in releases) {
                check(release.version in release.compatibleVersions) { appString(R.string.jna_missing_own_version, release.version) }
                for (version in release.compatibleVersions) {
                    check(put(version, release) == null) { appString(R.string.jna_duplicate_version, version) }
                }
            }
        }
    }
    val upstreamVersions get() = releases.map { it.version }
    fun releaseFor(version: String): Release? = byRequestedVersion[version]

    suspend fun install(
        version: String,
        storage: RuntimeNativePackages,
        downloads: DownloadSession,
        useAliyun: Boolean = false,
    ): RuntimeNativePackages.InstalledLibrary {
        val release = checkNotNull(releaseFor(version)) {
            appString(R.string.jna_unmapped_version, version)
        }
        val library = NativePackageManifest.Library(
            name = "JNA ${release.version}",
            artifact = NativeRequirements.JNA,
            path = "${NativePackageManifest.ABI}/${release.filename}",
            compatibleVersions = release.compatibleVersions,
            size = release.library.size,
            sha256 = release.library.sha256,
        )
        storage.installed().firstOrNull(release::matches)?.let { existing ->
            return storage.installMissingJna(version, library, release.minAndroidApi, existing.file)
        }
        val directory = downloads.cacheDir.resolve("jna-maven-central")
        val aar = directory.resolve(release.aarName)
        val item = DownloadItem(release.url(useAliyun), aar, ExpectedHash.sha256(release.aar.sha256), release.aar.size)
        val result = downloads.download(DownloadTask(listOf(item)))
        check(result.ok) {
            val detail = result.items.singleOrNull()?.error ?: result.error
            appString(R.string.jna_download_failed, release.version) +
                detail?.let { "\n$it" }.orEmpty()
        }

        currentCoroutineContext().ensureActive()
        val staged = Files.createTempFile(directory, ".jnidispatch-", ".so")
        try {
            val path = library.path
            ZipFile(aar.toFile()).use { zip ->
                val entry = checkNotNull(zip.getEntry("jni/$path")) { appString(R.string.jna_missing_aar_entry, "jni/$path") }
                require(!entry.isDirectory && entry.size == release.library.size) {
                    appString(R.string.jna_bad_elf_size)
                }
                zip.getInputStream(entry).use { input ->
                    Files.newOutputStream(staged).use { input.copyTo(it) }
                }
                check(Files.size(staged) == entry.size && HashAlgorithm.SHA256.matches(staged.toFile(), release.library.sha256)) {
                    appString(R.string.jna_bad_elf_checksum)
                }
            }
            currentCoroutineContext().ensureActive()
            return storage.installMissingJna(version, library, release.minAndroidApi, staged)
        } finally {
            Files.deleteIfExists(staged)
        }
    }
}
