/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.jre

import java.nio.file.Files
import java.nio.file.Path

/** 已解包的 Android arm64 OpenJDK 目录，home 指向 release 文件所在目录。 */
class JreImage(
    val home: Path,
    internal val resolve: (Int, Array<out Any?>) -> String,
) {
    internal fun getString(id: Int, vararg args: Any?) = resolve(id, args)


    private val releaseFile = home.resolve("release")

    private val jvmPath: Path get() = home.resolve("lib/server/libjvm.so")
    internal val jliPath: Path get() = home.resolve("lib/libjli.so")
    val libraryDirectories: List<Path> get() = listOf(jvmPath.parent, jliPath.parent)
    fun requireValid(minimumJavaVersion: Int? = null): RuntimeReport =
        inspect(minimumJavaVersion).also { report ->
            check(report.ok) {
                report.problems.joinToString("; ") { it.code.toString() + ": " + it.detail }
            }
        }

    /** 启动前只核对 Java 主版本和两个入口库。 */
    fun requireLaunchable(minimumJavaVersion: Int? = null): JreRelease {
        val release = checkNotNull(readRelease()) { getString(R.string.jre_cannot_read_jre_release_file, home) }
        val major = checkNotNull(release.majorVersion) { getString(R.string.jre_cannot_read_jre_release_version, home) }
        check(minimumJavaVersion == null || major >= minimumJavaVersion) {
            getString(R.string.jre_java_required_found_java, minimumJavaVersion, major)
        }
        check(Files.isRegularFile(jvmPath)) { getString(R.string.jre_missing, jvmPath) }
        check(Files.isRegularFile(jliPath)) { getString(R.string.jre_missing_module, jliPath) }
        return release
    }

    fun readRelease(): JreRelease? {
        if (!Files.isRegularFile(releaseFile)) return null
        return try {
            JreRelease.parse(Files.newBufferedReader(releaseFile, Charsets.UTF_8).use { it.readText() })
        } catch (_: java.io.IOException) {
            null
        }
    }

    /** 遍历目录，检查必要文件、模块和 .so 的 ELF 头。 */
    fun inspect(minimumJavaVersion: Int? = null): RuntimeReport {
        require(minimumJavaVersion == null || minimumJavaVersion > 0)
        val problems = mutableListOf<RuntimeProblem>()
        val notes = mutableListOf<String>()

        if (!Files.isRegularFile(releaseFile)) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.RELEASE_MISSING,
                getString(R.string.jre_release_file_missing, releaseFile),
            )
            return RuntimeReport(home, null, problems, notes, minimumJavaVersion)
        }

        val info = readRelease()
        val major = info?.majorVersion
        if (info == null || major == null) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.RELEASE_UNREADABLE,
                getString(R.string.jre_cannot_parse_java_version_from_release, releaseFile),
            )
            return RuntimeReport(home, info, problems, notes, minimumJavaVersion)
        }

        if (minimumJavaVersion != null && major < minimumJavaVersion) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.VERSION_TOO_OLD,
                "minimumJavaVersion=$minimumJavaVersion, actualJavaVersion=$major",
            )
        }

        if (!info.osArch.equals("aarch64", ignoreCase = true)) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.ARCH_MISMATCH,
                "Expected aarch64, found " + info.osArch
            )
        }

        run {
            val osName = info.osName
            if (!osName.equals("Linux", ignoreCase = true)) {
                problems += RuntimeProblem(
                    RuntimeProblem.Code.NOT_LINUX,
                    getString(R.string.jre_unsupported_os, osName),
                )
            }
        }

        if (!Files.isRegularFile(jvmPath)) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.JVM_LIBRARY_MISSING,
                getString(R.string.jre_missing_jvm),
            )
        }
        if (!Files.isRegularFile(jliPath)) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.JLI_LIBRARY_MISSING,
                getString(R.string.jre_missing_lib_libjli_so)
            )
        }

        try {
            for (relative in REQUIRED_FILES) {
                val file = home.resolve(relative)
                if (!Files.isRegularFile(file) || Files.size(file) == 0L) {
                    problems += RuntimeProblem(
                        RuntimeProblem.Code.FILE_MISSING,
                        getString(R.string.jre_required_file_missing_or_empty, relative)
                    )
                }
            }
            Files.walk(home).use { paths ->
                paths.filter { it.toString().endsWith(".so") }.forEach { file ->
                    val header = ByteArray(20)
                    val valid =
                        Files.isRegularFile(file) && Files.newInputStream(file).use { input ->
                            var offset = 0
                            while (offset < header.size) {
                                val count = input.read(header, offset, header.size - offset)
                                if (count < 0) break
                                offset += count
                            }
                            offset == header.size && header[0] == 0x7f.toByte() &&
                                    header[1] == 'E'.code.toByte() && header[2] == 'L'.code.toByte() &&
                                    header[3] == 'F'.code.toByte() && header[4] == 2.toByte() &&
                                    header[5] == 1.toByte() && header[18] == 183.toByte() && header[19] == 0.toByte()
                        }
                    if (!valid) problems += RuntimeProblem(
                        RuntimeProblem.Code.INVALID_LIBRARY,
                        getString(R.string.jre_invalid_arm64_elf) + home.relativize(file)
                    )
                }
            }
        } catch (error: java.io.IOException) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.IO_ERROR,
                error.message ?: error.toString()
            )
        } catch (error: java.io.UncheckedIOException) {
            problems += RuntimeProblem(
                RuntimeProblem.Code.IO_ERROR,
                error.cause?.message ?: error.toString()
            )
        }

        val modules = info.modules
        if (modules.isNotEmpty()) {
            if (HARD_MODULES.any { it !in modules }) {
                problems += RuntimeProblem(
                    RuntimeProblem.Code.MODULES_MISSING,
                    getString(R.string.jre_module_list_lacks_runtime_is_incomplete, HARD_MODULES.joinToString("/")),
                )
            }
            val missing = RECOMMENDED_MODULES.filterNot { it in modules }
            if (missing.isNotEmpty()) {
                notes += getString(R.string.jre_missing_modules_some_features_will_fail, missing.joinToString(", "))
            }
        } else {
            notes += getString(R.string.jre_module_check_skipped)
        }

        return RuntimeReport(home, info, problems, notes, minimumJavaVersion)
    }

    companion object {
        internal val REQUIRED_FILES = listOf(
            "release", "lib/modules", "lib/libjava.so",
            "lib/jvm.cfg", "conf/security/java.security"
        )

        val HARD_MODULES = setOf("java.base")

        val RECOMMENDED_MODULES = setOf(
            "java.desktop",
            "java.management",
            "java.naming",
            "java.instrument",
            "java.net.http",
            "jdk.unsupported",
            "jdk.zipfs",
            "jdk.crypto.ec",
            "jdk.localedata",
            "jdk.charsets",
        )
    }
}

