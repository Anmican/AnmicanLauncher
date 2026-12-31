/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import java.nio.file.Files
import java.nio.file.Path
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R

/** Only JNI libraries checked by HotSpot need a regular file. The ELF stays in the APK. */
internal object NativeBridge {
    fun root(context: Context): Path =
        Files.createDirectories(context.codeCacheDir.toPath().resolve("native-bridge")).toRealPath()

    fun apkRoot(context: Context) = "${context.applicationInfo.sourceDir}!/assets/natives/"

    fun direct(context: Context, path: String): String {
        try {
            context.assets.openFd("natives/$path").close()
        } catch (e: java.io.FileNotFoundException) {
            throw InvalidState(R.string.apk_missing, "assets/natives/$path")
        }
        return apkRoot(context) + path
    }

    fun marker(context: Context, path: String): Path {
        direct(context, path)
        val file = root(context).resolve(path)
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) Files.createFile(file)
        return file
    }
}
