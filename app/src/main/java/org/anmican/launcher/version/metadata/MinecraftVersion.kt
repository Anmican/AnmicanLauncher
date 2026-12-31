/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

internal enum class WindowBackend { SDL, GLFW }

/** Vanilla Java Edition ID, independent of the instance name and loader. */
data class MinecraftVersion(
    val major: Int,
    val minor: Int,
    val patch: Int = 0,
    val stage: Stage = Stage.RELEASE,
    val number: Int = 0,
) : Comparable<MinecraftVersion> {
    enum class Stage { SNAPSHOT, PRE, RC, RELEASE }

    init {
        require((major == 1 || major in 26..99) && minor > 0 && patch >= 0)
        require(major != 1 || stage == Stage.RELEASE)
        require(if (stage == Stage.RELEASE) number == 0 else number > 0)
    }

    internal val windowBackend: WindowBackend
        get() = if (this >= firstSdlVersion) WindowBackend.SDL else WindowBackend.GLFW

    val id: String get() = buildString {
        append("$major.$minor")
        if (patch > 0) append(".$patch")
        if (stage != Stage.RELEASE) append("-${stage.name.lowercase()}-$number")
    }

    override fun toString() = id

    override fun compareTo(other: MinecraftVersion) = compareValuesBy(
        this, other, MinecraftVersion::major, MinecraftVersion::minor,
        MinecraftVersion::patch, MinecraftVersion::stage, MinecraftVersion::number,
    )

    companion object {
        private val firstSdlVersion = MinecraftVersion(26, 3, stage = Stage.SNAPSHOT, number = 4)
        private val pattern = Regex(
            """(1|[0-9]{2})\.([1-9][0-9]*)(?:\.([1-9][0-9]*))?(?:-(snapshot|pre|rc)-([1-9][0-9]*))?"""
        )

        fun parse(id: String?): MinecraftVersion? {
            val match = pattern.matchEntire(id ?: return null) ?: return null
            val (major, minor, patch, stage, number) = match.destructured
            if (major != "1" && major.toInt() < 26) return null
            if (major == "1" && stage.isNotEmpty()) return null
            return MinecraftVersion(
                major.toInt(),
                minor.toIntOrNull() ?: return null,
                if (patch.isEmpty()) 0 else patch.toIntOrNull() ?: return null,
                if (stage.isEmpty()) Stage.RELEASE else Stage.valueOf(stage.uppercase()),
                if (number.isEmpty()) 0 else number.toIntOrNull() ?: return null,
            )
        }
    }
}
