/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import android.content.Context
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.IMPORTING_MARKER
import org.anmican.launcher.components.createDirectoryAtomically
import org.anmican.launcher.components.deleteTree
import org.anmican.launcher.components.withStagingDirectory
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.utils.writeAtomically
import org.anmican.launcher.version.metadata.NativeRequirements

internal fun Context.runtimeNativePackages() = RuntimeNativePackages(
    root = filesDir.toPath().resolve("components/natives"),
    deviceApi = Build.VERSION.SDK_INT,
    bundledRoot = noBackupFilesDir.toPath().resolve("bundled/natives"),
)

internal class NativePackagesMissing(val requirements: List<String>) : IllegalStateException(
    appString(R.string.missing_native_libraries) +
        requirements.joinToString("\n") + appString(R.string.native_library_import_hint),
)

@Serializable
internal data class NativePackageManifest(
    val schemaVersion: Int,
    val abi: String,
    val minAndroidApi: Int,
    val libraries: List<Library>,
) {
    @Serializable
    data class Library(
        val name: String,
        val artifact: String,
        val path: String,
        val compatibleVersions: List<String>,
        val size: Long,
        val sha256: String,
        val group: Group? = null,
        val replaces: Replaces? = null,
    )

    @Serializable
    data class Group(val name: String, val version: String)

    @Serializable
    data class Replaces(val sha256: List<String>, val reason: String)

    fun validate(deviceApi: Int) {
        require(schemaVersion == SCHEMA_VERSION && abi == ABI && minAndroidApi in MIN_API..deviceApi) {
            appString(R.string.incompatible_native_zip)
        }
        if (libraries.isEmpty()) throw InvalidInput(R.string.no_libraries_in_zip)
        require(libraries.distinctBy { it.artifact }.size == libraries.size &&
            libraries.distinctBy { it.sha256 }.size == libraries.size &&
            libraries.distinctBy { it.path }.size == libraries.size) {
            appString(R.string.duplicate_library_coordinates_in_zip)
        }
        for (library in libraries) {
            validateLibraryFields(
                name = library.name,
                artifact = library.artifact,
                expectedPath = library.path,
                compatibleVersions = library.compatibleVersions,
                size = library.size,
                sha256 = library.sha256,
                group = library.group,
                replaces = library.replaces,
            )
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val ABI = "arm64-v8a"
        const val MIN_API = 21
        const val MAX_LIBRARY = 128L * 1024 * 1024
        private val ARTIFACT = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,149}:[A-Za-z0-9][A-Za-z0-9_.-]{0,149}")
        private val LIBRARY_PATH = Regex("$ABI/lib[A-Za-z0-9_+.-]{1,150}[.]so")
        val VERSION = Regex("[A-Za-z0-9][A-Za-z0-9_.+-]{0,99}")
        val SHA256 = Regex("[a-f0-9]{64}")

        fun validateLibraryFields(
            name: String,
            artifact: String,
            expectedPath: String,
            compatibleVersions: List<String>,
            size: Long,
            sha256: String,
            group: Group?,
            replaces: Replaces?,
        ) {
            if (name.isBlank() || name.length > 160)
                throw InvalidInput(R.string.invalid_native_library_name)
            if (!ARTIFACT.matches(artifact)) throw InvalidInput(R.string.unsupported_native_library_coordinates, artifact)
            if (!LIBRARY_PATH.matches(expectedPath))
                throw InvalidInput(R.string.library_path_does_not_match_coordinates, expectedPath)
            require(compatibleVersions.isNotEmpty() && compatibleVersions.all(VERSION::matches)) {
                appString(R.string.invalid_compatibility_version_in_zip)
            }
            if (size !in 64..MAX_LIBRARY || !SHA256.matches(sha256))
                throw InvalidInput(R.string.invalid_library_size_or_digest, artifact)
            group?.let {
                require(it.name.isNotBlank() && it.name.length <= 80 && it.version.isNotBlank() && it.version.length <= 80) {
                    appString(R.string.invalid_library_group)
                }
            }
            replaces?.let {
                if (it.sha256.isEmpty() || !it.sha256.all(SHA256::matches))
                    throw InvalidInput(R.string.invalid_retirement_list)
                if (it.reason.isBlank() || it.reason.length > 500)
                    throw InvalidInput(R.string.invalid_library_retirement_reason)
            }
        }
    }
}

