/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

private data class Dispatch(val version: String, val major: Int, val sha256: String)

private val dispatches = listOf(
    Dispatch("5.13.0", 6, "3a03daf5a7212201c3a9b44f734dfc9babb3addcb5cbfa639f9f535e887925c0"),
    Dispatch("5.19.1", 7, "b57125cb7d16253f0d65a80f7d3a4c3664effa711b8bdbb7f87fb572ce1624ed"),
)

// Resolve separately so Gradle cannot upgrade both AARs to the same version.
internal fun Project.stageJnaDispatch() = tasks.register("stageJnaDispatch", StageJnaDispatchTask::class.java) {
    for ((version) in dispatches) {
        aars.from(configurations.detachedConfiguration(dependencies.create("net.java.dev.jna:jna:$version@aar")))
    }
}

@CacheableTask
abstract class StageJnaDispatchTask : PrepareDirectoryTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val aars: ConfigurableFileCollection

    override fun produce(destination: File) {
        val files = aars.files.associateBy { it.name }
        for ((version, major, sha256) in dispatches) {
            val aar = files.getValue("jna-$version.aar")
            check(sha256Of(aar) == sha256) { "Invalid SHA-256 for $aar" }
            val library = destination.resolve("natives/jna/$major/libjnidispatch.so")
            library.parentFile.mkdirs()
            ZipFile(aar).use { zip ->
                val entry = checkNotNull(zip.getEntry("jni/arm64-v8a/libjnidispatch.so"))
                zip.getInputStream(entry).use { input -> library.outputStream().use { input.copyTo(it) } }
                val notices = destination.resolve("${NativeLayout.LICENSES_PATH}/jna-$version")
                notices.mkdirs()
                val required = mutableSetOf("META-INF/LICENSE", "META-INF/AL2.0", "META-INF/LGPL2.1")
                ZipInputStream(zip.getInputStream(zip.getEntry("classes.jar"))).use { jar ->
                    while (required.isNotEmpty()) {
                        val name = checkNotNull(jar.nextEntry) { "Missing $required in $aar" }.name
                        if (required.remove(name)) {
                            notices.resolve(name.substringAfter('/')).outputStream().use { jar.copyTo(it) }
                        }
                    }
                }
            }
            checkArm64Elf(library)
        }
    }
}
