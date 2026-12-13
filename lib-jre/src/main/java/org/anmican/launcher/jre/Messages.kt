/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.jre

import java.util.Locale

internal object Messages {
    // Resolve on access so existing screens and background tasks can follow locale changes.
    private val chinese get() = Locale.getDefault().language == "zh"

    val extractionDirectoryMissing: String get() =
        if (chinese) "解包目标目录不存在"
        else "Extraction directory missing"

    val invalidJreRoot: String get() =
        if (chinese) "压缩包中未找到唯一的 JRE 根目录"
        else "Expected a single JRE root in archive"

    val conflictingArchivePaths: String get() =
        if (chinese) "压缩包路径冲突"
        else "Conflicting archive paths"

    val tooManyFilesInJreArchive: String get() =
        if (chinese) "JRE 压缩包文件过多"
        else "Too many files in JRE archive"

    val archivePathOutsideDestination: String get() =
        if (chinese) "压缩包路径越界"
        else "Archive path outside destination"

    fun duplicateArchiveFile(value: Any?): String =
        if (chinese) "压缩包含重复文件：$value"
        else "Duplicate archive file: $value"

    val archiveLinkOutsideDestination: String get() =
        if (chinese) "压缩包链接越界"
        else "Archive link outside destination"

    fun extracting(value: Any?): String =
        if (chinese) "正在解压：$value"
        else "Extracting: $value"

    val extractedJreExceedsSizeLimit: String get() =
        if (chinese) "JRE 压缩包展开后超过允许大小"
        else "Extracted JRE exceeds size limit"

    fun unsupportedArchiveEntry(value: Any?): String =
        if (chinese) "不支持的压缩包条目：$value"
        else "Unsupported archive entry: $value"

    val unresolvedLinksInJreArchive: String get() =
        if (chinese) "JRE 压缩包包含无法解析的链接"
        else "Unresolved links in JRE archive"

    val unsupportedJreArchive: String get() =
        if (chinese) "不支持的 JRE 压缩格式，请选择 tar.xz 或 tar.zst 包。"
        else "Unsupported JRE archive. Choose tar.xz or tar.zst."

    val invalidArchivePath: String get() =
        if (chinese) "压缩包包含无效路径"
        else "Invalid archive path"

    fun cannotReadJreReleaseFile(value: Any?): String =
        if (chinese) "无法读取 JRE release 文件：$value"
        else "Cannot read JRE release file: $value"

    fun cannotReadJreReleaseVersion(value: Any?): String =
        if (chinese) "无法读取 JRE release 版本：$value"
        else "Cannot read JRE release version: $value"

    fun javaRequiredFoundJava(arg1: Any?, arg2: Any?): String =
        if (chinese) "需要 Java $arg1，实际为 Java $arg2"
        else "Java $arg1 required, found Java $arg2"

    fun missing(value: Any?): String =
        if (chinese) "缺少 $value"
        else "Missing $value"

    fun missingModule(value: Any?): String =
        if (chinese) "缺少 $value"
        else "Missing $value"

    fun releaseFileMissing(value: Any?): String =
        if (chinese) "根目录没有 release 文件：$value 不是一份 JDK 运行时"
        else "No release file at root: $value is not a JDK runtime"

    fun cannotParseJavaVersionFromRelease(value: Any?): String =
        if (chinese) "release 无法解析出 JAVA_VERSION：$value"
        else "Cannot parse JAVA_VERSION from release: $value"

    fun unsupportedOs(value: Any?): String =
        if (chinese) "OS_NAME=$value：Android 上能跑的是 Linux 系构建"
        else "OS_NAME=$value. Android requires a Linux build."

    val missingJvm: String get() =
        if (chinese) "找不到 lib/server/libjvm.so：解包可能不完整，或者这只是一份 JRE 工具目录"
        else "Missing lib/server/libjvm.so. Check the extraction and runtime package."

    val missingLibLibjliSo: String get() =
        if (chinese) "缺少 lib/libjli.so"
        else "Missing lib/libjli.so"

    fun requiredFileMissingOrEmpty(value: Any?): String =
        if (chinese) "必要文件缺失或为空：$value"
        else "Required file missing or empty: $value"

    val invalidArm64Elf: String get() =
        if (chinese) "不是有效的 arm64 ELF："
        else "Invalid ARM64 ELF: "

    fun moduleListLacksRuntimeIsIncomplete(value: Any?): String =
        if (chinese) "release 列了模块但没有 $value：这份运行时必然是坏的"
        else "Module list lacks $value. Runtime is incomplete."

    fun missingModulesSomeFeaturesWillFail(value: Any?): String =
        if (chinese) "缺少这些模块（能跑，但相关功能会失败）：$value"
        else "Missing modules (some features will fail): $value"

    val moduleCheckSkipped: String get() =
        if (chinese) "release 没有 MODULES 字段，跳过模块检查"
        else "No MODULES field in release. Skipping module check."

    val createLinkerNamespaceFirst: String get() =
        if (chinese) "必须先创建 linker 命名空间"
        else "Create linker namespace first"

    val missingArgv0: String get() =
        if (chinese) "缺少 argv[0]"
        else "Missing argv[0]"

    val launchArgumentContainsNul: String get() =
        if (chinese) "启动参数包含 NUL"
        else "Launch argument contains NUL"

    val workingDirectoryMissing: String get() =
        if (chinese) "工作目录不存在"
        else "Working directory missing"

    fun processAlreadyUsed(value: Any?): String =
        if (chinese) "本进程已经用于 $value；请结束进程后重试"
        else "Process already used for $value. End this process and retry."

    val jvmArgumentContainsNul: String get() =
        if (chinese) "JVM 参数包含 NUL"
        else "JVM argument contains NUL"

    val javaVersionFailed: String get() =
        if (chinese) "java -version 执行失败"
        else "java -version failed"

    fun cannotParseJavaVersionOutput(value: Any?): String =
        if (chinese) "无法从 java -version 输出读取版本：$value"
        else "Cannot parse java -version output: $value"

    fun jvmVersionDiffersFromRelease(value: Any?): String =
        if (chinese) "实际 JVM 版本 $value 与 release 不一致"
        else "JVM version $value differs from release"
}
