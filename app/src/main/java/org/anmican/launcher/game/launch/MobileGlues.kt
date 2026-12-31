/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import android.content.pm.PackageManager
import android.os.Parcelable
import java.io.File
import kotlinx.parcelize.Parcelize
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R

@Parcelize
internal data class GlRenderer(val gl: String, val egl: String) : Parcelable

internal object MobileGlues {
    const val RELEASES = "https://github.com/MobileGL-Dev/MobileGlues-release/releases"
    private const val PACKAGE = "com.fcl.plugin.mobileglues"
    // Signing certificate of the official 2.0.1.1 APK. The library runs in our game process.
    private val certificate = "324f4efaff81632373dec9bc714a904b64740249410b551b61805340e42ff5d5".hexToByteArray()
    private val libraryName = Regex("""lib[A-Za-z0-9_.+-]+\.so""")

    fun resolve(packages: PackageManager): GlRenderer {
        val app = try {
            packages.getApplicationInfo(PACKAGE, PackageManager.GET_META_DATA)
        } catch (_: PackageManager.NameNotFoundException) {
            throw InvalidState(R.string.mobileglues_missing)
        }
        if (!packages.hasSigningCertificate(PACKAGE, certificate, PackageManager.CERT_INPUT_SHA256)) {
            throw InvalidState(R.string.mobileglues_untrusted)
        }
        val metadata = app.metaData
        if (!app.enabled || metadata?.getBoolean("fclPlugin") != true) {
            throw InvalidState(R.string.mobileglues_incompatible)
        }
        return parseRenderer(app.nativeLibraryDir, metadata.getString("renderer"))
            ?: throw InvalidState(R.string.mobileglues_incompatible)
    }

    // FCL V1 uses name:GL:EGL. Android extracts the plugin's libraries at install time.
    internal fun parseRenderer(directory: String?, declaration: String?): GlRenderer? {
        if (directory.isNullOrBlank()) return null
        val parts = declaration?.split(':') ?: return null
        if (parts.size != 3 || parts[0] != "MobileGlues") return null
        fun library(name: String): String? {
            if (!libraryName.matches(name)) return null
            return File(directory, name).takeIf { it.isFile && it.canRead() }?.absolutePath
        }
        return GlRenderer(library(parts[1]) ?: return null, library(parts[2]) ?: return null)
    }
}
