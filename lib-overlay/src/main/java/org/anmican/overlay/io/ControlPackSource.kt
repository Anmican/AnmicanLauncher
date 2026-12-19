/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.io

import android.content.res.AssetManager
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption

const val DEFAULT_CONTROL_LAYOUT_ASSET_DIR = "default_control_layout"

/**
 * Uniform read-only source for an ACL control package, whether stored as a filesystem directory
 * or bundled inside APK assets.
 */
interface ControlPackSource {
    fun listFiles(): List<String>

    fun open(relativePath: String, maxBytes: Long = LayoutResourcePath.MAX_RESOURCE_FILE_BYTES): InputStream?
}

/**
 * Filesystem-backed [ControlPackSource] that skips and refuses to follow symbolic links.
 */
class DirectoryControlPackSource(
    val rootDir: File,
) : ControlPackSource {
    override fun listFiles(): List<String> {
        val rootPath = rootDir.toPath()
        if (!Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(rootPath)) {
            return emptyList()
        }
        val collected = mutableListOf<String>()
        fun walk(dir: File, prefix: String) {
            val children = dir.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                val p = child.toPath()
                if (Files.isSymbolicLink(p)) continue
                val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    walk(child, rel)
                } else if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    collected += rel
                }
            }
        }
        walk(rootDir, "")
        return collected
    }

    override fun open(relativePath: String, maxBytes: Long): InputStream? {
        val path = LayoutResourcePath.resolveRegularFileNoFollow(rootDir, relativePath, maxBytes) ?: return null
        return runCatching { LayoutResourcePath.openNoFollow(path) }.getOrNull()
    }
}

/**
 * APK [AssetManager]-backed [ControlPackSource] for bundled control packages.
 */
class AssetControlPackSource(
    private val assetManager: AssetManager,
    private val assetSubDir: String,
) : ControlPackSource {
    override fun listFiles(): List<String> {
        val collected = mutableListOf<String>()
        fun walk(subPath: String, prefix: String) {
            val entries = runCatching { assetManager.list(subPath) }.getOrNull()?.sorted() ?: return
            for (name in entries) {
                val full = if (subPath.isEmpty()) name else "$subPath/$name"
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                val children = runCatching { assetManager.list(full) }.getOrNull()
                if (!children.isNullOrEmpty()) {
                    walk(full, rel)
                } else {
                    collected += rel
                }
            }
        }
        walk(assetSubDir, "")
        return collected
    }

    override fun open(relativePath: String, maxBytes: Long): InputStream? {
        val segments = LayoutResourcePath.normalizeRelativePath(relativePath) ?: return null
        val normalized = segments.joinToString("/")
        return runCatching { assetManager.open("$assetSubDir/$normalized") }.getOrNull()
    }
}
