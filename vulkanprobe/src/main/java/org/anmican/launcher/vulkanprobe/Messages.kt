/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.vulkanprobe

import java.util.Locale

internal object Messages {
    // Resolve on access so existing screens and background tasks can follow locale changes.
    private val chinese get() = Locale.getDefault().language == "zh"

    val probeTitle: String get() =
        if (chinese) "Anmican VulkanProbe · 安装前环境检测"
        else "Anmican VulkanProbe · Compatibility check"

    val systemDriverHint: String get() =
        if (chinese) "先检测系统驱动，再按需检测其他驱动。这里仅采集 Vulkan 能力，启动器会在游戏启动前根据 Minecraft 版本检查兼容性。"
        else "Check the system driver first, then try other drivers as needed. This tool reports Vulkan capabilities. The launcher checks compatibility with your Minecraft version before launch."

    val checkSystemDriver: String get() =
        if (chinese) "检测系统驱动"
        else "Check system driver"

    val checkBundledTurnipSelectGpusOnly: String get() =
        if (chinese) "检测随包 Turnip（不适用于所有 GPU）"
        else "Check bundled Turnip (select GPUs only)"

    val chooseAndCheckAnotherSo: String get() =
        if (chinese) "选择其他驱动 .so 并检测"
        else "Choose and check another .so"

    val customDriverHint: String get() =
        if (chinese) "其他驱动需为 arm64 单个 .so；需要私有依赖库或厂商专用加载机制的驱动可能不适用当前加载器。"
        else "Choose a single ARM64 .so. Drivers requiring private dependencies or vendor-specific loading may fail."

    val copyReport: String get() =
        if (chinese) "复制检测报告"
        else "Copy report"

    val reportCopied: String get() =
        if (chinese) "报告已复制"
        else "Report copied"

    val checkingHint: String get() =
        if (chinese) "正在检测；如果进程异常退出，将在返回后标记为中断。"
        else "Checking… An unexpected exit will be marked as interrupted when you return."

    val interruptedCheck: String get() =
        if (chinese) "\n检测进程崩溃或被终止，未获得完整结论。原生错误请查看 logcat / tombstone；不能据此判定设备不支持 Vulkan。"
        else "\nCheck process crashed or stopped. Results are incomplete. Check logcat or tombstones for native errors. Vulkan support remains undetermined."

    val noReportYet: String get() =
        if (chinese) "尚无检测报告。"
        else "No report yet."

    fun checkingDriver(value: Any?): String =
        if (chinese) "正在检测：$value\n完成后自动返回。返回键可中止本次检测。"
        else "Checking $value\nReturns automatically when done. Press Back to cancel."

    val selectedVulkanDriver: String get() =
        if (chinese) "所选 Vulkan 驱动"
        else "Selected Vulkan driver"

    val noDriverFileSelected: String get() =
        if (chinese) "没有选择驱动文件"
        else "No driver file selected"

    val importLabel: String get() =
        if (chinese) "导入"
        else "Import"

    val unknown: String get() =
        if (chinese) "未知"
        else "Unknown"

    fun driverSource(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "$arg1\n来源：$arg2\nSO SHA-256: $arg3\n"
        else "$arg1\nSource: $arg2\nSO SHA-256: $arg3\n"

    val loadAndCheck: String get() =
        if (chinese) "加载并检测"
        else "Load and check"

    val driverChanged: String get() =
        if (chinese) "Vulkan 驱动文件已变更，请重新确认后再检测"
        else "Driver file changed. Confirm again before checking."

    fun unknownCheckMode(value: Any?): String =
        if (chinese) "未知检测模式：$value"
        else "Unknown check mode: $value"

    val driverOperationCanceled: String get() =
        if (chinese) "已取消驱动操作。"
        else "Driver operation canceled."

    val checkFailed: String get() =
        if (chinese) "检测失败"
        else "Check failed"

    fun checkFailedIncompleteResults(value: Any?): String =
        if (chinese) "检测失败，未获得完整能力结论：\n$value"
        else "Check failed. Incomplete results:\n$value"

    val unknownVulkanDriver: String get() =
        if (chinese) "未知 Vulkan 驱动"
        else "Unknown Vulkan driver"

    fun driverWarning(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "$arg1\nSHA-256: $arg2\n\n此驱动可能有风险。是否继续$arg3？"
        else "$arg1\nSHA-256: $arg2\n\nThis driver may be unsafe. Continue with “$arg3”?"

    val acceptRiskAndContinue: String get() =
        if (chinese) "无视风险并继续"
        else "Accept risk and continue"

    val cancel: String get() =
        if (chinese) "取消"
        else "Cancel"

    val driverAlreadyExists: String get() =
        if (chinese) "目标驱动已存在"
        else "Driver already exists"

    val systemDriver: String get() =
        if (chinese) "设备系统驱动"
        else "System driver"

    val bundledTurnipDriver: String get() =
        if (chinese) "随包 Turnip 候选驱动"
        else "Bundled Turnip driver"

    val manuallySelectedDriver: String get() =
        if (chinese) "手动选择的候选驱动"
        else "Manually selected driver"
}
