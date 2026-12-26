/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

/** Fully resolved execution plan; no version metadata or file discovery. */
internal data class LaunchPlan(
    val instanceId: String,
    val mainClass: String,
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val classpath: List<String>,
    val workingDir: String,
    val nativesDir: String,
    val notes: List<LaunchNote>,
) {

    override fun toString() = "LaunchPlan(instanceId=$instanceId, mainClass=$mainClass)"

    fun argv(): List<String> = buildList {
        add("java")
        addAll(jvmArgs)
        add(mainClass)
        addAll(gameArgs)
    }

    fun classpathSeparator(): String = ":"

    fun classpathString(): String = classpath.joinToString(classpathSeparator())
}


internal sealed interface LaunchNote {
    data class UnresolvedArgument(val key: String) : LaunchNote
    data class LibraryPathFallback(val directory: String) : LaunchNote
    data object ClasspathFallback : LaunchNote
    data class ModulePath(val path: String, val addModules: String?) : LaunchNote
    data class MissingOsVersion(val pattern: String) : LaunchNote

    fun toLogLine(): String = when (this) {
        is UnresolvedArgument -> "No value for argument $key. Using an empty string."
        is LibraryPathFallback -> "Added missing -Djava.library.path=$directory"
        ClasspathFallback -> "Added missing classpath argument"
        is ModulePath -> "Using --module-path $path" + (addModules?.let { " --add-modules $it" } ?: "")
        is MissingOsVersion -> "Skipped rule for os.version=$pattern because the OS version is unavailable"
    }
}
