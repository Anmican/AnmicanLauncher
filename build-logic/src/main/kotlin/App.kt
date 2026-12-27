/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.withType

class AppPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        // Keep the test worker and its cache key in sync with the Gradle JVM locale.
        val language = providers.systemProperty("user.language")
        val country = providers.systemProperty("user.country")
        tasks.withType<Test>().configureEach {
            language.orNull?.let { systemProperty("user.language", it) }
            country.orNull?.let { systemProperty("user.country", it) }
        }
        registerSdl()
        registerBundledNatives()
        pluginManager.withPlugin("com.android.application") {
            configureAppNatives()
        }
    }
}

private fun Project.configureAppNatives() {
    val stageSdl = tasks.named<StageSdlTask>("stageSdlNatives")
    // SDL 的 AAR 和 libSDL3.so 来自同一份上游制品。
    dependencies.add("implementation", files(stageSdl.flatMap { it.aarFile }))

    val jna = stageJnaDispatch()
    val bundleJre = bundleJreEnabled()
    val bundleVulkan = bundleVulkanEnabled()
    val bundleNatives = bundleNativesEnabled()

    val sdlDirectory = stageSdl.flatMap { it.outputDir }

    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(jna, StageJnaDispatchTask::outputDir)
            val jreTask = if (bundleJre) {
                stageBundledJre(variant.name).also {
                    variant.sources.assets?.addGeneratedSourceDirectory(it, StageBundledJreTask::outputDir)
                }
            } else null
            val vulkanTask = if (bundleVulkan) {
                stageBundledTurnip(variant.name).also {
                    variant.sources.assets?.addGeneratedSourceDirectory(it, StageBundledTurnipTask::outputDir)
                }
            } else null
            val nativesTask = if (bundleNatives) {
                stageBundledNatives(variant.name).also {
                    variant.sources.assets?.addGeneratedSourceDirectory(it, StageBundledNativesTask::outputDir)
                }
            } else null
            variant.sources.assets?.addGeneratedSourceDirectory(
                stageBundledManifest(variant.name, jreTask, nativesTask, vulkanTask),
                StageBundledManifestTask::outputDir,
            )
            variant.sources.assets?.addStaticSourceDirectory(sdlDirectory.get().dir("assets").asFile.absolutePath)
            variant.sources.jniLibs?.addStaticSourceDirectory(sdlDirectory.get().dir("jniLibs").asFile.absolutePath)

            // 从内置切换到外置时重新打包，避免已移除的资源仍占用 APK 空间。
            if (!bundleJre || !bundleVulkan || !bundleNatives) {
                val name = variant.name.replaceFirstChar(Char::uppercaseChar)
                tasks.matching { it.name == "package$name" }.configureEach {
                    outputs.upToDateWhen { false }
                }
            }
        }
    }

    tasks.matching { it.name == "preBuild" }.configureEach {
        dependsOn(stageSdl)
    }

    tasks.withType<Test>().configureEach {
        dependsOn(stageSdl)
        systemProperty("anmican.sdlDir", sdlDirectory.get().asFile.absolutePath)
    }
}
