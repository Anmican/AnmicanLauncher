/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

/** Vanilla Java Edition ID, independent of the instance name and loader. */
data class MinecraftVersion(
    val year: Int,
    val update: Int,
    val patch: Int = 0,
    val stage: Stage = Stage.RELEASE,
    val number: Int = 0,
) : Comparable<MinecraftVersion> {
    enum class Stage { SNAPSHOT, PRE, RC, RELEASE }

    init {
        require(year in 26..99 && update > 0 && patch >= 0)
        require(if (stage == Stage.RELEASE) number == 0 else number > 0)
    }

    val id: String get() = buildString {
        append("$year.$update")
        if (patch > 0) append(".$patch")
        if (stage != Stage.RELEASE) append("-${stage.name.lowercase()}-$number")
    }

    override fun toString() = id

    override fun compareTo(other: MinecraftVersion) = compareValuesBy(
        this, other, MinecraftVersion::year, MinecraftVersion::update,
        MinecraftVersion::patch, MinecraftVersion::stage, MinecraftVersion::number,
    )

    companion object {
        private val pattern = Regex(
            """([0-9]{2})\.([1-9][0-9]*)(?:\.([1-9][0-9]*))?(?:-(snapshot|pre|rc)-([1-9][0-9]*))?"""
        )

        fun parse(id: String?): MinecraftVersion? {
            val match = pattern.matchEntire(id ?: return null) ?: return null
            val (year, update, patch, stage, number) = match.destructured
            if (year.toInt() < 26) return null
            return MinecraftVersion(
                year.toInt(),
                update.toIntOrNull() ?: return null,
                if (patch.isEmpty()) 0 else patch.toIntOrNull() ?: return null,
                if (stage.isEmpty()) Stage.RELEASE else Stage.valueOf(stage.uppercase()),
                if (number.isEmpty()) 0 else number.toIntOrNull() ?: return null,
            )
        }
    }
}
