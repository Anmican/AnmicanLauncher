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
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.launcher.components.common.storage.withStagingDirectory
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.utils.writeAtomically
import org.anmican.launcher.version.metadata.NativeRequirements

internal fun Context.runtimeNativePackages() = RuntimeNativePackages(
    noBackupFilesDir.toPath().resolve("game-native-packages"), Build.VERSION.SDK_INT,
    { RuntimeNativePackages.bundledArchiveNames(assets.list("natives")) },
    { assets.open("natives/$it") },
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
    private val archives: () -> List<String> = { emptyList() },
    private val openArchive: (String) -> InputStream = { error(it) },
) {
    data class InstalledLibrary(
        val id: String,
        val directory: Path,
        val record: InstalledLibraryRecord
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

    val bundledNames by lazy(archives)

    fun openBundled(name: String): InputStream {
        require(name in bundledNames) { appString(R.string.cannot_open_zip) }
        return openArchive(name)
    }

    fun installed(): List<InstalledLibrary> = synchronized(mutations) { records() }

    private fun records(): List<InstalledLibrary> {
        if (!Files.isDirectory(root)) return emptyList()
        return Files.newDirectoryStream(root).use { paths ->
            paths.filter {
                NativePackageManifest.SHA256.matches(it.fileName.toString()) && Files.isDirectory(
                    it,
                    NOFOLLOW_LINKS
                )
            }
                .filterNot { Files.exists(it.resolve(".importing")) }
                .filter { Files.isRegularFile(it.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) }
                .mapNotNull { runCatching { read(it.fileName.toString()) }.getOrNull() }
                .sortedWith(compareByDescending<InstalledLibrary> { it.installedAt }.thenBy { it.id })
        }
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
        val storage = storage(record.sha256)
        val recordBytes = json.encodeToString(InstalledLibraryRecord.serializer(), record).encodeToByteArray()
        if (Files.isRegularFile(storage.path.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
            !Files.exists(storage.path.resolve(".importing"))
        ) {
            storage.acquireUse().use {
                val existing = read(record.sha256).record
                require(existing.artifact == record.artifact && existing.filename == filename) {
                    appString(R.string.library_path_does_not_match_coordinates, filename)
                }
                verifyBinary(storage.path.resolve(filename), record.sha256, record.size)
                storage.path.resolve(LIBRARY_RECORD).writeAtomically(recordBytes)
            }
        } else {
            storage.createDirectory { home ->
                val destination = home.resolve(filename)
                Files.move(staged, destination)
                verifyBinary(destination, record.sha256, record.size)
                Files.write(home.resolve(LIBRARY_RECORD), recordBytes)
            }
        }
        return read(record.sha256)
    }

    fun remove(id: String) {
        synchronized(mutations) {
            storage(id).remove()
        }
    }

    fun select(requirements: NativeRequirements, candidates: List<InstalledLibrary> = installed()): Selection {
        val result = resolve(requirements, candidates)
        if (result.missing.isNotEmpty()) throw NativePackagesMissing(result.missing)
        return Selection(result.libraries)
    }

    /** Reopen exactly the libraries chosen by the launcher, in classpath order. */
    fun loadSelected(ids: List<String>): Selection {
        val libraries = ids.map(::read).associateBy { it.record.artifact }
        check(libraries.size == ids.size) { appString(R.string.duplicate_native_coordinates) }
        return Selection(libraries)
    }

    fun acquireForLaunch(library: InstalledLibrary): AutoCloseable {
        val lease = storage(library.id).acquireUse()
        try {
            verifyBinary(library.file, library.record.sha256, library.record.size)
            return lease
        } catch (error: Throwable) {
            runCatching { lease.close() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    private fun read(id: String): InstalledLibrary {
        val home = storage(id).path
        val path = home.resolve(LIBRARY_RECORD)
        check(!Files.exists(home.resolve(".importing")) && Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            appString(R.string.native_libraries_removed_or_import_incomplete)
        }
        if (Files.size(path) !in 1..MAX_MANIFEST)
            throw InvalidState(R.string.invalid_library_record_size)
        val record = json.decodeFromString(InstalledLibraryRecord.serializer(), Files.readAllBytes(path).decodeToString())
        record.validate(id, deviceApi)
        return InstalledLibrary(id, home, record)
    }

    private fun storage(id: String): ComponentStorage {
        if (!NativePackageManifest.SHA256.matches(id))
            throw InvalidInput(R.string.invalid_library_component_id)
        return ComponentStorage(root.resolve(id))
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

        internal fun bundledArchiveNames(entries: Array<String>?): List<String> =
            entries.orEmpty()
                .filter { name ->
                    name.isNotBlank() &&
                            name.lowercase().endsWith(".zip") &&
                            name.none { it in "/\\:" || it.isISOControl() }
                }
                .sorted()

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
