/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import org.anmican.launcher.R
import org.anmican.launcher.appString

/** Maven 坐标（`group:artifact:version[:classifier][@extension]`）及其仓库相对路径。 */
internal data class MavenLibrary(
    val group: String,
    val artifact: String,
    val version: String,
    val classifier: String?,
    val extension: String,
) {
    val key get() = "$group:$artifact"

    val path: String
        get() {
            val suffix = classifier?.let { "-$it" }.orEmpty()
            val directory = group.replace('.', '/')
            return "$directory/$artifact/$version/$artifact-$version$suffix.$extension"
        }

    companion object {
        private val segment = Regex("[A-Za-z0-9_+.-]+")
        private fun safe(value: String) = segment.matches(value) && value != "." && value != ".."

        fun parse(name: String): MavenLibrary {
            val descriptor = name.split('@', limit = 2)
            val coordinate = descriptor.first().split(':')
            val extension = descriptor.getOrElse(1) { "jar" }
            require(
                coordinate.size in 3..4 && coordinate.all(::safe) && safe(extension) &&
                        coordinate.first().split('.').all(::safe)
            ) { appString(R.string.invalid_maven_coordinates, name) }
            return MavenLibrary(
                coordinate[0],
                coordinate[1],
                coordinate[2],
                coordinate.getOrNull(3),
                extension
            )
        }
    }
}
