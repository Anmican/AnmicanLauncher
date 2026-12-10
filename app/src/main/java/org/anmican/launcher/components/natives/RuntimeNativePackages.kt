/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.natives

import org.anmican.launcher.version.metadata.VersionRuleContext
import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.anmican.launcher.components.common.storage.ComponentDirectoryStorage
import org.anmican.launcher.download.HashAlgorithm
import org.anmican.launcher.version.metadata.MavenLibrary
import org.anmican.launcher.version.metadata.VersionJson
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipFile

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
                    "版本 JSON 对 $key 声明了多个版本：$previous、${library.version}"
                }
            }
        }
    }
}

internal class NativePackagesMissing(val requirements: List<String>) : IllegalStateException(
    "缺少适配的 Android 原生库。\n" +
        requirements.joinToString("\n") + "\n请到设置 → 游戏原生库，导入适配的 ZIP 后再启动。",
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
            "原生库 ZIP 格式、ABI 或 Android API 不兼容"
        }
        require(libraries.isNotEmpty()) { "原生库 ZIP 未包含任何库条目" }
        require(libraries.map { it.artifact }.distinct().size == libraries.size) {
            "原生库 ZIP 对同一坐标声明了重复条目"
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
            require(name.isNotBlank() && name.length <= 160) { "原生库名称无效" }
            val resolvedFilename = requireNotNull(filename) { "不支持的原生库坐标：$artifact" }
            require(expectedPath == "$ABI/$resolvedFilename") { "原生库路径与坐标不匹配：$expectedPath" }
            require(compatibleVersions.isNotEmpty() && compatibleVersions.all(VERSION::matches)) {
                "原生库 ZIP 声明的兼容版本无效"
            }
            require(size in 64..MAX_LIBRARY && SHA256.matches(sha256)) { "原生库文件大小或摘要无效：$artifact" }
            group?.let {
                require(it.name.isNotBlank() && it.name.length <= 80 && it.version.isNotBlank() && it.version.length <= 80) {
                    "原生库分组信息无效"
                }
            }
            replaces?.let {
                require(it.sha256.isNotEmpty() && it.sha256.all(SHA256::matches)) { "原生库淘汰列表不能为空或包含无效摘要" }
                require(it.reason.isNotBlank() && it.reason.length <= 500) { "原生库淘汰原因无效" }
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
        ) { "已安装的原生库与当前设备不兼容" }
        check(sha256 == expectedId) { "原生库记录标识不匹配，请重新导入" }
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
    data class InstalledLibrary(val id: String, val directory: Path, val record: InstalledLibraryRecord) {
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
        val requirements: Map<String, String>,
    ) {
        val all: List<InstalledLibrary> get() = libraries.values.distinctBy { it.id }
        val ids: List<String> get() = all.map { it.id }
        val directories: List<Path> get() = all.map { it.directory }.distinct()
        val jna: InstalledLibrary? get() = libraries[RuntimeNativeLibraries.JNA]
        val lwjglDirectories: List<Path>
            get() = libraries.filterKeys { it in RuntimeNativeLibraries.lwjgl }.values.map { it.directory }.distinct()

        fun libraryPath(artifact: String): Path = libraries.getValue(artifact).file
    }

    fun bundledArchives(assets: AssetManager): List<String> = bundledArchiveNames(assets.list(ASSETS_DIR))

    fun installBundled(assets: AssetManager, fileName: String): ImportResult {
        require(fileName in bundledArchives(assets)) { "未找到内置原生库：$fileName" }
        return assets.open("$ASSETS_DIR/$fileName").use(::importArchive)
    }

    fun installed(): List<InstalledLibrary> {
        if (!Files.isDirectory(root)) return emptyList()
        return Files.newDirectoryStream(root).use { paths ->
            paths.filter { NativePackageManifest.SHA256.matches(it.fileName.toString()) && Files.isDirectory(it, NOFOLLOW_LINKS) }
                .filterNot { Files.exists(it.resolve(".importing")) }
                .filter { Files.isRegularFile(it.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) }
                .mapNotNull { runCatching { read(it.fileName.toString()) }.getOrNull() }
                .sortedWith(compareByDescending<InstalledLibrary> { it.installedAt }.thenBy { it.id })
        }
    }

    fun importArchive(input: InputStream): ImportResult = synchronized(mutations) {
        try {
            installArchive(input)
        } finally {
            revision.update { it + 1 }
        }
    }

    private fun installArchive(input: InputStream): ImportResult {
        Files.createDirectories(root)
        val temp = Files.createTempFile(root, ".upload-", ".zip")
        val staging = Files.createTempDirectory(root, ".staging-")
        try {
            Files.newOutputStream(temp).use { output -> copyBounded(input, output, MAX_ARCHIVE) }
            val manifest = ZipFile(temp.toFile()).use { zip ->
                val decoded = inspectArchive(zip)
                // 全部条目校验通过后才写入正式存储目录，避免半成品残留。
                for (library in decoded.libraries) {
                    val entry = checkNotNull(zip.getEntry(library.path)) { "ZIP 中缺少 ${library.path}" }
                    require(entry.size == library.size) { "${library.path} 大小与清单不符" }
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
                val storage = directoryStorage(library.sha256)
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
                val recordBytes = json.encodeToString(InstalledLibraryRecord.serializer(), record).encodeToByteArray()
                if (Files.isRegularFile(storage.home.resolve(LIBRARY_RECORD), NOFOLLOW_LINKS) &&
                    !Files.exists(storage.home.resolve(".importing"))
                ) {
                    storage.acquireUse().use {
                        verifyBinary(storage.home.resolve(filename), library.sha256, library.size)
                        writeAtomic(storage.home.resolve(LIBRARY_RECORD), recordBytes)
                    }
                } else {
                    storage.create { home ->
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
                    val replacing = imported.firstOrNull { candidate.id in it.record.replaces?.sha256.orEmpty() }
                        ?: return@mapNotNull null
                    ReplacementSuggestion(
                        obsolete = candidate,
                        replacedBy = replacing,
                        reason = checkNotNull(replacing.record.replaces).reason,
                    )
                }
            return ImportResult(imported, replacements)
        } finally {
            Files.deleteIfExists(temp)
            ComponentDirectoryStorage.deleteTree(staging)
        }
    }

    fun remove(id: String) {
        synchronized(mutations) {
            directoryStorage(id).remove()
            revision.update { it + 1 }
        }
    }

    fun select(version: VersionJson, expectedIds: List<String>? = null): Selection {
        val candidates = expectedIds?.map(::read) ?: installed()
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
        return Selection(resolved, requirements)
    }

    fun acquireForLaunch(library: InstalledLibrary): AutoCloseable {
        val lease = directoryStorage(library.id).acquireUse()
        try {
            val loaded = read(library.id)
            verifyBinary(loaded.file, loaded.record.sha256, loaded.record.size)
            return lease
        } catch (error: Throwable) {
            runCatching { lease.close() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    private fun read(id: String): InstalledLibrary {
        val home = directoryStorage(id).home
        val path = home.resolve(LIBRARY_RECORD)
        check(!Files.exists(home.resolve(".importing")) && Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            "原生库组件已移除或尚未导入完成，请重新启动"
        }
        check(Files.size(path) in 1..MAX_MANIFEST) { "原生库记录大小无效" }
        val record = json.decodeFromString(InstalledLibraryRecord.serializer(), Files.readAllBytes(path).decodeToString())
        record.validate(id, deviceApi)
        return InstalledLibrary(id, home, record)
    }

    private fun directoryStorage(id: String): ComponentDirectoryStorage {
        require(NativePackageManifest.SHA256.matches(id)) { "原生库组件标识无效" }
        return ComponentDirectoryStorage(root.resolve(id))
    }

    fun inspectArchive(zip: ZipFile): NativePackageManifest {
        val manifestEntry = checkNotNull(zip.getEntry(MANIFEST)) { "ZIP 中缺少 $MANIFEST" }
        require(manifestEntry.size in 1..MAX_MANIFEST) { "ZIP 清单大小无效" }
        val raw = zip.getInputStream(manifestEntry).use { source ->
            ByteArrayOutputStream().also { copyBounded(source, it, MAX_MANIFEST) }.toByteArray()
        }
        return decodeManifest(raw)
    }

    private fun decodeManifest(raw: ByteArray): NativePackageManifest =
        json.decodeFromString(NativePackageManifest.serializer(), raw.decodeToString()).also { it.validate(deviceApi) }

    private fun verifyBinary(path: Path, expectedSha256: String, expectedSize: Long) {
        check(
            Files.isRegularFile(path, NOFOLLOW_LINKS) &&
                Files.size(path) == expectedSize &&
                HashAlgorithm.SHA256.matches(path.toFile(), expectedSha256),
        ) { "原生库中的 ${path.fileName} 校验失败，请重新导入" }
        Files.newInputStream(path).use { stream ->
            val header = ByteArray(20)
            DataInputStream(stream).readFully(header)
            check(
                header.take(6) == listOf<Byte>(0x7f, 0x45, 0x4c, 0x46, 2, 1) &&
                    header[16] == 3.toByte() && header[17] == 0.toByte() &&
                    header[18] == 0xb7.toByte() && header[19] == 0.toByte(),
            ) { "${path.fileName} 不是 ARM64 ELF 动态库" }
        }
    }

    private fun writeAtomic(target: Path, bytes: ByteArray) {
        val temporary = Files.createTempFile(target.parent, ".${target.fileName}-", ".tmp")
        try {
            Files.write(temporary, bytes)
            Files.move(temporary, target, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    companion object {
        private const val ASSETS_DIR = "natives"
        private const val MANIFEST = "manifest.json"
        private const val LIBRARY_RECORD = "library.json"
        const val MAX_ARCHIVE = 256L * 1024 * 1024
        private const val MAX_MANIFEST = 1024L * 1024
        private val json = Json { ignoreUnknownKeys = true }
        private val mutations = Any()
        private val revision = MutableStateFlow(0L)
        val changes = revision.asStateFlow()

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
                require(total <= maximum) { "原生库文件超过允许大小" }
                output.write(buffer, 0, count)
            }
        }
    }
}
