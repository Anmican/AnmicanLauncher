/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.jre

import android.system.Os
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path

data class JvmProbeResult(val javaVersion: String)

/** 在独立进程中运行 java -version。超时和进程退出由调用方处理。 */
object JvmProbe {
    fun check(
        runtime: JreImage,
        temporaryDirectory: Path,
        linkerNamespace: Long,
        options: List<String> = emptyList(),
    ): JvmProbeResult {
        val report = runtime.requireValid()
        require(linkerNamespace != 0L) { runtime.getString(R.string.jre_create_linker_namespace_first) }
        require(options.none { '\u0000' in it }) { runtime.getString(R.string.jre_jvm_argument_contains_nul) }
        Files.createDirectories(temporaryDirectory)
        processJvmUse.claim("probe " + runtime.home)
        val home = runtime.home.toAbsolutePath().normalize().toString()
        val tmp = temporaryDirectory.toAbsolutePath().normalize().toString()
        val argv = listOf(
            "java",
            "-Djava.home=$home",
            "-Djava.io.tmpdir=$tmp",
            "-Djava.awt.headless=true",
            "-XX:-UseTransparentHugePages",
            "-XX:-UseLargePages",
            "-Xmx256m"
        ) +
                options + "-version"
        val output = Files.createTempFile(temporaryDirectory, "java-version-", ".txt")
        val version = try {
            val status = FileOutputStream(output.toFile()).use { stream ->
                val previous = Os.dup(FileDescriptor.err)
                try {
                    Os.dup2(stream.fd, 2)
                    JvmLauncher.launchPrepared(
                        runtime, report.info!!.javaVersion!!,
                        JvmLaunchRequest(temporaryDirectory, temporaryDirectory, argv, linkerNamespace)
                    )
                } finally {
                    try {
                        Os.dup2(previous, 2)
                    } finally {
                        Os.close(previous)
                    }
                }
            }
            val text = Files.newBufferedReader(output).use { reader ->
                reader.lineSequence().take(64).joinToString("\n")
            }
            if (status != 0) throw JvmFailure(
                "java-version",
                status,
                text.ifBlank { runtime.getString(R.string.jre_java_version_failed) })
            VERSION_LINE.find(text)?.groupValues?.get(1)
                ?: throw JvmFailure("read-version", -1, runtime.getString(R.string.jre_cannot_parse_java_version_output, text))
        } finally {
            Files.deleteIfExists(output)
        }
        val actual = javaMajorVersion(version)
        if (actual != report.info?.majorVersion) throw JvmFailure(
            "version", -1,
            runtime.getString(R.string.jre_jvm_version_differs_from_release, version)
        )
        return JvmProbeResult(version)
    }

    private val VERSION_LINE = Regex("""(?m)^(?:openjdk|java) version "([^"]+)"""")
}
