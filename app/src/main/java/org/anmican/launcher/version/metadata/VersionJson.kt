/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString

/**
 * 启动器关心的标准版本字段只读视图。
 *
 * 完整文档始终以原始 [JsonObject] 保存与合并；本类只做单向反序列化，不负责往返写回，
 * 未知字段与加载器私有扩展字段由各自读取方直接从原始 [JsonObject] 解析。
 */
@Serializable
data class VersionJson(
    val id: String? = null,
    val type: String? = null,
    val mainClass: String? = null,
    val assetIndex: AssetIndexRef? = null,
    val downloads: Downloads? = null,
    val libraries: List<Library>? = null,
    val arguments: Arguments? = null,
    val logging: Logging? = null,
    val javaVersion: JavaVersion? = null,
    val inheritsFrom: String? = null,
) {
    /** Metadata ID identifies a configuration, not its directory or necessarily a game release. */
    val minecraftVersion: String? get() = inheritsFrom ?: id

    /** Mojang may reuse an index ID for different contents. */
    fun assetIndexName(): String? = assetIndex?.sha1?.let {
        if (!(Regex("[0-9a-fA-F]{40}").matches(it)))
            throw InvalidInput(R.string.invalid_asset_index_sha1)
        it.lowercase()
    }

    /** The serializer normalizes both string and conditional argument forms. */
    fun resolveArguments(
        raw: List<VersionArgument>?,
        profile: VersionRuleContext,
        notes: MutableList<String>,
    ): List<String> = raw.orEmpty()
        .filter { RuleEngine.applicability(it.rules, profile, notes) != RuleApplicability.EXCLUDED }
        .flatMap { it.values }

    fun resolveJvmArguments(profile: VersionRuleContext, notes: MutableList<String>): List<String> =
        resolveArguments(arguments?.defaultUserJvm, profile, notes) +
                resolveArguments(arguments?.jvm, profile, notes)

    internal fun resolveLibraries(
        context: VersionRuleContext,
        notes: MutableList<String>? = null,
    ): ResolvedLibraries {
        val common = mutableListOf<ResolvedLibrary>()
        val linux = mutableListOf<ResolvedLibrary>()
        val lwjgl = linkedMapOf<String, MavenLibrary>()
        var jna: MavenLibrary? = null
        libraries.orEmpty().forEachIndexed { index, library ->
            val name = library.name ?: return@forEachIndexed
            val rule = RuleEngine.applicability(library.rules, context, notes)
            if (rule == RuleApplicability.EXCLUDED) {
                notes?.add(appString(R.string.skip_excluded_by_profile_rules, name))
                return@forEachIndexed
            }
            val coordinate = MavenLibrary.parse(name)
            val classifier = coordinate.classifier
            if (classifier != null && context.osName == "linux" &&
                (classifier.startsWith("natives-", ignoreCase = true) ||
                    (rule == RuleApplicability.LINUX && linuxNativeClassifier.matches(classifier)))
            ) {
                // SDL is supplied by the launcher, jemalloc is replaced by the system allocator.
                // Other desktop natives (including jtracy and Netty transports) stay off the classpath.
                if (coordinate.group == "org.lwjgl" && classifier.startsWith("natives-linux") &&
                    coordinate.artifact != "lwjgl-sdl" && coordinate.artifact != "lwjgl-jemalloc"
                ) {
                    val previous = lwjgl.put(coordinate.key, coordinate)
                    coordinate.checkVersion(previous)
                }
                notes?.add(appString(R.string.native_skip_desktop_library, name))
                return@forEachIndexed
            }
            if (coordinate.key == NativeRequirements.JNA && classifier == null && coordinate.extension == "jar") {
                coordinate.checkVersion(jna)
                jna = coordinate
            }
            val target = if (rule == RuleApplicability.LINUX) linux else common
            target += ResolvedLibrary(index, library)
        }
        return ResolvedLibraries(common, linux, NativeRequirements(jna, lwjgl.values.toList()))
    }

    internal val nativeRequirements by lazy {
        resolveLibraries(VersionRuleContext.ANDROID_ARM64_GAME).natives
    }

    /** Local JSON may be incomplete; it must pass this check before install or launch. */
    fun validate() {
        if (id.isNullOrBlank() || type == null || mainClass.isNullOrBlank())
            throw InvalidInput(R.string.version_details_missing)
        if (downloads?.client?.url == null || downloads.client.sha1 == null)
            throw InvalidInput(R.string.client_download_information_missing)
        if (assetIndex?.id == null || assetIndex.url == null || assetIndex.sha1 == null)
            throw InvalidInput(R.string.asset_index_information_missing)
        if (arguments == null || libraries == null)
            throw InvalidInput(R.string.missing_arguments_or_dependencies)
    }

    companion object {
        fun parseRaw(text: String): JsonObject = MinecraftJson.parseToJsonElement(text).jsonObject

        fun parse(text: String): VersionJson = MinecraftJson.decodeFromString(serializer(), text)

        fun fromJsonObject(json: JsonObject): VersionJson =
            MinecraftJson.decodeFromJsonElement(serializer(), json)

        fun read(path: Path): VersionJson? = if (Files.isRegularFile(path)) {
            runCatching { parse(path.toFile().readText()) }.getOrNull()
        } else null
    }

    @Serializable
    data class AssetIndexRef(
        val id: String? = null,
        val sha1: String? = null,
        val size: Long? = null,
        val url: String? = null,
    )

    @Serializable
    data class Downloads(val client: DownloadRef? = null)

    @Serializable
    data class DownloadRef(
        val sha1: String? = null,
        val size: Long? = null,
        val url: String? = null,
    )

    @Serializable
    data class JavaVersion(val majorVersion: Int? = null)

    @Serializable
    data class Library(
        val name: String? = null,
        val downloads: LibraryDownloads? = null,
        val rules: List<Rule>? = null,
        val url: String? = null,
        val sha1: String? = null,
        val size: Long? = null,
    ) {
        internal fun artifactPath(): String = downloads?.artifact?.let {
            it.path ?: throw InvalidInput(R.string.dependency_missing_artifact_path, name)
        } ?: MavenLibrary.parse((name ?: throw InvalidState(R.string.missing_maven_coordinates))).path

        /** Mojang artifact or Maven repository metadata; hashes may be resolved during preparation. */
        fun artifact(): Artifact {
            downloads?.artifact?.let {
                if (it.path == null || it.url == null || it.sha1 == null)
                    throw InvalidInput(R.string.dependency_missing_artifact_download_information, name)
                return it
            }
            val path = artifactPath()
            val repository = (url ?: "https://libraries.minecraft.net/").toHttpUrl()
            val jar = repository.newBuilder().addPathSegments(path).build()
            if (!jar.isHttps || jar.username.isNotEmpty() || jar.password.isNotEmpty())
                throw InvalidInput(R.string.invalid_download_url_for, name)
            return Artifact(path, sha1, size, jar.toString())
        }
    }

    /** 26.x 的依赖库只有 `artifact`：natives 是名字里带 `:natives-<os>` 的独立 artifact。 */
    @Serializable
    data class LibraryDownloads(val artifact: Artifact? = null)

    @Serializable
    data class Artifact(
        val path: String? = null,
        val sha1: String? = null,
        val size: Long? = null,
        val url: String? = null,
    )

    /** 参数为字符串或带规则的对象；由本文件统一展开。 */
    @Serializable
    data class Arguments(
        val game: List<VersionArgument>? = null,
        val jvm: List<VersionArgument>? = null,
        @SerialName("default-user-jvm") val defaultUserJvm: List<VersionArgument>? = null,
    )

    @Serializable
    data class Logging(val client: LoggingClient? = null)

    @Serializable
    data class LoggingClient(val file: DownloadRef? = null)
}


