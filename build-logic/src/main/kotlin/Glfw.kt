/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File
import java.util.zip.ZipFile

fun Project.glfw(tag: String, assetName: String, sha256: String) {
    configureGitHubArtifact("glfw", tag, assetName, sha256)
}

internal fun Project.registerGlfw() {
    val download = githubComponent("glfw", "downloadGlfwNatives", "Anmican/AndroidGLFW-build", "natives")
    tasks.register("stageGlfwNatives", StageGlfwTask::class.java) {
        group = "natives"
        archive.set(download.flatMap { it.archive })
        sourceUrl.set(download.map { it.sourceUrl })
        outputDir.set(layout.buildDirectory.dir("generated/glfw"))
    }
}

@CacheableTask
abstract class StageGlfwTask : PrepareDirectoryTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: RegularFileProperty
    @get:Input
    abstract val sourceUrl: Property<String>

    override fun produce(destination: File) {
        val source = archive.get().asFile
        stageGlfwArchive(source, destination)
        recordNativeSource(destination, "glfw", source, sourceUrl.get())
    }
}

internal fun stageGlfwArchive(archive: File, destination: File) {
    ZipFile(archive).use { zip ->
        fun extract(name: String, directory: String): File {
            val entry = zip.getEntry(name) ?: error("GLFW release is missing $name")
            check(entry.size > 0) { "Empty GLFW entry: $name" }
            val output = destination.resolve(directory).resolve(name)
            output.parentFile.mkdirs()
            zip.getInputStream(entry).use { input -> output.outputStream().use { input.copyTo(it) } }
            return output
        }
        checkArm64Elf(extract("libglfw.so", NativeLayout.JNI_LIBRARIES))
        extract("LICENSE.md", "assets/${NativeLayout.LICENSES_PATH}/glfw")
    }
}
