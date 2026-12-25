/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.content.Context
import java.nio.file.Files
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.components.IMPORTING_MARKER
import org.anmican.launcher.components.probe.ProbeRequest
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.jre.JvmProbe
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.linkernsbypass.LinkerNamespace

/** Called only in the disposable component probe process. */
internal object JreComponentProbe {
    fun run(context: Context, id: String): JvmProbeResult {
        val storage = (context.applicationContext as AnmicanApplication).jreStorage
        val jre = storage.image(id)
        if (Files.exists(jre.home.resolve(IMPORTING_MARKER))) {
            throw InvalidState(R.string.jre_import_incomplete)
        }
        val apkLibraryDir =
            NativeLibraries.directPath(context, "libc++_shared.so").substringBeforeLast('/')
        val namespace = LinkerNamespace.create(
            "anmican-jre-probe",
            LinkerNamespace.Type.SHARED,
            jre.libraryDirectories.map {
                it.toAbsolutePath().normalize().toString()
            } + apkLibraryDir,
        )
        return JvmProbe.check(jre, context.cacheDir.toPath().resolve("probe-jvm"), namespace.handle)
    }
}

internal fun JvmProbeResult.toPayload(): JsonObject = buildJsonObject { put("javaVersion", javaVersion) }

internal val JsonObject.probedJavaVersion: String?
    get() = (this["javaVersion"] as? JsonPrimitive)?.takeIf { it.isString }?.content

@Parcelize
internal data class JreProbeRequest(val id: String) : ProbeRequest {
    override fun execute(context: Context) =
        JreComponentProbe.run(context, id).toPayload()
}
