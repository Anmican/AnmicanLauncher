/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.LibraryAndroidComponentsExtension
import groovy.json.JsonSlurper
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.project
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

/** Configure the Turnip driver registered by [LibVulkanPlugin]. */
fun Project.turnip(tag: String, assetName: String, sha256: String) =
    configureGitHubArtifact("turnip", tag, assetName, sha256)

fun Project.adrenotools(commit: String, sha256: String) =
    configureGitHubArtifact("adrenotools", commit, "adrenotools-$commit.tar.gz", sha256)

fun Project.bundleVulkanEnabled(): Boolean =
    providers.gradleProperty("bundleVulkan").map(String::toBooleanStrict).getOrElse(false)

/** Stage the shared driver artifact as an asset in the calling application. */
fun Project.stageBundledTurnip(variantName: String): TaskProvider<StageBundledTurnipTask> {
    val driver = configurations.create("${variantName}BundledTurnip") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
    dependencies.add(
        driver.name,
        dependencies.project(path = ":lib-vulkan", configuration = "turnipDriver")
    )
    val suffix = variantName.replaceFirstChar(Char::uppercaseChar)
    return tasks.register("stage${suffix}BundledTurnip", StageBundledTurnipTask::class.java) {
        driverFile.fileProvider(driver.elements.map { it.single().asFile })
    }
}

class LibVulkanPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.registerTurnipDriver()
        project.registerAdrenotools()
    }
}

private fun Project.registerTurnipDriver() {
    val turnip =
        githubComponent("turnip", "downloadTurnip", "The412Banner/Banners-Turnip", "vulkan")
    val stage = tasks.register("stageTurnip", StageTurnipTask::class.java) {
        archive.set(turnip.flatMap { it.archive })
        outputDir.set(layout.buildDirectory.dir(VulkanLayout.TURNIP))
    }
    val driverPackage = configurations.create("turnipDriver") {
        isCanBeConsumed = true
        isCanBeResolved = false
    }
    artifacts.add(
        driverPackage.name,
        stage.flatMap { it.outputDir.file(VulkanLayout.TURNIP_DRIVER) }) {
        builtBy(stage)
    }
}

private fun Project.registerAdrenotools() {
    val download = githubComponent(
        "adrenotools",
        "downloadAdrenotoolsArchive",
        "Anmican/libadrenotools",
        "adreno",
        GitHubArchiveKind.SOURCE_TAR_GZ,
    )
    val sourceDirectory = layout.buildDirectory.dir(VulkanLayout.SOURCES)
    val sources = tasks.register("stageAdrenotools", StageAdrenotoolsTask::class.java) {
        archive.set(download.flatMap { it.archive })
        outputDir.set(sourceDirectory)
    }
    val licenses = tasks.register("stageAdrenotoolsLicenses", StageNativeLicenseTask::class.java) {
        component.set("adrenotools")
        license.set(sources.flatMap { it.outputDir.file("libadrenotools/LICENSE") })
        outputDir.set(layout.buildDirectory.dir("generated/adrenotools-license-assets"))
    }
    tasks.matching { it.name.startsWith("configureCMake") }.configureEach { dependsOn(sources) }

    pluginManager.withPlugin("com.android.library") {
        val components = extensions.getByType(LibraryAndroidComponentsExtension::class.java)
        components.finalizeDsl { android ->
            // Use forward slashes in CMake arguments on every platform.
            val path = sourceDirectory.get().asFile.absolutePath.replace('\\', '/')
            android.defaultConfig.externalNativeBuild.cmake.arguments.add("-DADRENOTOOLS_ROOT=$path")
        }
        components.onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(
                licenses,
                StageNativeLicenseTask::outputDir
            )
        }
    }
}

internal object VulkanLayout {
    const val TURNIP = "turnip"
    const val TURNIP_DRIVER = "libvulkan_freedreno.so"
    const val SOURCES = "adreno/sources"
}

@CacheableTask
abstract class StageAdrenotoolsTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty

    override fun produce(destination: File) {
        val unpacked = destination.resolve("unpacked").apply { mkdir() }
        GZIPInputStream(archive.get().asFile.inputStream().buffered()).use {
            TarArchives.extract(
                it,
                unpacked
            )
        }
        val root = TarArchives.singleRoot(unpacked)
        check(root.resolve("include/adrenotools/driver.h").isFile) { "Incomplete adrenotools sources: $root" }
        Files.move(root.toPath(), destination.resolve("libadrenotools").toPath())
        Files.delete(unpacked.toPath())
    }
}

@CacheableTask
abstract class StageTurnipTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty
    override fun produce(destination: File) = TurnipArchive.stage(archive.get().asFile, destination)
}

@CacheableTask
abstract class StageBundledTurnipTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val driverFile: RegularFileProperty

    override fun produce(destination: File) {
        val driver = driverFile.get().asFile
        driver.copyTo(destination.resolve(VulkanLayout.TURNIP_DRIVER))
        destination.resolve("${VulkanLayout.TURNIP_DRIVER}.sha256").writeText(sha256Of(driver))
    }
}

