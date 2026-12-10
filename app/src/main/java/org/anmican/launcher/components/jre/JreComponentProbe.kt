/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import org.anmican.launcher.jre.JvmProbe

import kotlinx.parcelize.Parcelize
import org.anmican.launcher.components.common.probe.ProbeRequest
import org.anmican.launcher.components.common.probe.ProbeResult
import org.anmican.launcher.components.common.ProbeOutcome
import android.content.Context
import java.nio.file.Files
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.linkernsbypass.LinkerNamespace

/** Called only in the disposable component probe process. */
internal object JreComponentProbe {
    private var lease: AutoCloseable? = null

    fun run(context: Context, id: String): String {
        check(lease == null)
        val storage = (context.applicationContext as AnmicanApplication).jreStorage
        val jre = storage.image(id)
        // A disposable probe process can still have JRE libraries loaded after the result.
        lease = storage.acquireUse(jre)
        check(!Files.exists(jre.home.resolve(".importing"))) { "JRE 导入未完成" }
        val apkLibraryDir =
            NativeLibraries.directPath(context, "libc++_shared.so").substringBeforeLast('/')
        val namespace = LinkerNamespace.create(
            "anmican-jre-probe",
            LinkerNamespace.Type.SHARED,
            jre.libraryDirectories.map {
                it.toAbsolutePath().normalize().toString()
            } + apkLibraryDir,
        )
        val result =
            JvmProbe.check(jre, context.cacheDir.toPath().resolve("probe-jvm"), namespace.handle)
        return "JVM 启动成功，Java " + result.javaVersion
    }
}

@Parcelize
internal data class JreProbeRequest(val id: String) : ProbeRequest {
    override fun execute(context: Context) =
        ProbeResult(ProbeOutcome.PASSED, JreComponentProbe.run(context, id))
}
