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
    val notes: List<String>,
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

