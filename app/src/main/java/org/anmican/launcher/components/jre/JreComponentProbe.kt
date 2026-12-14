/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import android.content.Context
import java.nio.file.Files
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.components.common.ProbeRecord
import org.anmican.launcher.components.common.probe.ProbeRequest
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.jre.JvmProbe
import org.anmican.launcher.jre.JvmProbeResult
import org.anmican.launcher.linkernsbypass.LinkerNamespace

/** Called only in the disposable component probe process. */
internal object JreComponentProbe {
    private var lease: AutoCloseable? = null

    fun run(context: Context, id: String): JvmProbeResult {
        check(lease == null)
        val storage = (context.applicationContext as AnmicanApplication).jreStorage
        val jre = storage.image(id)
        // A disposable probe process can still have JRE libraries loaded after the result.
        lease = storage.acquireUse(jre)
        if (Files.exists(jre.home.resolve(".importing")))
            throw InvalidState(R.string.jre_import_incomplete)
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

internal fun JvmProbeResult.toPayload() = buildJsonObject { put("javaVersion", javaVersion) }

internal val ProbeRecord.probedJavaVersion: String?
    get() = (payload["javaVersion"] as? JsonPrimitive)?.takeIf { it.isString }?.content

@Parcelize
internal data class JreProbeRequest(val id: String) : ProbeRequest {
    override fun execute(context: Context) =
        JreComponentProbe.run(context, id).toPayload()
}