object TurnipArchive {
    fun stage(archive: File, destination: File) {
        val unpacked = Files.createTempDirectory(destination.toPath(), "unpacked").toFile()
        try {
            selectDriver(archive, unpacked).copyTo(File(destination, VulkanLayout.TURNIP_DRIVER))
        } finally {
            unpacked.deleteRecursively()
        }
    }

    private fun selectDriver(archive: File, unpacked: File): File {
        val names = mutableSetOf<String>()
        ZipFile(archive).use { zip ->
            for (entry in zip.entries().asSequence().filterNot { it.isDirectory }) {
                val name = entry.name.replace('\\', '/').substringAfterLast('/')
                if (!name.endsWith(".so") && name != "meta.json") continue
                require(names.add(name)) { "Duplicate flattened Turnip entry: $name" }
                zip.getInputStream(entry)
                    .use { input -> File(unpacked, name).outputStream().use { input.copyTo(it) } }
            }
        }
        val metaFile = File(unpacked, "meta.json")
        val meta = if (metaFile.isFile) JsonSlurper().parse(metaFile) as? Map<*, *>
            ?: error("Invalid Turnip meta.json") else emptyMap<String, Any>()
        val files =
            unpacked.listFiles().orEmpty().filter { it.extension == "so" }.sortedBy { it.name }
        val candidates = files.filter { TurnipElf.isUsableDriver(TurnipElf.read(it)) }
        val declared = meta["libraryName"] as? String
        val driver = if (declared != null) candidates.singleOrNull { it.name == declared }
        else candidates.singleOrNull()
        check(driver != null) { "Turnip must contain one identifiable AArch64 HAL driver exporting HMI (declared=$declared, candidates=${candidates.map { it.name }})" }
        return driver
    }
}

/** Only ELF64 little-endian dynamic exports are needed to identify an Android Vulkan HAL. */
object TurnipElf {
    data class Exports(val symbols: Map<String, Int>, val machine: Int) {
        fun has(name: String) = name in symbols
    }

    fun read(file: File): Exports? = parse(file.readBytes())

    internal fun parse(bytes: ByteArray): Exports? {
        if (bytes.size < 64 || !bytes.take(6).toByteArray()
                .contentEquals(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1))
        ) return null
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(offset: Int) = data.getShort(offset).toInt() and 0xffff
        fun u32(offset: Int) = data.getInt(offset).toLong() and 0xffffffffL
        fun fits(offset: Long, size: Long) =
            offset >= 0 && size >= 0 && offset <= bytes.size.toLong() - size

        val table = data.getLong(0x28)
        val stride = u16(0x3a)
        val count = u16(0x3c)
        if (stride < 64 || count == 0 || !fits(table, stride.toLong() * count)) return null
        val sections = (0 until count).map { (table + it.toLong() * stride).toInt() }
        val dynamic = sections.singleOrNull { u32(it + 4) == 11L } ?: return null
        val offset = data.getLong(dynamic + 24)
        val size = data.getLong(dynamic + 32)
        val entrySize = data.getLong(dynamic + 56)
        val stringIndex = u32(dynamic + 40)
        if (entrySize < 24 || !fits(
                offset,
                size
            ) || stringIndex >= count || size % entrySize != 0L
        ) return null
        val strings = sections[stringIndex.toInt()]
        val stringOffset = data.getLong(strings + 24)
        val stringSize = data.getLong(strings + 32)
        if (!fits(stringOffset, stringSize)) return null

        val exports = linkedMapOf<String, Int>()
        for (index in 0 until size / entrySize) {
            val symbol = (offset + index * entrySize).toInt()
            val info = bytes[symbol + 4].toInt() and 0xff
            val visibility = bytes[symbol + 5].toInt() and 3
            if (u16(symbol + 6) == 0 || info ushr 4 !in listOf(1, 2) || visibility !in listOf(
                    0,
                    3
                )
            ) continue
            val nameOffset = u32(symbol)
            if (nameOffset >= stringSize) return null
            val start = (stringOffset + nameOffset).toInt()
            val endLimit = (stringOffset + stringSize).toInt()
            var end = start
            while (end < endLimit && bytes[end] != 0.toByte()) end++
            if (end == endLimit) return null
            exports[String(bytes, start, end - start, Charsets.UTF_8)] = info and 0xf
        }
        return Exports(exports, u16(0x12))
    }

    // Android loader 消费 HAL 模块的 HMI 对象，不要求桌面 Khronos ICD 的
    // vk_icdGetInstanceProcAddr；缺少后者不能据此判定 Turnip 制品损坏。
    fun isUsableDriver(exports: Exports?): Boolean =
        exports?.machine == 183 && exports.symbols["HMI"] == 1
}
