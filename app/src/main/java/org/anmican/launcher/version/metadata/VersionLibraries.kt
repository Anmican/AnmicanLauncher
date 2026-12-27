/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import org.anmican.launcher.R
import org.anmican.launcher.appString

internal const val JNA_ARTIFACT = "net.java.dev.jna:jna"
private val linuxNativeClassifier = Regex("linux(?:[-_].*)?", RegexOption.IGNORE_CASE)

/** Only libraries selected from installed native packages belong here. */
internal data class NativeRequirements(val lwjgl: List<MavenLibrary>)

internal data class ResolvedLibraries(
    val classpath: List<VersionJson.Library>,
    val natives: NativeRequirements,
    val jnaVersion: String?,
)

/** Keep the declared classpath order. Desktop native classifiers never enter the game JVM. */
internal fun VersionJson.resolveLibraries(
    context: VersionRuleContext,
    notes: MutableList<String>? = null,
): ResolvedLibraries {
    val classpath = mutableListOf<VersionJson.Library>()
    val lwjgl = linkedMapOf<String, MavenLibrary>()
    var jna: MavenLibrary? = null
    for (library in libraries.orEmpty()) {
        val name = library.name ?: continue
        val rule = RuleEngine.applicability(library.rules, context) { pattern ->
            notes?.add(appString(R.string.missing_os_version, pattern))
        }
        if (rule == RuleApplicability.EXCLUDED) continue

        val coordinate = MavenLibrary.parse(name)
        if (context.osName == "linux" && coordinate.isDesktopNative(rule)) {
            // SDL comes from the APK and the system allocator replaces jemalloc.
            if (coordinate.group == "org.lwjgl" && coordinate.classifier.orEmpty().startsWith("natives-linux") &&
                coordinate.artifact != "lwjgl-sdl" && coordinate.artifact != "lwjgl-jemalloc"
            ) {
                coordinate.checkVersion(lwjgl.put(coordinate.key, coordinate))
            }
            continue
        }
        if (coordinate.key == JNA_ARTIFACT && coordinate.classifier == null && coordinate.extension == "jar") {
            coordinate.checkVersion(jna)
            jna = coordinate
        }
        classpath += library
    }
    return ResolvedLibraries(classpath, NativeRequirements(lwjgl.values.toList()), jna?.version)
}

private fun MavenLibrary.isDesktopNative(rule: RuleApplicability): Boolean {
    val name = classifier ?: return false
    return name.startsWith("natives-", ignoreCase = true) ||
        (rule == RuleApplicability.LINUX && linuxNativeClassifier.matches(name))
}

private fun MavenLibrary.checkVersion(previous: MavenLibrary?) {
    check(previous == null || previous.version == version) {
        appString(R.string.library_version_conflict, key, previous?.version, version)
    }
}