@Serializable
internal data class InstalledLibraryRecord(
    val schemaVersion: Int,
    val abi: String,
    val minAndroidApi: Int,
    val name: String,
    val artifact: String,
    val filename: String,
    val compatibleVersions: List<String>,
    val size: Long,
    val sha256: String,
    val group: NativePackageManifest.Group? = null,
    val replaces: NativePackageManifest.Replaces? = null,
    val installedAt: Long,
) {
    fun validate(expectedId: String, deviceApi: Int) {
        check(
            schemaVersion == NativePackageManifest.SCHEMA_VERSION &&
                abi == NativePackageManifest.ABI &&
                minAndroidApi in NativePackageManifest.MIN_API..deviceApi,
        ) { appString(R.string.installed_libraries_incompatible_with_this_device) }
        if (sha256 != expectedId) throw InvalidState(R.string.library_record_id_mismatch_import_again)
        NativePackageManifest.validateLibraryFields(
            name = name,
            artifact = artifact,
            expectedPath = "$abi/$filename",
            compatibleVersions = compatibleVersions,
            size = size,
            sha256 = sha256,
            group = group,
            replaces = replaces,
        )
    }
}

internal class RuntimeNativePackages(
    private val root: Path,
    private val deviceApi: Int,
    private val bundledRoot: Path? = null,
) {
    data class InstalledLibrary(
        val id: String,
        val directory: Path,
        val record: InstalledLibraryRecord,
        val bundled: Boolean = false,
    ) {
        val file: Path get() = directory.resolve(record.filename)
        val installedAt: Long get() = record.installedAt
    }

    data class ReplacementSuggestion(
        val obsolete: InstalledLibrary,
        val replacedBy: InstalledLibrary,
        val reason: String,
    )

    data class ImportResult(
        val imported: List<InstalledLibrary>,
        val replacements: List<ReplacementSuggestion>,
    )

    data class Selection(
        val libraries: Map<String, InstalledLibrary>,
    ) {
        val all: List<InstalledLibrary> get() = libraries.values.distinctBy { it.id }
        val ids: List<String> get() = all.map { it.id }
        val directories: List<Path> get() = all.map { it.directory }.distinct()
        val jna: InstalledLibrary? get() = libraries[NativeRequirements.JNA]
        val lwjglDirectories: List<Path>
            get() = libraries.filterKeys { it.startsWith("org.lwjgl:") }.values.map { it.directory }
                .distinct()

        fun libraryPath(artifact: String): Path = libraries.getValue(artifact).file
    }

    fun installed(): List<InstalledLibrary> = synchronized(mutations) {
        val user = recordsIn(root, bundled = false)
        val userIds = user.mapTo(mutableSetOf()) { it.id }
        val bundled = bundledSubdirs()
            .flatMap { recordsIn(it, bundled = true) }
            .filterNot { it.id in userIds }
            .distinctBy { it.id }
        (user + bundled).sortedWith(compareByDescending<InstalledLibrary> { it.installedAt }.thenBy { it.id })
    }

    private fun records(): List<InstalledLibrary> = recordsIn(root, bundled = false)

    private fun recordsIn(directory: Path, bundled: Boolean): List<InstalledLibrary> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.newDirectoryStream(directory).use { paths ->
            paths.filter {
                NativePackageManifest.SHA256.matches(it.fileName.toString()) && Files.isDirectory(
                    it,
                    NOFOLLOW_LINKS,
                )
            }
                .filterNot { Files.exists(it.resolve(IMPORTING_MARKER)) }
                .filter { Files.isRegularFile(it.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) }
                .mapNotNull { runCatching { readFrom(directory, it.fileName.toString(), bundled) }.getOrNull() }
                .sortedWith(compareByDescending<InstalledLibrary> { it.installedAt }.thenBy { it.id })
        }
    }

    private fun bundledSubdirs(): List<Path> {
        val base = bundledRoot ?: return emptyList()
        if (!Files.isDirectory(base, NOFOLLOW_LINKS)) return emptyList()
        return Files.newDirectoryStream(base).use { paths ->
            paths.filter {
                val name = it.fileName.toString()
                !name.startsWith(".") && Files.isDirectory(it, NOFOLLOW_LINKS)
            }.sortedBy { it.fileName.toString() }
        }
    }

    fun isBundledHealthy(subdir: Path): Boolean {
        return recordsIn(subdir, bundled = true).isNotEmpty()
    }

    fun importArchive(input: InputStream): ImportResult = synchronized(mutations) {
        installArchive(input)
    }

    private fun installArchive(input: InputStream): ImportResult =
        withStagingDirectory(root) { staging ->
            val temp = staging.resolve("upload.zip")
            Files.newOutputStream(temp).use { output -> copyBounded(input, output, MAX_ARCHIVE) }
            val manifest = ZipFile(temp.toFile()).use { zip ->
                val decoded = inspectArchive(zip)
                // 全部条目校验通过后才写入正式存储目录，避免半成品残留。
                for (library in decoded.libraries) {
                    val entry = zip.getEntry(library.path) ?: throw InvalidState(R.string.zip_missing, library.path)
                    if (entry.size != library.size)
                        throw InvalidInput(R.string.size_differs_from_manifest, library.path)
                    val staged = staging.resolve(library.sha256)
                    zip.getInputStream(entry).use { source ->
                        Files.newOutputStream(staged).use { copyBounded(source, it, library.size) }
                    }
                    verifyBinary(staged, library.sha256, library.size)
                }
                decoded
            }

            val existing = records()
            var nextTimestamp = maxOf(
                System.currentTimeMillis(),
                (existing.maxOfOrNull { it.installedAt } ?: 0L) + 1L,
            )
            val imported = manifest.libraries.map { library ->
                val record = libraryRecord(library, manifest.minAndroidApi, nextTimestamp++)
                installLibrary(record, staging.resolve(library.sha256))
            }

            val importedIds = imported.mapTo(mutableSetOf()) { it.id }
            val replacements = existing
                .filter { it.id !in importedIds }
                .mapNotNull { candidate ->
                    val replacing =
                        imported.firstOrNull { candidate.id in it.record.replaces?.sha256.orEmpty() }
                            ?: return@mapNotNull null
                    ReplacementSuggestion(
                        obsolete = candidate,
                        replacedBy = replacing,
                        reason = checkNotNull(replacing.record.replaces).reason,
                    )
                }
            ImportResult(imported, replacements)
        }

    fun installMissingJna(
        requiredVersion: String,
        library: NativePackageManifest.Library,
        minAndroidApi: Int,
        staged: Path,
    ): InstalledLibrary = synchronized(mutations) {
        val candidates = installed()
        require(library.artifact == NativeRequirements.JNA && requiredVersion in library.compatibleVersions)
        val manifest = NativePackageManifest(
            NativePackageManifest.SCHEMA_VERSION,
            NativePackageManifest.ABI,
            minAndroidApi,
            listOf(library),
        )
        manifest.validate(deviceApi)
        val existing = candidates.firstOrNull { it.id == library.sha256 }
        val previous = existing?.record
        if (existing != null && existing.record.artifact == library.artifact &&
            existing.record.compatibleVersions.containsAll(library.compatibleVersions)
        ) {
            verifyBinary(existing.file, library.sha256, library.size)
            return@synchronized existing
        }
        val timestamp = maxOf(System.currentTimeMillis(), (candidates.maxOfOrNull { it.installedAt } ?: 0L) + 1L)
        val record = if (previous == null) {
            libraryRecord(library, manifest.minAndroidApi, timestamp)
        } else {
            check(previous.artifact == library.artifact)
            previous.copy(compatibleVersions = (previous.compatibleVersions + library.compatibleVersions).distinct())
        }
        installLibrary(record, staged)
    }

    private fun libraryRecord(
        library: NativePackageManifest.Library,
        minAndroidApi: Int,
        installedAt: Long,
    ): InstalledLibraryRecord = InstalledLibraryRecord(
        schemaVersion = NativePackageManifest.SCHEMA_VERSION,
        abi = NativePackageManifest.ABI,
        minAndroidApi = minAndroidApi,
        name = library.name,
        artifact = library.artifact,
        filename = library.path.substringAfterLast('/'),
        compatibleVersions = library.compatibleVersions,
        size = library.size,
        sha256 = library.sha256,
        group = library.group,
        replaces = library.replaces,
        installedAt = installedAt,
    )

    private fun installLibrary(record: InstalledLibraryRecord, staged: Path): InstalledLibrary {
        val filename = record.filename
        val path = libraryPath(root, record.sha256)
        val recordBytes = json.encodeToString(InstalledLibraryRecord.serializer(), record).encodeToByteArray()
        if (Files.isRegularFile(path.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
            !Files.exists(path.resolve(IMPORTING_MARKER))
        ) {
            val existing = readFrom(root, record.sha256, bundled = false).record
            require(existing.artifact == record.artifact && existing.filename == filename) {
                appString(R.string.library_path_does_not_match_coordinates, filename)
            }
            verifyBinary(path.resolve(filename), record.sha256, record.size)
            path.resolve(LIBRARY_RECORD).writeAtomically(recordBytes)
        } else {
            createDirectoryAtomically(path) { home ->
                val destination = home.resolve(filename)
                Files.move(staged, destination)
                verifyBinary(destination, record.sha256, record.size)
                Files.write(home.resolve(LIBRARY_RECORD), recordBytes)
            }
        }
        return readFrom(root, record.sha256, bundled = false)
    }

    fun remove(id: String) {
        synchronized(mutations) {
            deleteTree(libraryPath(root, id))
        }
    }

    fun select(requirements: NativeRequirements, candidates: List<InstalledLibrary> = installed()): Selection {
        val result = resolve(requirements, candidates)
        if (result.missing.isNotEmpty()) throw NativePackagesMissing(result.missing)
        return Selection(result.libraries)
    }

    /** Reopen exactly the libraries chosen by the launcher, in classpath order. */
    fun loadSelected(ids: List<String>): Selection {
        val libraries = ids.map(::readAny).associateBy { it.record.artifact }
        check(libraries.size == ids.size) { appString(R.string.duplicate_native_coordinates) }
        return Selection(libraries)
    }

    fun verifyForLaunch(library: InstalledLibrary) {
        verifyBinary(library.file, library.record.sha256, library.record.size)
    }

    private fun readAny(id: String): InstalledLibrary {
        val userPath = libraryPath(root, id)
        if (Files.isRegularFile(userPath.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
            !Files.exists(userPath.resolve(IMPORTING_MARKER))
        ) {
            return readFrom(root, id, bundled = false)
        }
        for (subdir in bundledSubdirs()) {
            val bundledPath = libraryPath(subdir, id)
            if (Files.isRegularFile(bundledPath.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
                !Files.exists(bundledPath.resolve(IMPORTING_MARKER))
            ) {
                return readFrom(subdir, id, bundled = true)
            }
        }
        return readFrom(root, id, bundled = false)
    }

    private fun readFrom(base: Path, id: String, bundled: Boolean): InstalledLibrary {
        val home = libraryPath(base, id)
        val path = home.resolve(LIBRARY_RECORD)
        check(!Files.exists(home.resolve(IMPORTING_MARKER)) && Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            appString(R.string.native_libraries_removed_or_import_incomplete)
        }
        if (Files.size(path) !in 1..MAX_MANIFEST)
            throw InvalidState(R.string.invalid_library_record_size)
        val record = json.decodeFromString(InstalledLibraryRecord.serializer(), Files.readAllBytes(path).decodeToString())
        record.validate(id, deviceApi)
        return InstalledLibrary(id, home, record, bundled = bundled)
    }

    private fun libraryPath(base: Path, id: String): Path {
        if (!NativePackageManifest.SHA256.matches(id))
            throw InvalidInput(R.string.invalid_library_component_id)
        return base.resolve(id)
    }

    fun inspectArchive(zip: ZipFile): NativePackageManifest {
        val manifestEntry = zip.getEntry(MANIFEST) ?: throw InvalidState(R.string.zip_missing_manifest, MANIFEST)
        if (manifestEntry.size !in 1..MAX_MANIFEST)
            throw InvalidInput(R.string.invalid_zip_manifest_size)
        val raw = zip.getInputStream(manifestEntry).use { source ->
            ByteArrayOutputStream().also { copyBounded(source, it, MAX_MANIFEST) }.toByteArray()
        }
        return decodeManifest(raw)
    }

    private fun decodeManifest(raw: ByteArray): NativePackageManifest =
        json.decodeFromString(NativePackageManifest.serializer(), raw.decodeToString())
            .also { it.validate(deviceApi) }

    private fun verifyBinary(path: Path, expectedSha256: String, expectedSize: Long) {
        check(
            Files.isRegularFile(path, NOFOLLOW_LINKS) &&
                Files.size(path) == expectedSize &&
                HashAlgorithm.SHA256.matches(path.toFile(), expectedSha256),
        ) { appString(R.string.library_verification_failed, path.fileName) }
        Files.newInputStream(path).use { stream ->
            val header = ByteArray(20)
            DataInputStream(stream).readFully(header)
            check(
                header.take(6) == listOf<Byte>(0x7f, 0x45, 0x4c, 0x46, 2, 1) &&
                    header[16] == 3.toByte() && header[17] == 0.toByte() &&
                    header[18] == 0xb7.toByte() && header[19] == 0.toByte(),
            ) { appString(R.string.invalid_arm64_shared_library, path.fileName) }
        }
    }

    companion object {
        private const val MANIFEST = "manifest.json"
        private const val LIBRARY_RECORD = "library.json"
        const val MAX_ARCHIVE = 256L * 1024 * 1024
        private const val MAX_MANIFEST = 1024L * 1024
        private data class Resolution(
            val libraries: Map<String, InstalledLibrary>,
            val missing: List<String>,
        )

        private fun resolve(requirements: NativeRequirements, installed: List<InstalledLibrary>): Resolution {
            val libraries = linkedMapOf<String, InstalledLibrary>()
            val missing = mutableListOf<String>()
            for (dependency in requirements.all) {
                val match = installed.firstOrNull {
                    it.record.artifact == dependency.key && dependency.version in it.record.compatibleVersions
                }
                if (match == null) missing += "${dependency.key}:${dependency.version}"
                else libraries[dependency.key] = match
            }
            return Resolution(libraries, missing)
        }

        internal fun launchReadiness(
            busy: Boolean,
            installed: List<InstalledLibrary>?,
            requirements: NativeRequirements?,
            loadingRequirements: Boolean = false,
            requirementsError: String? = null,
        ): ComponentReadiness = when {
            busy -> ComponentReadiness.Busy(appString(R.string.blocker_natives_busy))
            installed == null || loadingRequirements ->
                ComponentReadiness.Busy(appString(R.string.blocker_natives_checking))
            requirementsError != null -> ComponentReadiness.Unavailable(
                summary = appString(R.string.blocker_instance_config_error),
                detail = requirementsError,
                isError = true,
            )
            requirements != null -> {
                val missing = resolve(requirements, installed).missing
                if (missing.isNotEmpty()) {
                    ComponentReadiness.Unavailable(
                        summary = appString(R.string.missing_native_libraries_count, missing.size),
                        detail = missing.joinToString("\n"),
                    )
                } else {
                    ComponentReadiness.Ready(appString(R.string.ready))
                }
            }
            else -> ComponentReadiness.Ready(appString(R.string.ready))
        }

        private val json = Json { ignoreUnknownKeys = true }
        private val mutations = Any()

        private fun copyBounded(input: InputStream, output: OutputStream, maximum: Long) {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return
                total += count
                if (total > maximum) throw InvalidInput(R.string.library_exceeds_size_limit)
                output.write(buffer, 0, count)
            }
        }
    }
}