/** 从 OpenJDK 的 release 文件读取的字段。 */
data class JreRelease(
    val javaVersion: String? = null,
    val osArch: String? = null,
    val osName: String? = null,
    val modules: Set<String> = emptySet(),
) {

    val majorVersion: Int?
        get() = javaVersion?.let(::javaMajorVersion)

    companion object {

        fun parse(text: String): JreRelease {
            val fields = HashMap<String, String>()
            for (raw in text.split('\n')) {
                val line = raw.trim().removeSuffix("\r").trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim()
                var value = line.substring(eq + 1).trim()
                if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length - 1)
                }
                if (key.isNotEmpty()) fields[key] = value
            }
            return JreRelease(
                javaVersion = fields["JAVA_VERSION"],
                osArch = fields["OS_ARCH"],
                osName = fields["OS_NAME"],
                modules = fields["MODULES"]?.split(' ')?.filter { it.isNotBlank() }?.toSet()
                    ?: emptySet(),
            )
        }
    }
}

data class RuntimeProblem(val code: Code, val detail: String) {
    enum class Code {
        RELEASE_MISSING,
        RELEASE_UNREADABLE,
        FILE_MISSING,
        INVALID_LIBRARY,
        IO_ERROR,
        JLI_LIBRARY_MISSING,
        VERSION_TOO_OLD,
        ARCH_MISMATCH,
        NOT_LINUX,
        JVM_LIBRARY_MISSING,
        MODULES_MISSING,
    }
}

/** problems 中的条目会导致检查失败，notes 记录缺少的可选模块等提示。 */
data class RuntimeReport(
    val home: Path,
    val info: JreRelease?,
    val problems: List<RuntimeProblem>,
    val notes: List<String>,
    val minimumJavaVersion: Int? = null,
) {
    val ok: Boolean get() = problems.isEmpty()

}

internal fun javaMajorVersion(version: String): Int? =
    version.trim().split('.', '_', '-', '+').firstOrNull { it.isNotEmpty() }?.toIntOrNull()