/** A JSON string or a conditional object, normalized without losing argument order. */
@Serializable(with = VersionArgumentSerializer::class)
data class VersionArgument(
    val values: List<String>,
    val rules: List<Rule>? = null,
)

object VersionArgumentSerializer : KSerializer<VersionArgument> {
    override val descriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): VersionArgument {
        val input = decoder as? JsonDecoder ?: throw SerializationException(appString(R.string.expected_json_arguments))
        fun string(value: JsonElement): String =
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw SerializationException(appString(R.string.argument_value_must_be_a_string))
        return when (val element = input.decodeJsonElement()) {
            is JsonPrimitive -> VersionArgument(listOf(string(element)))
            is JsonObject -> {
                val value = element["value"] ?: throw SerializationException(appString(R.string.argument_object_missing_value))
                val values = if (value is JsonArray) value.map(::string) else listOf(string(value))
                val rules = element["rules"]?.let {
                    input.json.decodeFromJsonElement(ListSerializer(Rule.serializer()), it)
                }
                VersionArgument(values, rules)
            }

            else -> throw SerializationException(appString(R.string.expected_a_string_or_object_argument))
        }
    }

    override fun serialize(encoder: Encoder, value: VersionArgument) {
        throw UnsupportedOperationException(appString(R.string.read_only_version_argument))
    }
}


/** Maven 坐标（`group:artifact:version[:classifier][@extension]`）及其仓库相对路径。 */
internal data class MavenLibrary(
    val group: String,
    val artifact: String,
    val version: String,
    val classifier: String?,
    val extension: String,
) {
    val key get() = "$group:$artifact"

    fun checkVersion(previous: MavenLibrary?) {
        check(previous == null || previous.version == version) {
            appString(R.string.library_version_conflict, key, previous?.version, version)
        }
    }

    val path: String
        get() {
            val suffix = classifier?.let { "-$it" }.orEmpty()
            return "${
                group.replace(
                    '.',
                    '/'
                )
            }/$artifact/$version/$artifact-$version$suffix.$extension"
        }

    companion object {
        private val segment = Regex("[A-Za-z0-9_+.-]+")
        private fun safe(value: String) = segment.matches(value) && value != "." && value != ".."

        fun parse(name: String): MavenLibrary {
            val descriptor = name.split('@', limit = 2)
            val coordinate = descriptor.first().split(':')
            val extension = descriptor.getOrElse(1) { "jar" }
            require(
                coordinate.size in 3..4 && coordinate.all(::safe) && safe(extension) &&
                        coordinate.first().split('.').all(::safe)
            ) { appString(R.string.invalid_maven_coordinates, name) }
            return MavenLibrary(
                coordinate[0],
                coordinate[1],
                coordinate[2],
                coordinate.getOrNull(3),
                extension
            )
        }
    }
}


private val linuxNativeClassifier = Regex("linux(?:[-_].*)?", RegexOption.IGNORE_CASE)

/** 保留统一的 kotlinx.serialization 配置，启用 ignoreUnknownKeys */
val MinecraftJson = Json {
    ignoreUnknownKeys = true
}
