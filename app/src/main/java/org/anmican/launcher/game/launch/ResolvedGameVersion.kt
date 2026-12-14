/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import java.nio.file.Path
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.files.VersionFileResolver
import org.anmican.launcher.version.loader.LoaderProfile
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext

/** Version and paths resolved under the same rules as the launch arguments. */
internal data class ResolvedGameVersion(
    val version: VersionJson,
    val profile: VersionRuleContext,
    val gameDir: String,
    val assetsDir: String,
    val nativesDir: String,
    val classpath: List<String>,
    val instanceId: String,
    val librariesDir: String? = null,
    val launchProfile: LoaderProfile? = null,
) {
    fun requireClasspathFiles() {
        val missing = classpath.filterNot { java.nio.file.Files.isRegularFile(Path.of(it)) }
        if (missing.isNotEmpty())
            throw InvalidState(R.string.classpath_missing_files_including, missing.size, missing.first())
    }

    companion object {
        /** Data/cwd belong to the instance; libraries/assets are shared, as in PCL. */
        fun forInstance(
            instance: GameInstance,
            nativesDir: Path,
            version: VersionJson = instance.requireVersion(),
        ): ResolvedGameVersion {
            val profile = VersionRuleContext.ANDROID_ARM64_GAME
            val sharedRoot = instance.root
            val directory = instance.directory
            return ResolvedGameVersion(
                version = version,
                launchProfile = instance.launchProfile,
                profile = profile,
                gameDir = directory.toString(),
                assetsDir = sharedRoot.resolve("assets").toString(),
                nativesDir = nativesDir.toAbsolutePath().normalize().toString(),
                classpath = VersionFileResolver.classpath(instance.files(version), profile),
                instanceId = instance.instanceId,
                librariesDir = sharedRoot.resolve("libraries").toString(),
            )
        }
    }
}

