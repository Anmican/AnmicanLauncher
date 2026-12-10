/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID

/** Shared output lifecycle; concrete tasks only declare their inputs and processing rules. */
abstract class PrepareDirectoryTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty
    @get:Internal
    abstract val buildRoot: DirectoryProperty

    init {
        buildRoot.convention(project.layout.buildDirectory)
    }

    @TaskAction
    fun prepare() {
        DirectoryOutput.replace(outputDir.get().asFile, buildRoot.get().asFile, ::produce)
    }

    protected abstract fun produce(destination: File)
}

/**
 * 在输出目录旁暂存，produce 成功后才替换旧产物；提交失败时尝试恢复备份。
 * 只允许替换 buildRoot 内的子目录，不能把 build 根本身或根外目录当作任务输出。
 */
object DirectoryOutput {
    fun replace(destination: File, buildRoot: File, produce: (File) -> Unit) {
        val root = buildRoot.canonicalFile.toPath()
        val output = destination.canonicalFile.toPath()
        require(output != root && output.startsWith(root)) { "Output must be inside $root: $output" }
        Files.createDirectories(output.parent)
        val temporary = Files.createTempDirectory(output.parent, ".${output.fileName}-")
        val backup = output.resolveSibling(".${output.fileName}-previous-${UUID.randomUUID()}")
        try {
            produce(temporary.toFile())
            if (Files.exists(output)) Files.move(output, backup)
            try {
                Files.move(temporary, output)
            } catch (failure: Exception) {
                if (Files.exists(backup)) {
                    try {
                        Files.move(backup, output)
                    } catch (rollback: Exception) {
                        failure.addSuppressed(rollback)
                    }
                }
                throw failure
            }
            backup.toFile().deleteRecursively()
        } finally {
            temporary.toFile().deleteRecursively()
        }
    }
}

object TarArchives {
    /** JRE legal/ links are unused; source archives must not contain links. */
    fun extract(input: InputStream, destination: File, skipLinks: Boolean = false) {
        val root = destination.canonicalFile.toPath()
        val files = mutableSetOf<String>()
        TarArchiveInputStream(input).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val path = entry.name.replace('\\', '/')
                require(!path.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(path)) { "Unsafe TAR path: $path" }
                val target = root.resolve(path).normalize()
                require(target.startsWith(root)) { "Unsafe TAR path: $path" }
                when {
                    entry.isDirectory -> check(
                        target.toFile().isDirectory || target.toFile().mkdirs()
                    ) { "Cannot create $target" }

                    entry.isSymbolicLink || entry.isLink -> require(skipLinks) { "Unsupported TAR link: $path" }
                    entry.isFile -> {
                        require(
                            target != root && files.add(target.toString()) && !target.toFile()
                                .exists()
                        ) { "Duplicate TAR file: $path" }
                        target.parent.toFile().mkdirs()
                        target.toFile().outputStream().use { tar.copyTo(it) }
                    }

                    else -> error("Unsupported TAR entry: $path")
                }
            }
        }
    }

    fun singleRoot(directory: File): File {
        val children = directory.listFiles().orEmpty()
        require(children.size == 1 && children.single().isDirectory) { "Expected one archive root in $directory" }
        return children.single()
    }
}
