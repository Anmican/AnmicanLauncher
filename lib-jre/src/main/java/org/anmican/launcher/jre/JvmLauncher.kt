/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.jre

import android.system.ErrnoException
import android.system.Os
import java.nio.file.Files
import java.nio.file.Path

/** argv 包含程序名和完整的 Java 命令行参数。 */
data class JvmLaunchRequest(
    val workingDirectory: Path,
    val temporaryDirectory: Path,
    val argv: List<String>,
    val linkerNamespace: Long,
)

/** 在独立进程的后台线程调用。启动结束后由调用方退出进程。 */
object JvmLauncher {
    init {
        System.loadLibrary("anmican_jre")
    }

    /** 返回 JLI_Launch 的退出码。 */
    fun launch(runtime: JreImage, request: JvmLaunchRequest): Int {
        val version = requireNotNull(runtime.requireLaunchable().javaVersion)
        require(request.linkerNamespace != 0L) { Messages.createLinkerNamespaceFirst }
        require(request.argv.isNotEmpty() && request.argv.first().isNotBlank()) { Messages.missingArgv0 }
        require(request.argv.none { '\u0000' in it }) { Messages.launchArgumentContainsNul }
        require(Files.isDirectory(request.workingDirectory)) { Messages.workingDirectoryMissing }
        Files.createDirectories(request.temporaryDirectory)
        processJvmUse.claim("launch " + runtime.home)
        return launchPrepared(runtime, version, request)
    }

    internal fun launchPrepared(runtime: JreImage, version: String, request: JvmLaunchRequest): Int {
        val home = runtime.home.toAbsolutePath().normalize()
        val tmp = request.temporaryDirectory.toAbsolutePath().normalize().toString()
        val bin = home.resolve("bin").toString()
        val oldPath = Os.getenv("PATH")
        try {
            Os.setenv("JAVA_HOME", home.toString(), true)
            Os.setenv("HOME", tmp, true)
            Os.setenv("TMPDIR", tmp, true)
            Os.setenv("PATH", if (oldPath == null) bin else "$bin:$oldPath", true)
        } catch (error: ErrnoException) {
            throw JvmFailure("environment", error.errno, error.message ?: error.toString())
        }
        return nativeLaunch(
            request.workingDirectory.toAbsolutePath().normalize().toString(),
            runtime.jliPath.toAbsolutePath().normalize().toString(),
            version, request.argv.toTypedArray(), request.linkerNamespace
        )
    }

    private external fun nativeLaunch(
        workingDirectory: String,
        jliPath: String, version: String, argv: Array<String>, namespace: Long
    ): Int
}

class JvmFailure(val stage: String, val code: Int, detail: String) :
    IllegalStateException("[$stage, code=$code] $detail")

/** 探测和启动共用一次执行机会。claim 成功后，重试需要新进程。 */
internal class JvmProcessUse {
    private var owner: String? = null

    @Synchronized
    fun claim(description: String) {
        check(owner == null) { Messages.processAlreadyUsed(owner) }
        owner = description
    }
}

internal val processJvmUse = JvmProcessUse()
