/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.linkernsbypass

/** An opaque Bionic namespace handle for native bridges in the current process. */
class LinkerNamespace private constructor(val handle: Long) {
    enum class Type(internal val value: Int) {
        REGULAR(0), ISOLATED(1), SHARED(2)
    }

    companion object {
        fun create(
            name: String,
            type: Type,
            searchPaths: List<String> = emptyList(),
            linkDefaultLibraries: Boolean = false,
        ): LinkerNamespace {
            require(name.isNotBlank() && '\u0000' !in name)
            require(searchPaths.all { it.startsWith('/') && ':' !in it && '\u0000' !in it })
            val paths = searchPaths.distinct().joinToString(":")
            return LinkerNamespace(
                NamespaceNative.nativeCreate(name, type.value, paths, linkDefaultLibraries)
            )
        }
    }
}

private object NamespaceNative {
    init {
        System.loadLibrary("linkernsbypass")
    }

    external fun nativeCreate(
        name: String,
        type: Int,
        searchPaths: String,
        linkDefaultLibraries: Boolean,
    ): Long
}
