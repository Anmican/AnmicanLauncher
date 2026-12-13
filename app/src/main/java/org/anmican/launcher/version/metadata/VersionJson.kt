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
import org.anmican.launcher.Messages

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
        require(Regex("[0-9a-fA-F]{40}").matches(it)) { Messages.invalidAssetIndexSha1 }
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
        libraries.orEmpty().forEachIndexed { index, library ->
            val name = library.name ?: return@forEachIndexed
            when (RuleEngine.applicability(library.rules, context, notes)) {
                RuleApplicability.COMMON -> common += ResolvedLibrary(index, library)
                RuleApplicability.LINUX -> linux += ResolvedLibrary(index, library)
                RuleApplicability.EXCLUDED -> notes?.add(Messages.skipExcludedByProfileRules(name))
            }
        }
        return ResolvedLibraries(common, linux)
    }

    /** Local JSON may be incomplete; it must pass this check before install or launch. */
    fun validate() {
        require(id?.isNotBlank() == true && type != null && mainClass?.isNotBlank() == true) { Messages.versionDetailsMissing }
        require(downloads?.client?.url != null && downloads.client.sha1 != null) { Messages.clientDownloadInformationMissing }
        require(assetIndex?.id != null && assetIndex.url != null && assetIndex.sha1 != null) { Messages.assetIndexInformationMissing }
        require(arguments != null && libraries != null) { Messages.missingArgumentsOrDependencies }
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
            requireNotNull(it.path) { Messages.dependencyMissingArtifactPath(name) }
        } ?: MavenLibrary.parse(checkNotNull(name) { Messages.missingMavenCoordinates }).path

        /** Mojang artifact or Maven repository metadata; hashes may be resolved during preparation. */
        fun artifact(): Artifact {
            downloads?.artifact?.let {
                require(it.path != null && it.url != null && it.sha1 != null) { Messages.dependencyMissingArtifactDownloadInformation(name) }
                return it
            }
            val path = artifactPath()
            val repository = (url ?: "https://libraries.minecraft.net/").toHttpUrl()
            val jar = repository.newBuilder().addPathSegments(path).build()
            require(jar.isHttps && jar.username.isEmpty() && jar.password.isEmpty()) { Messages.invalidDownloadUrlFor(name) }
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
        val input = decoder as? JsonDecoder ?: throw SerializationException(Messages.expectedJsonArguments)
        fun string(value: JsonElement): String =
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw SerializationException(Messages.argumentValueMustBeAString)
        return when (val element = input.decodeJsonElement()) {
            is JsonPrimitive -> VersionArgument(listOf(string(element)))
            is JsonObject -> {
                val value = element["value"] ?: throw SerializationException(Messages.argumentObjectMissingValue)
                val values = if (value is JsonArray) value.map(::string) else listOf(string(value))
                val rules = element["rules"]?.let {
                    input.json.decodeFromJsonElement(ListSerializer(Rule.serializer()), it)
                }
                VersionArgument(values, rules)
            }

            else -> throw SerializationException(Messages.expectedAStringOrObjectArgument)
        }
    }

    override fun serialize(encoder: Encoder, value: VersionArgument) {
        throw UnsupportedOperationException(Messages.readOnlyVersionArgument)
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
            ) { Messages.invalidMavenCoordinates(name) }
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


/** 保留统一的 kotlinx.serialization 配置，启用 ignoreUnknownKeys */
val MinecraftJson = Json {
    ignoreUnknownKeys = true
}
