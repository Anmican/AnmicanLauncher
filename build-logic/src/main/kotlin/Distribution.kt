/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Copy
import org.gradle.kotlin.dsl.project

class DistributionPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        val bundleJre = bundleJreEnabled()
        val bundleNatives = bundleNativesEnabled()
        val bundleVulkan = bundleVulkanEnabled()
        val distDirectory = layout.projectDirectory.dir("dist")
        val launcherApk = buildString {
            append("Anmican")
            if (!bundleJre) append("-noJRE")
            if (!bundleNatives) append("-noNatives")
            if (bundleVulkan) append("-withTurnip")
            append(".apk")
        }
        val applications = mapOf(":app" to launcherApk, ":vulkanprobe" to "VulkanProbe.apk")
        val buildTypes = listOf("debug", "release")

        val standaloneComponents = buildList {
            if (!bundleJre) add(standaloneArtifact("distJreArchive", ":lib-jre", "jreArchive"))
            if (!bundleVulkan) add(
                standaloneArtifact(
                    "distVulkanDriver",
                    ":lib-vulkan",
                    "turnipDriver"
                )
            )
        }
        val copyComponents = if (standaloneComponents.isEmpty()) null else
            tasks.register("copyDistComponents", Copy::class.java) {
                from(standaloneComponents)
                into(distDirectory.dir("common"))
                // Keep copying the shared distribution directory after the APK builds.
                mustRunAfter(buildTypes.flatMap { type ->
                    applications.keys.map { path -> "$path:assemble${type.replaceFirstChar(Char::uppercaseChar)}" }
                })
            }

        val distributions = buildTypes.associateWith { type ->
            val suffix = type.replaceFirstChar(Char::uppercaseChar)
            tasks.register("dist$suffix", Copy::class.java) {
                group = "distribution"
                description = "Build and collect the $type distribution."
                dependsOn(applications.keys.map { "$it:assemble$suffix" })
                copyComponents?.let { dependsOn(it) }
                into(distDirectory.dir(type))
            }
        }
        applications.forEach { (path, name) ->
            val module = project(path)
            module.pluginManager.withPlugin("com.android.application") {
                val android =
                    module.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
                android.onVariants { variant ->
                    val dist = distributions[variant.name] ?: return@onVariants
                    val apk = variant.artifacts.get(SingleArtifact.APK)
                        .zip(variant.outputs.single().outputFileName) { directory, fileName ->
                            directory.file(
                                fileName
                            )
                        }
                    dist.configure {
                        from(apk) { rename { name } }
                    }
                }
            }
        }
    }
}

private fun Project.standaloneArtifact(name: String, module: String, artifact: String) =
    configurations.create(name) {
        isCanBeConsumed = false
        isCanBeResolved = true
    }.also {
        dependencies.add(it.name, dependencies.project(path = module, configuration = artifact))
    }
