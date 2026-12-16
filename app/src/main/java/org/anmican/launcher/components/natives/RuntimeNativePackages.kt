/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
import org.anmican.launcher.version.metadata.MavenLibrary
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext

internal fun Context.runtimeNativePackages() = RuntimeNativePackages(
    noBackupFilesDir.toPath().resolve("game-native-packages"), Build.VERSION.SDK_INT,
)

/** Android implementations shipped by runtime packs. Paths and JVM property names are launcher-owned. */
internal object RuntimeNativeLibraries {
    private const val LWJGL = "org.lwjgl:"
    const val JNA = "net.java.dev.jna:jna"
    val lwjgl = mapOf(
        "${LWJGL}lwjgl" to "liblwjgl.so",
        "${LWJGL}lwjgl-opengl" to "liblwjgl_opengl.so",
        "${LWJGL}lwjgl-stb" to "liblwjgl_stb.so",
        "${LWJGL}lwjgl-vma" to "liblwjgl_vma.so",
        "${LWJGL}lwjgl-freetype" to "libfreetype.so",
        "${LWJGL}lwjgl-openal" to "libopenal.so",
        "${LWJGL}lwjgl-shaderc" to "libshaderc.so",
        "${LWJGL}lwjgl-spvc" to "libspirv-cross-c-shared.so",
    )
    val filenames = lwjgl + (JNA to "libjnidispatch.so")
    val lwjglProperties = mapOf(
        "${LWJGL}lwjgl-freetype" to "freetype",
        "${LWJGL}lwjgl-openal" to "openal",
        "${LWJGL}lwjgl-shaderc" to "shaderc",
        "${LWJGL}lwjgl-spvc" to "spvc",
    )

    fun requirements(version: VersionJson): Map<String, String> {
        val groups = version.resolveLibraries(VersionRuleContext.ANDROID_ARM64_GAME)
        val coordinates = (groups.common + groups.linux).map { (_, library) ->
            MavenLibrary.parse(checkNotNull(library.name))
        }.filter { it.classifier == null && it.extension == "jar" }
        return buildMap {
            for (library in coordinates) {
                val key = "${library.group}:${library.artifact}"
                if (key !in filenames) continue
                val previous = put(key, library.version)
                check(previous == null || previous == library.version) {
                    appString(R.string.library_version_conflict, key, previous, library.version)
                }
            }
        }
    }
}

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
        require(libraries.map { it.artifact }.distinct().size == libraries.size) {
            appString(R.string.duplicate_library_coordinates_in_zip)
        }
        for (library in libraries) {
            validateLibraryFields(
                name = library.name,
                artifact = library.artifact,
                filename = RuntimeNativeLibraries.filenames[library.artifact],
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
        val VERSION = Regex("[A-Za-z0-9][A-Za-z0-9_.+-]{0,99}")
        val SHA256 = Regex("[a-f0-9]{64}")

        fun validateLibraryFields(
            name: String,
            artifact: String,
            filename: String?,
            expectedPath: String,
            compatibleVersions: List<String>,
            size: Long,
            sha256: String,
            group: Group?,
            replaces: Replaces?,
        ) {
            if (name.isBlank() || name.length > 160)
                throw InvalidInput(R.string.invalid_native_library_name)
            val resolvedFilename = filename ?: throw InvalidInput(R.string.unsupported_native_library_coordinates, artifact)
            if (expectedPath != "$ABI/$resolvedFilename")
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
            filename = RuntimeNativeLibraries.filenames[artifact]?.takeIf { it == filename },
            expectedPath = "$abi/$filename",
            compatibleVersions = compatibleVersions,
            size = size,
            sha256 = sha256,
            group = group,
            replaces = replaces,
        )
    }
}

internal class RuntimeNativePackages(private val root: Path, private val deviceApi: Int) {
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
        val jna: InstalledLibrary? get() = libraries[RuntimeNativeLibraries.JNA]
        val lwjglDirectories: List<Path>
            get() = libraries.filterKeys { it in RuntimeNativeLibraries.lwjgl }.values.map { it.directory }
                .distinct()

