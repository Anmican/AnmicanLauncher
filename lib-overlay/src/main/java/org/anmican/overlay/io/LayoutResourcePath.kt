/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.io

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

object LayoutResourcePath {
    const val MAX_RESOURCE_FILE_BYTES = 4L * 1024L * 1024L

    /**
     * Validates a relative `/` resource path without resolving symlinks or parent segments.
     * Rejects empty paths, leading/trailing `/`, `\`, `:`, null bytes, `.`, and `..`.
     */
    fun normalizeRelativePath(raw: String): List<String>? {
        if (raw.isBlank()) return null
        if (raw.indexOf('\\') >= 0 || raw.indexOf(':') >= 0 || raw.indexOf('\u0000') >= 0) return null
        if (raw.startsWith('/') || raw.endsWith('/')) return null

        val segments = raw.split('/')
        if (segments.isEmpty()) return null
        for (segment in segments) {
            if (segment.isEmpty() || segment == "." || segment == "..") return null
        }
        return segments
    }

    /**
     * Walks [relativePath] directly inside [rootDir] without following symlinks at any segment.
     * Returns null if the path is invalid, crosses a symlink, or does not point to a bounded regular file.
     */
    fun resolveRegularFileNoFollow(
        rootDir: File,
        relativePath: String,
        maxBytes: Long = MAX_RESOURCE_FILE_BYTES,
    ): Path? {
        val segments = normalizeRelativePath(relativePath) ?: return null
        val rootPath = rootDir.toPath()
        if (!Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(rootPath)) {
            return null
        }

        var current = rootPath
        for (index in segments.indices) {
            current = current.resolve(segments[index])
            if (Files.isSymbolicLink(current)) {
                return null
            }
            val isLast = index == segments.lastIndex
            if (isLast) {
                if (!Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS)) return null
            } else {
                if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) return null
            }
        }

        val size = runCatching { Files.size(current) }.getOrNull() ?: return null
        if (size < 0L || size > maxBytes) return null
        return current
    }

    /**
     * Opens [path] with [LinkOption.NOFOLLOW_LINKS], falling back only if the platform file system
     * does not support `O_NOFOLLOW` via NIO after symlink checks have already passed.
     */
    fun openNoFollow(path: Path): InputStream {
        require(!Files.isSymbolicLink(path)) { "Refusing to open symbolic link: $path" }
        return try {
            Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
        } catch (_: UnsupportedOperationException) {
            require(!Files.isSymbolicLink(path)) { "Refusing to open symbolic link: $path" }
            Files.newInputStream(path)
        }
    }
}
