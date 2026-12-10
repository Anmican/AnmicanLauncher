/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import javax.inject.Inject

/** The module-owned part of a component; repository and layout stay in its plugin. */
abstract class GitHubArtifact @Inject constructor() {
    abstract val ref: Property<String>
    abstract val filename: Property<String>
    abstract val sha256: Property<String>
}

internal fun Project.configureGitHubArtifact(
    name: String,
    ref: String,
    filename: String,
    sha256: String
) {
    val artifact = extensions.getByName(name) as GitHubArtifact
    artifact.ref.set(ref)
    artifact.filename.set(filename)
    artifact.sha256.set(sha256)
}

/** Declare the module extension and its verified download as one component. */
fun Project.githubComponent(
    name: String,
    downloadTask: String,
    repositoryName: String,
    cache: String,
    kind: GitHubArchiveKind = GitHubArchiveKind.RELEASE_ASSET,
) = extensions.create(name, GitHubArtifact::class.java).let { spec ->
    require(cache.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid component cache directory: $cache" }
    tasks.register(downloadTask, DownloadGitHubTask::class.java) {
        group = "components"
        repository.set(repositoryName)
        ref.set(spec.ref)
        filename.set(spec.filename)
        expectedSha256.set(spec.sha256)
        archiveKind.set(kind)
        offline.set(gradle.startParameter.isOffline)
        archive.set(
            rootProject.layout.projectDirectory.dir(".cache/$cache").file(spec.filename.map {
                require(it.isNotBlank() && it != "." && it != ".." && it.none { c -> c in "/\\:" }) { "Invalid filename: $it" }
                it
            })
        )
    }
}

@DisableCachingByDefault(because = "Verified archives persist in the root .cache directory")
abstract class DownloadGitHubTask : DefaultTask() {
    @get:Input
    abstract val repository: Property<String>
    @get:Input
    abstract val ref: Property<String>
    @get:Input
    abstract val filename: Property<String>
    @get:Input
    abstract val expectedSha256: Property<String>
    @get:Input
    abstract val archiveKind: Property<GitHubArchiveKind>
    @get:Input
    abstract val offline: Property<Boolean>
    @get:OutputFile
    abstract val archive: RegularFileProperty
    @get:Internal
    val sourceUrl: String get() = source().url

    private fun source() =
        GitHubSource(repository.get(), ref.get(), filename.get(), archiveKind.get())

    @TaskAction
    fun download() {
        val source = source()
        val destination = archive.get().asFile
        val attempts = mutableListOf<(File) -> Unit>({ file ->
            logger.lifecycle("Downloading ${source.url}")
            downloadHttps(source.url, file)
        })
        if (source.kind == GitHubArchiveKind.RELEASE_ASSET) attempts += { file ->
            logger.lifecycle("Downloading ${source.filename} via the GitHub API")
            val metadata = Files.createTempFile(temporaryDir.toPath(), "release-", ".json").toFile()
            try {
                downloadHttps(source.apiUrl, metadata, "application/vnd.github+json")
                val assetUrl = findGitHubReleaseAssetUrl(metadata.readText(), source.filename)
                downloadHttps(assetUrl, file)
            } finally {
                metadata.delete()
            }
        }
        try {
            VerifiedDownload.obtain(destination, expectedSha256.get(), offline.get(), attempts)
        } catch (cause: Exception) {
            throw GradleException("Failed to prepare component: ${cause.message}", cause)
        }
    }
}

fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * 与传输方式无关的缓存策略，测试无需 Gradle 或网络。
 * 任务实际执行时核对哈希；输入和输出未变化时由 Gradle 跳过任务。
 * 离线缓存缺失或损坏直接失败。下载只写唯一临时文件，
 * 校验成功才替换缓存；普通下载与 API 回退使用同一哈希，全部失败时保留各次原因。
 */
object VerifiedDownload {
    fun obtain(
        destination: File,
        sha256: String,
        offline: Boolean,
        attempts: List<(File) -> Unit>
    ) {
        val expected = sha256.lowercase()
        require(expected.matches(Regex("[0-9a-f]{64}"))) {
            "Invalid SHA-256 for ${destination.name}. Expected 64 hexadecimal characters."
        }
        fun mismatch(actual: String) =
            "SHA-256 mismatch\n  Expected: $expected\n  Actual:   $actual"

        val cached = if (destination.isFile) sha256Of(destination) else null
        if (cached == expected) return
        if (offline) {
            if (cached == null) throw IOException("Missing cached file in offline mode: $destination")
            throw IOException("Cached file in offline mode: $destination\n${mismatch(cached)}")
        }
        destination.parentFile.mkdirs()
        val partial =
            Files.createTempFile(destination.parentFile.toPath(), ".${destination.name}-", ".part")
                .toFile()
        val failures = mutableListOf<Exception>()
        var hashMismatch = false
        try {
            for (attempt in attempts) {
                try {
                    attempt(partial)
                    val actual = sha256Of(partial)
                    if (actual != expected) {
                        hashMismatch = true
                        throw IOException(mismatch(actual))
                    }
                    Files.move(partial.toPath(), destination.toPath(), REPLACE_EXISTING)
                    return
                } catch (cause: Exception) {
                    failures += cause
                    partial.writeBytes(byteArrayOf())
                }
            }
            val message = buildString {
                append(destination.name)
                for (reason in failures.map { it.message ?: it.javaClass.simpleName }.distinct()) {
                    append("\n").append(reason)
                }
                if (hashMismatch) {
                    append("\nCheck the version and filename. Verify the SHA-256 with the publisher before updating the configuration.")
                }
                append("\nAlternatively, place a verified copy at $destination")
            }
            throw IOException(message).apply { failures.forEach { addSuppressed(it) } }
        } finally {
            partial.delete()
        }
    }
}

enum class GitHubArchiveKind { RELEASE_ASSET, SOURCE_TAR_GZ }

data class GitHubSource(
    val repository: String,
    val ref: String,
    val filename: String,
    val kind: GitHubArchiveKind
) {
    init {
        require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Invalid GitHub repository: $repository" }
        require(ref.isNotBlank()) { "GitHub tag or commit must not be blank" }
    }

    val url: String
        get() = when (kind) {
            GitHubArchiveKind.RELEASE_ASSET -> "https://github.com/$repository/releases/download/${
                segment(
                    ref
                )
            }/${segment(filename)}"

            GitHubArchiveKind.SOURCE_TAR_GZ -> "https://codeload.github.com/$repository/tar.gz/${
                segment(
                    ref
                )
            }"
        }
    val apiUrl: String get() = "https://api.github.com/repos/$repository/releases/tags/${segment(ref)}"

    private fun segment(value: String) =
        URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
}

internal fun downloadHttps(
    url: String,
    destination: File,
    accept: String = "application/octet-stream"
) {
    var current = URI(url)
    repeat(8) {
        require(current.scheme == "https") { "Expected HTTPS: $current" }
        val connection = current.toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 180_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", "AnmicanLauncher-build")
        connection.setRequestProperty("Accept", accept)
        try {
            val status = connection.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val location =
                    requireNotNull(connection.getHeaderField("Location")) { "HTTP $status without Location: $current" }
                current = current.resolve(location)
            } else {
                check(status == 200) { "HTTP $status: $current" }
                connection.inputStream.use { input ->
                    destination.outputStream().use { input.copyTo(it) }
                }
                return
            }
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects: $url")
}

internal fun findGitHubReleaseAssetUrl(json: String, filename: String): String {
    val release = JsonSlurper().parseText(json) as? Map<*, *> ?: error("Invalid release response")
    val assets = release["assets"] as? List<*> ?: error("Release has no assets")
    return assets.filterIsInstance<Map<*, *>>().singleOrNull { it["name"] == filename }
        ?.get("url") as? String
        ?: error("Release has no unique asset named $filename")
}
