/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.build

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.util.Properties

class ReleaseSigningPlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        val signingFile = layout.projectDirectory.file("keystore.properties")
        val signing = Properties().apply {
            providers.fileContents(signingFile).asText.orNull?.reader()?.use { load(it) }
        }

        fun signingValue(key: String) = signing.getProperty(key)?.takeIf { it.isNotBlank() }

        val store = signingValue("storeFile")?.let { file(it) }
        val releaseStorePassword = signingValue("storePassword")
        val alias = signingValue("keyAlias")
        val releaseKeyPassword = signingValue("keyPassword") ?: releaseStorePassword
        val releaseStoreType = signingValue("storeType")
        val signingError = when {
            store == null || releaseStorePassword == null || alias == null ->
                "Release signing requires storeFile, storePassword and keyAlias in keystore.properties."

            !store.isFile -> "The Release signing keystore in keystore.properties does not exist."
            else -> null
        }
        val requireReleaseSigning =
            tasks.register("requireReleaseSigning", RequireReleaseSigningTask::class.java) {
                failureMessage.set(signingError)
            }

        for (path in listOf(":app", ":vulkanprobe")) {
            val module = project(path)
            module.pluginManager.withPlugin("com.android.application") {
                if (signingError == null) {
                    val components =
                        module.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
                    components.finalizeDsl { android ->
                        val release = android.signingConfigs.create("release") {
                            storeFile = store
                            storePassword = releaseStorePassword
                            keyAlias = alias
                            keyPassword = releaseKeyPassword
                            storeType = releaseStoreType
                        }
                        android.buildTypes.getByName("release").signingConfig = release
                    }
                }
                module.tasks.matching { it.name == "packageRelease" }.configureEach {
                    dependsOn(requireReleaseSigning)
                }
            }
        }
    }
}

@DisableCachingByDefault(because = "Validates signing configuration without producing outputs")
abstract class RequireReleaseSigningTask : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val failureMessage: Property<String>

    @TaskAction
    fun validateSigning() {
        failureMessage.orNull?.let { throw GradleException(it) }
    }
}