        fun libraryPath(artifact: String): Path = libraries.getValue(artifact).file
    }

    fun bundledArchives(assets: AssetManager): List<String> =
        bundledArchiveNames(assets.list(ASSETS_DIR))

    fun installBundled(assets: AssetManager, fileName: String): ImportResult {
        if (fileName !in bundledArchives(assets))
            throw InvalidInput(R.string.bundled_library_missing, fileName)
        return assets.open("$ASSETS_DIR/$fileName").use(::importArchive)
    }

    fun installed(): List<InstalledLibrary> {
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

    fun importArchive(input: InputStream): ImportResult = runMutation {
        try {
            installArchive(input)
        } finally {
            revision.update { it + 1 }
        }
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

            var nextTimestamp = maxOf(
                System.currentTimeMillis(),
                (installed().maxOfOrNull { it.installedAt } ?: 0L) + 1L,
            )
            val imported = manifest.libraries.map { library ->
                val filename = RuntimeNativeLibraries.filenames.getValue(library.artifact)
                val storage = storage(library.sha256)
                val staged = staging.resolve(library.sha256)
                val record = InstalledLibraryRecord(
                    schemaVersion = manifest.schemaVersion,
                    abi = manifest.abi,
                    minAndroidApi = manifest.minAndroidApi,
                    name = library.name,
                    artifact = library.artifact,
                    filename = filename,
                    compatibleVersions = library.compatibleVersions,
                    size = library.size,
                    sha256 = library.sha256,
                    group = library.group,
                    replaces = library.replaces,
                    installedAt = nextTimestamp++,
                )
                val recordBytes = json.encodeToString(InstalledLibraryRecord.serializer(), record)
                    .encodeToByteArray()
                if (Files.isRegularFile(storage.path.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
                    !Files.exists(storage.path.resolve(".importing"))
                ) {
                    storage.acquireUse().use {
                        verifyBinary(storage.path.resolve(filename), library.sha256, library.size)
                        storage.path.resolve(LIBRARY_RECORD).writeAtomically(recordBytes)
                    }
                } else {
                    storage.createDirectory { home ->
                        val destination = home.resolve(filename)
                        Files.move(staged, destination)
                        verifyBinary(destination, library.sha256, library.size)
                        Files.write(home.resolve(LIBRARY_RECORD), recordBytes)
                    }
                }
                read(library.sha256)
            }

            val importedIds = imported.mapTo(mutableSetOf()) { it.id }
            val replacements = installed()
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

    fun remove(id: String) {
        runMutation {
            storage(id).remove()
            revision.update { it + 1 }
        }
    }

    fun select(version: VersionJson): Selection {
        val candidates = installed()
        val requirements = RuntimeNativeLibraries.requirements(version)
        val resolved = linkedMapOf<String, InstalledLibrary>()
        val missing = mutableListOf<String>()
        for ((artifact, requiredVersion) in requirements) {
            val match = candidates.firstOrNull {
                it.record.artifact == artifact && requiredVersion in it.record.compatibleVersions
            }
            if (match != null) resolved[artifact] = match
            else missing += "$artifact:$requiredVersion"
        }
        if (missing.isNotEmpty()) throw NativePackagesMissing(missing)
        return Selection(resolved)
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
        private const val ASSETS_DIR = "natives"
        private const val MANIFEST = "manifest.json"
        private const val LIBRARY_RECORD = "library.json"
        const val MAX_ARCHIVE = 256L * 1024 * 1024
        private const val MAX_MANIFEST = 1024L * 1024
        fun findMissing(
            requirements: Map<String, String>,
            installed: List<InstalledLibrary>,
        ): List<String> = buildList {
            for ((artifact, requiredVersion) in requirements) {
                val matched = installed.any {
                    it.record.artifact == artifact && requiredVersion in it.record.compatibleVersions
                }
                if (!matched) add("$artifact:$requiredVersion")
            }
        }

        internal fun launchReadiness(
            busy: Boolean,
            installed: List<InstalledLibrary>?,
            requirements: Map<String, String>?,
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
                val missing = findMissing(requirements, installed)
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
        private val busyLock = Any()
        private var activeMutations = 0
        private val mutableBusy = MutableStateFlow(false)
        val busy = mutableBusy.asStateFlow()
        private val revision = MutableStateFlow(0L)
        val changes = revision.asStateFlow()

        /** 串行化进程内的原生库写入/删除，并用计数维护 `busy` 状态供 `launchGate` 感知（避免排队切换时状态闪烁）。 */
        private inline fun <T> runMutation(action: () -> T): T {
            synchronized(busyLock) {
                activeMutations++
                mutableBusy.value = true
            }
            return try {
                synchronized(mutations) { action() }
            } finally {
                synchronized(busyLock) {
                    activeMutations--
                    if (activeMutations == 0) mutableBusy.value = false
                }
            }
        }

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
