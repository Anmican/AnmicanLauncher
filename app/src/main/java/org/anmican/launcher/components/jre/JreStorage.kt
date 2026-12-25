/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.IMPORTING_MARKER
import org.anmican.launcher.components.createDirectoryAtomically
import org.anmican.launcher.components.deleteTree
import org.anmican.launcher.jre.JreArchive
import org.anmican.launcher.jre.JreImage
import org.anmican.launcher.resolveString

/** Resolves both read-only bundled JREs (in `noBackupFilesDir/bundled/jre`) and user-imported JREs (`filesDir/components/jre`). */
internal class JreStorage(
    val userRoot: Path,
    val bundledRoot: Path,
) {
    fun image(id: String): JreImage {
        val path = pathFor(id)
        return JreImage(path, resolveString)
    }

    fun bundledImage(name: String): JreImage {
        if (!isValidSegment(name)) throw InvalidInput(R.string.invalid_jre_name)
        return JreImage(bundledRoot.resolve(name), resolveString)
    }

    fun checkForLaunch(id: String, minimumJavaVersion: Int) {
        val image = image(id)
        check(!Files.exists(image.home.resolve(IMPORTING_MARKER), NOFOLLOW_LINKS)) {
            appString(R.string.jre_import_incomplete)
        }
        image.requireLaunchable(minimumJavaVersion)
    }

    fun unpackInto(target: Path, input: InputStream, progress: (String) -> Unit = {}): JreImage {
        createDirectoryAtomically(target) { destination ->
            JreArchive.unpackInto(input, destination, resolveString, progress)
        }
        return JreImage(target, resolveString)
    }

    fun importUserArchive(input: InputStream, id: String, progress: (String) -> Unit = {}): JreImage {
        if (!isValidSegment(id)) throw InvalidInput(R.string.invalid_jre_name)
        return unpackInto(userRoot.resolve(id), input, progress)
    }

    fun removeUser(id: String) {
        if (!isValidSegment(id)) throw InvalidInput(R.string.invalid_jre_name)
        deleteTree(userRoot.resolve(id))
    }

    fun isBundledHealthy(name: String): Boolean {
        if (!isValidSegment(name)) return false
        val home = bundledRoot.resolve(name)
        if (!Files.isDirectory(home, NOFOLLOW_LINKS) || Files.exists(home.resolve(IMPORTING_MARKER), NOFOLLOW_LINKS)) {
            return false
        }
        return runCatching { JreImage(home, resolveString).requireValid() }.isSuccess
    }

    private fun pathFor(id: String): Path {
        return if (id.startsWith(BUNDLED_PREFIX)) {
            val name = id.removePrefix(BUNDLED_PREFIX)
            if (!isValidSegment(name)) throw InvalidInput(R.string.invalid_jre_name)
            bundledRoot.resolve(name)
        } else {
            if (!isValidSegment(id)) throw InvalidInput(R.string.invalid_jre_name)
            userRoot.resolve(id)
        }
    }

    companion object {
        const val BUNDLED_PREFIX = "bundled:"

        fun bundledId(assetId: String): String = "$BUNDLED_PREFIX$assetId"

        internal fun isValidSegment(id: String): Boolean =
            id.isNotBlank() && id == id.trim() &&
                !id.startsWith('.') && !id.endsWith('.') &&
                id.none { it.isISOControl() || it in "<>:\"/\\|?*" } &&
                id.toByteArray(Charsets.UTF_8).size <= 200
    }
}
