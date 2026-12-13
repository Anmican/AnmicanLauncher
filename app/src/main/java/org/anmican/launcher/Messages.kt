/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import java.util.Locale

internal object Messages {
    // Resolve on access so existing screens and background tasks can follow locale changes.
    private val chinese get() = Locale.getDefault().language == "zh"

    val accountDoesNotExist: String get() =
        if (chinese) "此账号不存在"
        else "Account does not exist"

    val enterAValidPlayerName: String get() =
        if (chinese) "请输入有效的玩家名称"
        else "Enter a valid player name"

    val duplicateOfflineName: String get() =
        if (chinese) "已存在同名离线账号"
        else "An offline account with this name already exists"

    val offlineAccountMissing: String get() =
        if (chinese) "此离线账号已不存在"
        else "This offline account no longer exists"

    val credentialCleanupWillRetryOnStartup: String get() =
        if (chinese) "账号凭据清理未完成，下次启动重试"
        else "Credential cleanup will retry on startup"

    val originalAccountRequired: String get() =
        if (chinese) "请使用原先绑定的 Microsoft 账号重新登录"
        else "Sign in with the original Microsoft account"

    val refreshTokenMissing: String get() =
        if (chinese) "Microsoft 未提供续期凭据，请重新登录"
        else "Microsoft provided no refresh token. Sign in again."

    val accountRemoved: String get() =
        if (chinese) "此账号已移除"
        else "Account removed"

    val credentialsUnavailable: String get() =
        if (chinese) "Microsoft 登录凭据不可用，请在账号管理中重新登录"
        else "Microsoft credentials unavailable. Sign in again under Accounts."

    val minecraftProfileMismatch: String get() =
        if (chinese) "Minecraft 玩家身份不匹配，请重新登录"
        else "Minecraft profile mismatch. Sign in again."

    val microsoftSignIn: String get() =
        if (chinese) "Microsoft 登录"
        else "Microsoft sign-in"

    val authorizationExpired: String get() =
        if (chinese) "Microsoft 授权已失效，请重新登录"
        else "Microsoft authorization expired. Sign in again."

    val xboxSignIn: String get() =
        if (chinese) "Xbox 登录"
        else "Xbox sign-in"

    val xboxAuthorization: String get() =
        if (chinese) "Xbox 授权"
        else "Xbox authorization"

    val xboxProfileRequired: String get() =
        if (chinese) "此 Microsoft 账号还没有 Xbox 档案，请先到 Xbox 创建档案"
        else "Create an Xbox profile for this Microsoft account first."

    val xboxRegionUnavailable: String get() =
        if (chinese) "当前账号所在地区无法使用 Xbox 服务"
        else "Xbox services are unavailable in this account's region."

    val xboxChildRestrictions: String get() =
        if (chinese) "此 Xbox 儿童账号需要家庭组管理，或尚未获准访问"
        else "This Xbox child account requires family management or permission to play."

    val xboxPlayerInfoMissing: String get() =
        if (chinese) "Xbox 授权缺少玩家信息"
        else "Xbox authorization lacks player details"

    val xboxIdentityMismatch: String get() =
        if (chinese) "Xbox 登录返回了不同的玩家身份，请重试"
        else "Xbox returned a different player identity. Try again."

    val minecraftSignIn: String get() =
        if (chinese) "Minecraft 登录"
        else "Minecraft sign-in"

    val minecraftSignInForbidden: String get() =
        if (chinese) "Minecraft 服务拒绝了此应用的登录 (HTTP 403）"
        else "Minecraft rejected this app's sign-in (HTTP 403)"

    val minecraftEntitlementCheck: String get() =
        if (chinese) "检查 Minecraft 游玩权限"
        else "Minecraft entitlement check"

    val invalidMinecraftEntitlementResponse: String get() =
        if (chinese) "Minecraft 返回的游玩权限无效"
        else "Invalid Minecraft entitlement response"

    val minecraftAccessRequired: String get() =
        if (chinese) "此账号没有 Minecraft Java 版游玩权限"
        else "This account lacks access to Minecraft Java Edition"

    val minecraftProfileLookup: String get() =
        if (chinese) "读取 Minecraft 玩家档案"
        else "Minecraft profile lookup"

    val minecraftProfileMissing: String get() =
        if (chinese) "暂时找不到 Minecraft Java 版档案，请确认该账号已在 Minecraft 创建 Java 玩家档案"
        else "No Java Edition profile found. Make sure you have created one in Minecraft."

    val invalidMinecraftPlayerUuid: String get() =
        if (chinese) "Minecraft 返回了无效的玩家 UUID"
        else "Invalid Minecraft player UUID"

    fun failedHttp(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 失败 (HTTP $arg2）"
        else "$arg1 failed (HTTP $arg2)"

    fun unreadableResponseFrom(value: Any?): String =
        if (chinese) "$value 返回了无法读取的响应"
        else "Unreadable response from $value"

    fun networkError(value: Any?): String =
        if (chinese) "$value 时网络连接失败，请检查网络后重试"
        else "Network error during $value. Check your connection and try again."

    fun missingInformationInTheResponse(value: Any?): String =
        if (chinese) "$value 响应缺少必要信息"
        else "Missing information in the $value response"

    val cannotEncryptMicrosoftCredentials: String get() =
        if (chinese) "无法加密 Microsoft 登录凭据"
        else "Cannot encrypt Microsoft credentials"

    val microsoftCleanupPending: String get() =
        if (chinese) "Microsoft 凭据清理未完成，下次打开启动器时会重试"
        else "Microsoft credential cleanup will retry on startup"

    val invalidMicrosoftPlayerUuid: String get() =
        if (chinese) "Microsoft 玩家 UUID 无效"
        else "Invalid Microsoft player UUID"

    val microsoftSignInAlreadyInProgress: String get() =
        if (chinese) "已有 Microsoft 登录正在进行"
        else "Microsoft sign-in already in progress"

    val browserUnavailable: String get() =
        if (chinese) "没有可用的浏览器，无法打开 Microsoft 登录"
        else "No browser available for Microsoft sign-in"

    val signInTimeout: String get() =
        if (chinese) "Microsoft 登录超时，请重试"
        else "Microsoft sign-in timed out. Try again."

    val authorizationIncomplete: String get() =
        if (chinese) "Microsoft 未完成授权，请重试"
        else "Microsoft authorization incomplete. Try again."

    val signingCertificateMissing: String get() =
        if (chinese) "无法确定 Anmican Launcher 的签名证书"
        else "Cannot identify the Anmican Launcher signing certificate"

    val cannotRefreshVersionManifest: String get() =
        if (chinese) "无法刷新版本清单"
        else "Cannot refresh version manifest"

    val cannotReadComponent: String get() =
        if (chinese) "无法读取组件"
        else "Cannot read component"

    val pendingComponentOperation: String get() =
        if (chinese) "组件有未完成的操作"
        else "Pending component operation"

    val componentInitializationFailed: String get() =
        if (chinese) "组件初始化失败"
        else "Component initialization failed"

    val operationFailed: String get() =
        if (chinese) "操作失败"
        else "Operation failed"

    fun operationFailedWithReason(value: Any?): String =
        if (chinese) "操作失败：$value"
        else "Operation failed: $value"

    val previousCheckStillRunning: String get() =
        if (chinese) "上次检测进程未能退出，请重启启动器"
        else "Previous check process still running. Restart the launcher."

    val cannotConnectToCheckProcess: String get() =
        if (chinese) "无法连接检测进程"
        else "Cannot connect to check process"

    val cannotStartCheckProcess: String get() =
        if (chinese) "无法启动检测进程"
        else "Cannot start check process"

    val checkTimedOut90Seconds: String get() =
        if (chinese) "检测超时（90 秒）"
        else "Check timed out (90 seconds)"

    val checkStillRunning: String get() =
        if (chinese) "检测进程未能退出，请重启启动器后重试"
        else "Check process still running. Restart the launcher and try again."

    val componentBusy: String get() =
        if (chinese) "此组件正在使用、检测或安装中，请完成操作或退出游戏后再删除。"
        else "Component busy. Wait for the check or installation to finish or exit the game before deleting it."

    val nameAlreadyInUse: String get() =
        if (chinese) "名称已存在"
        else "Name already in use"

    val checkThisComponentFirst: String get() =
        if (chinese) "请先检测此组件"
        else "Check this component first"

    val invalidComponentName: String get() =
        if (chinese) "名称不能为空或超过 160 字"
        else "Enter a name of 1–160 characters"

    val controlLayouts: String get() =
        if (chinese) "控制布局"
        else "Control layouts"

    val vulkanDrivers: String get() =
        if (chinese) "Vulkan 驱动"
        else "Vulkan drivers"

    val nativeLibraries: String get() =
        if (chinese) "游戏原生库"
        else "Native libraries"

    val noReadableFileUriProvided: String get() =
        if (chinese) "分享内容没有提供可读取的文件 URI"
        else "No readable file URI provided"

    val unsupportedSharedFile: String get() =
        if (chinese) "无法识别分享的文件。请选择有效的控制布局、JRE、Vulkan 驱动或游戏原生库包。"
        else "Unrecognized file. Share a valid control layout, JRE, Vulkan driver or native library package."

    val jreBusy: String get() =
        if (chinese) "JRE 管理正在处理另一项操作"
        else "Another JRE operation is in progress"

    val vulkanBusy: String get() =
        if (chinese) "Vulkan 管理正在处理另一项操作"
        else "Another Vulkan operation is in progress"

    val cannotReadSharedFile: String get() =
        if (chinese) "无法读取分享的文件"
        else "Cannot read shared file"

    val zipExceedsSizeLimit: String get() =
        if (chinese) "ZIP 超过允许大小"
        else "ZIP exceeds size limit"

    fun cannotCleanUpPendingJreOperation(arg1: Any?, arg2: Any?): String =
        if (chinese) "未完成的 JRE 操作暂时无法清理，请退出游戏后刷新：$arg1\n$arg2"
        else "Cannot clean up pending JRE operation. Exit the game and refresh: $arg1\n$arg2"

    val verifyingComponentFiles: String get() =
        if (chinese) "正在核对组件文件"
        else "Verifying component files"

    val done: String get() =
        if (chinese) "操作完成"
        else "Done"

    val selecting: String get() =
        if (chinese) "正在选择"
        else "Selecting"

    val checking: String get() =
        if (chinese) "正在检测"
        else "Checking"

    val renaming: String get() =
        if (chinese) "正在改名"
        else "Renaming"

    val deleting: String get() =
        if (chinese) "正在删除"
        else "Deleting"

    val chooseJrePackage: String get() =
        if (chinese) "请通过系统文件选择器选择 JRE 包"
        else "Choose a JRE package in the system file picker"

    val cannotReadJrePackage: String get() =
        if (chinese) "无法读取 JRE 包"
        else "Cannot read JRE package"

    val importing: String get() =
        if (chinese) "正在导入"
        else "Importing"

    val componentNameHint: String get() =
        if (chinese) "请输入不超过 160 字的名称"
        else "Enter a name up to 160 characters"

    val importCheckRequired: String get() =
        if (chinese) "导入完成，检测通过后才能选择使用。"
        else "Imported. Run a successful check before selecting it."

    val jreFilesMissingOrImportIncomplete: String get() =
        if (chinese) "JRE 文件缺失或导入未完成"
        else "JRE files missing or import incomplete"

    val jreImportIncomplete: String get() =
        if (chinese) "JRE 导入未完成"
        else "JRE import incomplete"

    val jvmStartedJava: String get() =
        if (chinese) "JVM 启动成功，Java "
        else "JVM started, Java "

    val invalidJreName: String get() =
        if (chinese) "无效的 JRE 名称"
        else "Invalid JRE name"

    val bundledJreNotFound: String get() =
        if (chinese) "未找到此内置 JRE"
        else "Bundled JRE not found"

    fun importedLayout(value: Any?): String =
        if (chinese) "已导入布局「$value」"
        else "Imported layout “$value”"

    fun renamedTo(value: Any?): String =
        if (chinese) "已重命名为「$value」"
        else "Renamed to “$value”"

    val layoutDeleted: String get() =
        if (chinese) "已删除布局"
        else "Layout deleted"

    val cannotWriteToSelectedLocation: String get() =
        if (chinese) "无法写入所选文件位置"
        else "Cannot write to selected location"

    val layoutZipExported: String get() =
        if (chinese) "已导出 ZIP 布局包"
        else "Layout ZIP exported"

    val layoutJsonExported: String get() =
        if (chinese) "已导出 JSON 布局"
        else "Layout JSON exported"

    val cannotReadSelectedFile: String get() =
        if (chinese) "无法读取所选文件"
        else "Cannot read selected file"

    val fileExceeds16Mib: String get() =
        if (chinese) "文件过大，最大支持 16 MiB"
        else "File exceeds 16 MiB"

    val jsonExceeds4Mib: String get() =
        if (chinese) "JSON 文件过大，最大支持 4 MiB"
        else "JSON exceeds 4 MiB"

    val cannotCreateTemporaryLayoutDirectory: String get() =
        if (chinese) "无法创建临时布局目录"
        else "Cannot create temporary layout directory"

    val zipExceeds16Mib: String get() =
        if (chinese) "ZIP 压缩包过大，最大支持 16 MiB"
        else "ZIP exceeds 16 MiB"

    fun archiveExceedsEntries(value: Any?): String =
        if (chinese) "压缩包内条目过多（最多 $value 个）"
        else "Archive exceeds $value entries"

    fun invalidArchivePath(value: Any?): String =
        if (chinese) "压缩包包含非法路径：$value"
        else "Invalid archive path: $value"

    val unpackedSizeExceeds32Mib: String get() =
        if (chinese) "解压后总大小超过 32 MiB 上限"
        else "Unpacked size exceeds 32 MiB"

    fun duplicateArchivePath(value: Any?): String =
        if (chinese) "压缩包内存在重复路径：$value"
        else "Duplicate archive path: $value"

    val emptyArchive: String get() =
        if (chinese) "压缩包为空"
        else "Empty archive"

    val layoutRootInvalid: String get() =
        if (chinese) "压缩包根目录缺少唯一的主布局 JSON（layout.json）"
        else "Expected exactly one layout.json at the archive root"

    val mainLayoutJsonExceeds4Mib: String get() =
        if (chinese) "主布局 JSON 过大，最大支持 4 MiB"
        else "Main layout JSON exceeds 4 MiB"

    val emptyOrInvalidLayoutName: String get() =
        if (chinese) "布局名称不能为空或包含非法字符"
        else "Empty or invalid layout name"

    fun layoutAlreadyExists(value: Any?): String =
        if (chinese) "已存在名为「$value」的布局"
        else "Layout “$value” already exists"

    val noValidJsonInLayoutDirectory: String get() =
        if (chinese) "布局目录缺少有效的 JSON 文件"
        else "No valid JSON in layout directory"

    val builtInDefaultLayout: String get() =
        if (chinese) "内置默认布局"
        else "Built-in default layout"

    val noValidLayoutJsonFound: String get() =
        if (chinese) "未找到有效的主布局 JSON（layout.json）"
        else "No valid layout.json found"

    val invalidLayoutId: String get() =
        if (chinese) "无效的布局标识"
        else "Invalid layout ID"

    val layoutDirectoryMissing: String get() =
        if (chinese) "布局目录不存在"
        else "Layout directory missing"

    val layoutRootIsSymlink: String get() =
        if (chinese) "控制布局根目录不能是符号链接"
        else "Control layout root cannot be a symbolic link"

    val cannotCreateControlLayoutDirectory: String get() =
        if (chinese) "无法创建控制布局目录"
        else "Cannot create control layout directory"

    val unsupportedLayoutVersion: String get() =
        if (chinese) "不支持的布局版本（当前仅支持 v12）"
        else "Unsupported layout version (only v12 is supported)"

    val invalidV12ControlLayoutJson: String get() =
        if (chinese) "不是有效的 v12 控制布局 JSON"
        else "Invalid v12 control layout JSON"

    fun libraryVersionConflict(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "版本 JSON 对 $arg1 声明了多个版本：$arg2、$arg3"
        else "Version JSON lists conflicting versions of $arg1: $arg2 and $arg3"

    val missingNativeLibraries: String get() =
        if (chinese) "缺少适配的 Android 原生库。\n"
        else "Missing compatible Android native libraries.\n"

    val nativeLibraryImportHint: String get() =
        if (chinese) "\n请到设置 → 游戏原生库，导入适配的 ZIP 后再启动。"
        else "\nImport a compatible ZIP under Settings → Native libraries before launching."

    val incompatibleNativeZip: String get() =
        if (chinese) "原生库 ZIP 格式、ABI 或 Android API 不兼容"
        else "Incompatible native ZIP format, ABI or Android API"

    val noLibrariesInZip: String get() =
        if (chinese) "原生库 ZIP 未包含任何库条目"
        else "No libraries in ZIP"

    val duplicateLibraryCoordinatesInZip: String get() =
        if (chinese) "原生库 ZIP 对同一坐标声明了重复条目"
        else "Duplicate library coordinates in ZIP"

    val invalidNativeLibraryName: String get() =
        if (chinese) "原生库名称无效"
        else "Invalid native library name"

    fun unsupportedNativeLibraryCoordinates(value: Any?): String =
        if (chinese) "不支持的原生库坐标：$value"
        else "Unsupported native library coordinates: $value"

    fun libraryPathDoesNotMatchCoordinates(value: Any?): String =
        if (chinese) "原生库路径与坐标不匹配：$value"
        else "Library path does not match coordinates: $value"

    val invalidCompatibilityVersionInZip: String get() =
        if (chinese) "原生库 ZIP 声明的兼容版本无效"
        else "Invalid compatibility version in ZIP"

    fun invalidLibrarySizeOrDigest(value: Any?): String =
        if (chinese) "原生库文件大小或摘要无效：$value"
        else "Invalid library size or digest: $value"

    val invalidLibraryGroup: String get() =
        if (chinese) "原生库分组信息无效"
        else "Invalid library group"

    val invalidRetirementList: String get() =
        if (chinese) "原生库淘汰列表不能为空或包含无效摘要"
        else "Missing or invalid digests in library retirement list"

    val invalidLibraryRetirementReason: String get() =
        if (chinese) "原生库淘汰原因无效"
        else "Invalid library retirement reason"

    val installedLibrariesIncompatibleWithThisDevice: String get() =
        if (chinese) "已安装的原生库与当前设备不兼容"
        else "Installed libraries incompatible with this device"

    val libraryRecordIdMismatchImportAgain: String get() =
        if (chinese) "原生库记录标识不匹配，请重新导入"
        else "Library record ID mismatch. Import again."

    fun bundledLibraryMissing(value: Any?): String =
        if (chinese) "未找到内置原生库：$value"
        else "Bundled library missing: $value"

    fun zipMissing(value: Any?): String =
        if (chinese) "ZIP 中缺少 $value"
        else "ZIP missing $value"

    fun sizeDiffersFromManifest(value: Any?): String =
        if (chinese) "$value 大小与清单不符"
        else "Size differs from manifest: $value"

    val nativeLibrariesRemovedOrImportIncomplete: String get() =
        if (chinese) "原生库组件已移除或尚未导入完成，请重新启动"
        else "Native libraries removed or import incomplete. Restart the game."

    val invalidLibraryRecordSize: String get() =
        if (chinese) "原生库记录大小无效"
        else "Invalid library record size"

    val invalidLibraryComponentId: String get() =
        if (chinese) "原生库组件标识无效"
        else "Invalid library component ID"

    fun zipMissingManifest(value: Any?): String =
        if (chinese) "ZIP 中缺少 $value"
        else "ZIP missing $value"

    val invalidZipManifestSize: String get() =
        if (chinese) "ZIP 清单大小无效"
        else "Invalid ZIP manifest size"

    fun libraryVerificationFailed(value: Any?): String =
        if (chinese) "原生库中的 $value 校验失败，请重新导入"
        else "Library verification failed for $value. Import again."

    fun invalidArm64SharedLibrary(value: Any?): String =
        if (chinese) "$value 不是 ARM64 ELF 动态库"
        else "$value is not an ARM64 ELF shared library"

    val libraryExceedsSizeLimit: String get() =
        if (chinese) "原生库文件超过允许大小"
        else "Library exceeds size limit"

    val bundledVulkanDriverMissingFromApk: String get() =
        if (chinese) "APK 中缺少随包 Vulkan 驱动"
        else "Bundled Vulkan driver missing from APK"

    val bundledDriverChecksumMissing: String get() =
        if (chinese) "APK 中缺少随包 Vulkan 驱动校验值"
        else "Bundled Vulkan driver checksum missing from APK"

    val bundledVulkanDriverChecksumMismatch: String get() =
        if (chinese) "随包 Vulkan 驱动与校验值不一致"
        else "Bundled Vulkan driver checksum mismatch"

    val bundledVulkanDriverMustBeUncompressed: String get() =
        if (chinese) "APK 中的随包 Vulkan 驱动必须未压缩"
        else "Bundled Vulkan driver must be uncompressed in APK"

    fun cannotCleanUpPendingVulkanOperation(arg1: Any?, arg2: Any?): String =
        if (chinese) "未完成的 Vulkan 操作暂时无法清理，请退出游戏后刷新：$arg1\n$arg2"
        else "Cannot clean up pending Vulkan operation. Exit the game and refresh: $arg1\n$arg2"

    val systemVulkan: String get() =
        if (chinese) "系统 Vulkan"
        else "System Vulkan"

    val bundledVulkan: String get() =
        if (chinese) "随包 Vulkan"
        else "Bundled Vulkan"

    fun importedVulkanDriver(value: Any?): String =
        if (chinese) "导入的 Vulkan 驱动 ($value)"
        else "Imported Vulkan driver ($value)"

    val vulkanImportTitle: String get() =
        if (chinese) "导入 VULKAN · Vulkan 驱动"
        else "Import VULKAN · Vulkan driver"

    val pendingDriverConfirmation: String get() =
        if (chinese) "等待确认未知 Vulkan 驱动"
        else "Awaiting confirmation for unknown Vulkan driver"

    val importCanceled: String get() =
        if (chinese) "已取消导入"
        else "Import canceled"

    val importedDriverFileMissing: String get() =
        if (chinese) "导入的驱动文件不存在"
        else "Imported driver file missing"

    val driverRecordMissingImportAgain: String get() =
        if (chinese) "驱动缺少导入记录，请重新导入"
        else "Driver record missing. Import again."

    val invalidDriverId: String get() =
        if (chinese) "驱动 ID 无效"
        else "Invalid driver ID"

    val chooseDriverFile: String get() =
        if (chinese) "请通过系统文件选择器选择驱动"
        else "Choose a driver in the system file picker"

    val cannotReadDriver: String get() =
        if (chinese) "无法读取驱动"
        else "Cannot read driver"

    val vulkanDriverFileMissing: String get() =
        if (chinese) "Vulkan 驱动文件缺失"
        else "Vulkan driver file missing"

    val driverChanged: String get() =
        if (chinese) "Vulkan 驱动文件已变更，请重新确认后再检测"
        else "Driver file changed. Confirm again before checking."

    val useDefault: String get() =
        if (chinese) "使用默认"
        else "Use default"

    val useBmclapi: String get() =
        if (chinese) "使用 BMCLAPI"
        else "Use BMCLAPI"

    fun mustContainHexadecimalDigits(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 应当是 $arg2 个十六进制字符"
        else "$arg1 must contain $arg2 hexadecimal digits"

    fun getFailed(arg1: Any?, arg2: Any?, arg3: Any?, arg4: Any?): String =
        if (chinese) "GET $arg1 失败（$arg2/$arg3）：$arg4"
        else "GET $arg1 failed ($arg2/$arg3): $arg4"

    fun downloadFailed(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "下载失败：$arg1 -> $arg2，$arg3"
        else "Download failed: $arg1 -> $arg2, $arg3"

    fun resumedFrom(value: Any?): String =
        if (chinese) "，续传自 $value"
        else ", resumed from $value"

    fun sizeOrHashMismatch(value: Any?): String =
        if (chinese) "文件大小或哈希校验失败：$value"
        else "Size or hash mismatch: $value"

    val cannotReadGameSettings: String get() =
        if (chinese) "无法读取游戏内设置"
        else "Cannot read game settings"

    val missingGameLaunchRequest: String get() =
        if (chinese) "缺少游戏启动请求"
        else "Missing game launch request"

    val launchFailed: String get() =
        if (chinese) "启动失败"
        else "Launch failed"

    fun gameVersionMainClass(arg1: Any?, arg2: Any?): String =
        if (chinese) "[game] 版本 $arg1，主类 $arg2，"
        else "[game] Version $arg1, main class $arg2, "

    fun launchArgumentCounts(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "JVM 参数 $arg1 项，游戏参数 $arg2 项，classpath $arg3 项"
        else "$arg1 JVM arguments, $arg2 game arguments, $arg3 classpath entries"

    val system: String get() =
        if (chinese) "系统"
        else "System"

    fun driverBindingFailed(value: Any?): String =
        if (chinese) "[vulkan] 驱动接入游戏命名空间失败，驱动=$value"
        else "[vulkan] Failed to load driver into game namespace: $value"

    val jvmStartupFailed: String get() =
        if (chinese) "[game] JVM 启动前失败：-7"
        else "[game] Failed before JVM startup: -7"

    fun vulkanLoadedDriver(value: Any?): String =
        if (chinese) "[vulkan] 已接入 Vulkan 驱动，驱动=$value"
        else "[vulkan] Loaded driver: $value"

    fun launchArgumentsMainClass(arg1: Any?, arg2: Any?): String =
        if (chinese) "[launch] 命令行 $arg1 项，主类 $arg2"
        else "[launch] $arg1 arguments, main class $arg2"

    val graphicsBackend: String get() =
        if (chinese) "[launch] Minecraft 图形后端：vulkan（官方 --graphicsBackend 参数）"
        else "[launch] Minecraft graphics backend: vulkan (official --graphicsBackend option)"

    val gameNormalExit: String get() =
        if (chinese) "[game] 正常退出"
        else "[game] Normal exit"

    fun gameAbnormalExit(value: Any?): String =
        if (chinese) "[game] 异常退出：$value"
        else "[game] Abnormal exit: $value"

    val unresolvedArgumentPrefix: String get() =
        if (chinese) "没有取值来源"
        else "No value for"

    fun libraryPathFallback(value: Any?): String =
        if (chinese) "version json 没有给 -Djava.library.path，已按 $value 补上"
        else "Version JSON omitted -Djava.library.path. Added $value"

    val classpathFallback: String get() =
        if (chinese) "version json 没有给 -cp，已按 classpath 补上"
        else "Version JSON omitted -cp. Added classpath."

    fun modulePath(value: Any?): String =
        if (chinese) "以模块路径启动：--module-path $value"
        else "Using module path: --module-path $value"

    val jvmArgumentsCannotContainNullCharacters: String get() =
        if (chinese) "自定义 JVM 参数不能包含空字符"
        else "JVM arguments cannot contain null characters"

    val unclosedQuoteInJvmArguments: String get() =
        if (chinese) "自定义 JVM 参数存在未闭合的引号"
        else "Unclosed quote in JVM arguments"

    fun heapRangeHint(value: Any?): String =
        if (chinese) "手动最大堆须在 1024–$value MiB 内按 256 MiB 设置。"
        else "Set the heap limit to 1024–$value MiB in steps of 256 MiB."

    fun heapMinimumHint(value: Any?): String =
        if (chinese) "此版本要求最大堆至少为 $value MiB，请调高手动设置。"
        else "Increase the heap limit to at least $value MiB for this version."

    fun heapExceedsDeviceMemory(value: Any?): String =
        if (chinese) "此版本要求的最大堆下限 $value MiB 超过设备总内存"
        else "Minimum heap limit of $value MiB exceeds device memory"

    fun insufficientHeapMemory(arg1: Any?, arg2: Any?): String =
        if (chinese) "当前可用于 JVM 堆的内存约为 $arg1 MiB，低于此版本所需的 $arg2 MiB。请释放内存后重试。"
        else "About $arg1 MiB available for the JVM heap. This version requires $arg2 MiB. Free some memory and try again."

    fun invalidHeapArgument(value: Any?): String =
        if (chinese) "版本的堆大小参数无效：$value"
        else "Invalid heap argument: $value"

    val jreCheckRequired: String get() =
        if (chinese) "所选 JRE 尚未通过有效检测"
        else "Selected JRE has no valid check result"

    val driverCheckRequired: String get() =
        if (chinese) "所选 Vulkan 驱动尚未通过有效检测"
        else "Selected Vulkan driver has no valid check result"

    val missingMainclassInVersionJson: String get() =
        if (chinese) "version json 缺少 mainClass"
        else "Missing mainClass in version JSON"

    fun unresolvedArgument(value: Any?): String =
        if (chinese) "参数里的 \${$value} 没有取值来源，已清成空串"
        else "No value for \${$value} in arguments. Using an empty string."

    fun classpathMissingFilesIncluding(arg1: Any?, arg2: Any?): String =
        if (chinese) "classpath 里缺 $arg1 个文件，例如 $arg2"
        else "Classpath missing $arg1 files, including $arg2"

    fun cannotLoadLibraryDirectlyFromApk(value: Any?): String =
        if (chinese) "不是 APK 直载库：$value"
        else "Cannot load library directly from APK: $value"

    fun mustBeUncompressed(value: Any?): String =
        if (chinese) "$value 必须未压缩"
        else "$value must be uncompressed"

    fun apkMissing(value: Any?): String =
        if (chinese) "APK 中缺少 $value"
        else "APK missing $value"

    val instanceNameConflictsWithConfigurationFile: String get() =
        if (chinese) "实例名称与配置文件同名，请先重命名实例"
        else "Instance name conflicts with configuration file. Rename the instance first."

    val cannotReadConfiguration: String get() =
        if (chinese) "配置无法读取"
        else "Cannot read configuration"

    fun cancellationFailed(value: Any?): String =
        if (chinese) "取消请求失败：$value"
        else "Cancellation failed: $value"

    val canceled: String get() =
        if (chinese) "操作已取消"
        else "Canceled"

    val offlineAccount: String get() =
        if (chinese) "离线账号"
        else "Offline account"

    val microsoftAccount: String get() =
        if (chinese) "Microsoft 账号"
        else "Microsoft account"

    val accounts: String get() =
        if (chinese) "账号管理"
        else "Accounts"

    val addAccount: String get() =
        if (chinese) "添加账号"
        else "Add account"

    val authorizedVerifyingMinecraftAccount: String get() =
        if (chinese) "授权已完成，正在验证 Minecraft 账号"
        else "Authorized. Verifying Minecraft account…"

    val completeMicrosoftAuthorizationInYourBrowser: String get() =
        if (chinese) "请在浏览器中完成 Microsoft 授权"
        else "Complete Microsoft authorization in your browser"

    val cancelSignIn: String get() =
        if (chinese) "取消登录"
        else "Cancel sign-in"

    val noAccountsHint: String get() =
        if (chinese) "还没有账号。添加账号后即可选择。"
        else "No accounts yet. Add one to get started."

    val rename: String get() =
        if (chinese) "改名"
        else "Rename"

    val signInAgain: String get() =
        if (chinese) "重新登录"
        else "Sign in again"

    val remove: String get() =
        if (chinese) "移除"
        else "Remove"

    val createOfflineAccount: String get() =
        if (chinese) "创建离线账号"
        else "Create offline account"

    val signInWithMicrosoft: String get() =
        if (chinese) "登录 Microsoft 账号"
        else "Sign in with Microsoft"

    val cancel: String get() =
        if (chinese) "取消"
        else "Cancel"

    val changePlayerName: String get() =
        if (chinese) "修改玩家名称"
        else "Change player name"

    val playerName: String get() =
        if (chinese) "玩家名称"
        else "Player name"

    val save: String get() =
        if (chinese) "保存"
        else "Save"

    val removeAccount: String get() =
        if (chinese) "移除账号"
        else "Remove account"

    fun confirmAccountRemoval(value: Any?): String =
        if (chinese) "移除「$value」？"
        else "Remove “$value”?"

    fun singleIssueSummary(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "共发现 $arg1 项$arg2$arg3，点击「修复此版本」可重新下载缺失或损坏的文件。"
        else "Found $arg1 issues ($arg2 $arg3). Tap “Repair version” to download missing or damaged files."

    fun issueKindCount(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 $arg2 项"
        else "$arg1: $arg2"

    fun categoryIssueSummary(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "共发现 $arg1 项${arg2}问题（$arg3），点击「修复此版本」可重新下载缺失或损坏的文件。"
        else "Found $arg1 issues in $arg2 ($arg3). Tap “Repair version” to download missing or damaged files."

    fun issueCategoryCount(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 $arg2 项"
        else "$arg1: $arg2"

    fun issueSummary(arg1: Any?, arg2: Any?): String =
        if (chinese) "共发现 $arg1 项问题（$arg2），点击「修复此版本」可重新下载缺失或损坏的文件。"
        else "Found $arg1 issues ($arg2). Tap “Repair version” to download missing or damaged files."

    val preparing: String get() =
        if (chinese) "正在准备…"
        else "Preparing…"

    val ready: String get() =
        if (chinese) "已就绪"
        else "Ready"

    fun failedCheck(value: Any?): String =
        if (chinese) "$value（未通过检测）"
        else "$value (check failed)"

    val notConfigured: String get() =
        if (chinese) "尚未配置"
        else "Not configured"

    val checkPassed: String get() =
        if (chinese) "检测通过"
        else "Check passed"

    fun failedDriverCheck(value: Any?): String =
        if (chinese) "$value（未通过检测）"
        else "$value (check failed)"

    val selectAVerifiedDriver: String get() =
        if (chinese) "请选择通过检测的驱动"
        else "Select a verified driver"

    val environmentDetails: String get() =
        if (chinese) "环境详情"
        else "Environment details"

    val close: String get() =
        if (chinese) "关闭"
        else "Close"

    val javaRuntime: String get() =
        if (chinese) "Java 运行时"
        else "Java runtime"

    val manage: String get() =
        if (chinese) "管理"
        else "Manage"

    val view: String get() =
        if (chinese) "查看"
        else "View"

    val repairVersion: String get() =
        if (chinese) "修复此版本"
        else "Repair version"

    val loadingAccounts: String get() =
        if (chinese) "正在读取账号…"
        else "Loading accounts…"

    val accountOperationFailed: String get() =
        if (chinese) "账号操作失败"
        else "Account operation failed"

    val launching: String get() =
        if (chinese) "正在启动…"
        else "Launching…"

    val grantFolderAccess: String get() =
        if (chinese) "授权游戏目录"
        else "Grant folder access"

    val scanningVersions: String get() =
        if (chinese) "正在扫描版本…"
        else "Scanning versions…"

    val selectVersion: String get() =
        if (chinese) "选择版本"
        else "Select version"

    val updatingAccount: String get() =
        if (chinese) "正在处理账号…"
        else "Updating account…"

    val selectAccount: String get() =
        if (chinese) "选择账号"
        else "Select account"

    val preparingEnvironment: String get() =
        if (chinese) "正在准备环境…"
        else "Preparing…"

    val setUpJava: String get() =
        if (chinese) "配置 Java"
        else "Set up Java"

    val checkDriver: String get() =
        if (chinese) "检测驱动"
        else "Check driver"

    val launch: String get() =
        if (chinese) "启动游戏"
        else "Launch"

    val fileAccessRequired: String get() =
        if (chinese) "需要文件访问权限才能读取游戏目录"
        else "File access required to read the game directory"

    val selectAWorkingJavaRuntime: String get() =
        if (chinese) "请选择可用的 Java 运行时"
        else "Select a working Java runtime"

    val selectAVerifiedVulkanDriver: String get() =
        if (chinese) "请选择通过检测的 Vulkan 驱动"
        else "Select a verified Vulkan driver"

    val readyToLaunch: String get() =
        if (chinese) "环境就绪"
        else "Ready to launch"

    val nativeLibraryMismatch: String get() =
        if (chinese) "这个实例需要以下版本的原生库。使用不匹配的库可能导致游戏崩溃，请先导入适配 ZIP。\n\n"
        else "This instance needs the library versions below. Mismatched libraries may crash the game. Import a compatible ZIP first.\n\n"

    val manageLibraries: String get() =
        if (chinese) "管理原生库"
        else "Manage libraries"

    val selectGameVersion: String get() =
        if (chinese) "选择游戏版本"
        else "Select game version"

    val vanilla: String get() =
        if (chinese) "原版"
        else "Vanilla"

    val unknown: String get() =
        if (chinese) "未知"
        else "Unknown"

    fun minecraftVersion(arg1: Any?, arg2: Any?): String =
        if (chinese) "Minecraft $arg1 · $arg2"
        else "Minecraft $arg1 · $arg2"

    val grantAccessToTheGameDirectory: String get() =
        if (chinese) "请先授权访问游戏目录"
        else "Grant access to the game directory first"

    val noVersionsInstalled: String get() =
        if (chinese) "还没有安装游戏版本"
        else "No versions installed"

    val instanceNotLaunchable: String get() =
        if (chinese) "不可启动，请在版本管理中检查"
        else "Cannot launch. Check the version under Versions."

    val manageVersions: String get() =
        if (chinese) "管理版本"
        else "Manage versions"

    val installVersion: String get() =
        if (chinese) "安装版本"
        else "Install version"

    val repairInstance: String get() =
        if (chinese) "修复此实例"
        else "Repair instance"

    val home: String get() =
        if (chinese) "首页"
        else "Home"

    val versions: String get() =
        if (chinese) "版本库"
        else "Versions"

    val settings: String get() =
        if (chinese) "设置"
        else "Settings"

    val back: String get() =
        if (chinese) "返回"
        else "Back"

    val backgroundTasks: String get() =
        if (chinese) "后台任务"
        else "Background tasks"

    val dismissTask: String get() =
        if (chinese) "关闭任务"
        else "Dismiss task"

    val confirmationNeeded: String get() =
        if (chinese) "有任务待确认"
        else "Confirmation needed"

    val taskFailed: String get() =
        if (chinese) "任务失败"
        else "Task failed"

    val taskComplete: String get() =
        if (chinese) "任务完成"
        else "Task complete"

    val missingNativeLibrariesTitle: String get() =
        if (chinese) "缺少适配的 Android 原生库"
        else "Missing compatible Android native libraries"

    val repairQueued: String get() =
        if (chinese) "已提交修复任务"
        else "Repair queued"

    val installerBusyTryAgainLater: String get() =
        if (chinese) "安装模块正忙，请稍后再试"
        else "Installer busy. Try again later."

    val reopenInstanceManagement: String get() =
        if (chinese) "实例目录已切换，请重新打开实例管理页"
        else "Instance folder changed. Reopen instance management."

    val renameWhileBusy: String get() =
        if (chinese) "此版本正在安装 / 修复，请完成或取消后再改名"
        else "Finish or cancel installation or repair before renaming"

    val deleteWhileBusy: String get() =
        if (chinese) "此版本正在安装 / 修复，请完成或取消后再删除"
        else "Finish or cancel installation or repair before deleting"

    val launchWhileBusy: String get() =
        if (chinese) "此版本正在安装 / 修复，请完成或取消任务后再启动"
        else "Finish or cancel installation or repair before launching"

    val checkingEnvironment: String get() =
        if (chinese) "检查运行环境"
        else "Checking environment"

    val selectAWorkingJreFirst: String get() =
        if (chinese) "请先选择可用 JRE"
        else "Select a working JRE first"

    val selectAValidGameAccountFirst: String get() =
        if (chinese) "请先选择可用的游戏账号"
        else "Select a valid game account first"

    val verifyingGameFiles: String get() =
        if (chinese) "校验游戏文件"
        else "Verifying game files"

    val verifyingMicrosoftSession: String get() =
        if (chinese) "验证 Microsoft 游戏会话"
        else "Verifying Microsoft session"

    val openingGame: String get() =
        if (chinese) "打开游戏"
        else "Opening game"

    val launchPreparationFailed: String get() =
        if (chinese) "启动准备失败"
        else "Launch preparation failed"

    val launchRetry: String get() =
        if (chinese) "启动准备失败，请重试。"
        else "Could not prepare launch. Try again."

    val unknownVulkanDriver: String get() =
        if (chinese) "未知 Vulkan 驱动"
        else "Unknown Vulkan driver"

    val unknownDriverWarning: String get() =
        if (chinese) "此驱动未列入已知驱动清单，启动器无法保证其安全性和稳定性。请确认文件来源。继续导入即表示你接受使用此驱动的风险，相关后果由你自行承担。"
        else "This driver is not on the known driver list. The launcher cannot guarantee its safety or stability. Verify its source. By continuing, you accept the risks and responsibility for any consequences."

    val acceptRiskAndImport: String get() =
        if (chinese) "接受风险并导入"
        else "Accept risk and import"

    val grantLauncherFileAccess: String get() =
        if (chinese) "请在系统设置中为 Anmican Launcher 开启所有文件访问权限"
        else "Allow all files access for Anmican Launcher in system settings"

    val loadingRecords: String get() =
        if (chinese) "正在读取记录…"
        else "Loading records…"

    val checkingProgress: String get() =
        if (chinese) "检测中…"
        else "Checking…"

    val importInProgress: String get() =
        if (chinese) "导入中"
        else "Importing"

    val checkInProgress: String get() =
        if (chinese) "检测中"
        else "Checking"

    val deletionInProgress: String get() =
        if (chinese) "删除中"
        else "Deleting"

    val unchecked: String get() =
        if (chinese) "未检测"
        else "Unchecked"

    val checkFailed: String get() =
        if (chinese) "检测失败"
        else "Check failed"

    val recheckNeeded: String get() =
        if (chinese) "需要重新检测"
        else "Recheck needed"

    val filesMissing: String get() =
        if (chinese) "文件缺失"
        else "Files missing"

    val check: String get() =
        if (chinese) "检测"
        else "Check"

    val details: String get() =
        if (chinese) "详情"
        else "Details"

    val delete: String get() =
        if (chinese) "删除"
        else "Delete"

    val checkRequired: String get() =
        if (chinese) "需要检测"
        else "Check required"

    val checkComponent: String get() =
        if (chinese) "检测组件"
        else "Check component"

    val selectAfterCheck: String get() =
        if (chinese) "该项目尚未通过有效检测，不能选择。检测通过后将完成本次选择。\n\n检测会实际加载并运行组件，请确认外部文件来源可信。"
        else "This component will be selected once it passes the check.\n\nThe check loads and runs the component. Only use trusted files."

    val checkWarning: String get() =
        if (chinese) "检测会实际加载并运行组件，请确认外部文件来源可信。检测期间该项目不可用于新的启动，失败后需重新检测通过才能使用。"
        else "The check loads and runs this component. Only use trusted files. New launches cannot use it until it passes."

    val runCheck: String get() =
        if (chinese) "开始检测"
        else "Run check"

    val editName: String get() =
        if (chinese) "修改名称"
        else "Rename"

    val deleteComponent: String get() =
        if (chinese) "删除组件？"
        else "Delete component?"

    val deleteComponentWarning: String get() =
        if (chinese) "删除后需要重新导入和检测；游戏文件会保留。"
        else "You will need to import and check it again. Game files will be kept."

    val selectionUnavailable: String get() =
        if (chinese) "当前选择不可用，请检测或选择其他项目"
        else "Selection unavailable. Check it or select another item."

    val updatingControlLayouts: String get() =
        if (chinese) "正在处理控制布局…"
        else "Updating control layouts…"

    val builtInLayoutHint: String get() =
        if (chinese) "• 暂未内置可视化布局编辑器，开箱可使用内置「基岩极简」布局。"
        else "• Try the built-in Bedrock Minimal layout. There is no visual editor yet."

    val layoutImportHint: String get() =
        if (chinese) "• 如需自定义按键，可导入 .json 或含外部 SVG/PNG/WebP 图标的 .zip 控制布局包（兼容 Zalith Launcher 2 v12），也可点右上角详情导出当前布局作为模板修改。"
        else "• Import a .json layout or .zip with SVG, PNG or WebP icons (Zalith Launcher 2 v12). Open Details at the top right to export a template."

    fun layoutStorageHint(value: Any?): String =
        if (chinese) "• 布局保存在 $value，选中后在下次启动游戏时生效；游戏内可通过触控设置按钮实时调整灵敏度与长按时长。"
        else "• Layouts are stored in $value. Changes apply on the next launch. Adjust sensitivity and long-press duration in Touch settings while playing."

    val fileUnavailable: String get() =
        if (chinese) "文件不可用"
        else "File unavailable"

    val builtIn: String get() =
        if (chinese) "内置"
        else "Built-in"

    fun layers(value: Any?): String =
        if (chinese) "$value 图层"
        else "$value layers"

    fun buttons(value: Any?): String =
        if (chinese) "$value 按钮"
        else "$value buttons"

    fun joysticks(value: Any?): String =
        if (chinese) "$value 摇杆"
        else "$value joysticks"

    fun assets(value: Any?): String =
        if (chinese) "$value 资源"
        else "$value assets"

    val cannotReadLayout: String get() =
        if (chinese) "布局文件读取失败"
        else "Cannot read layout"

    val externalV12Layout: String get() =
        if (chinese) "外部目录 v12 布局"
        else "External v12 layout"

    fun source(value: Any?): String =
        if (chinese) "来源：$value"
        else "Source: $value"

    fun internalName(value: Any?): String =
        if (chinese) "内部名称：$value"
        else "Internal name: $value"

    fun author(value: Any?): String =
        if (chinese) "作者：$value"
        else "Author: $value"

    fun version(value: Any?): String =
        if (chinese) "版本：$value"
        else "Version: $value"

    fun layoutStats(arg1: Any?, arg2: Any?, arg3: Any?, arg4: Any?, arg5: Any?): String =
        if (chinese) "组件：$arg1 图层 · $arg2 按钮 · $arg3 文本框 · $arg4 摇杆 · $arg5 额外资源"
        else "$arg1 layers · $arg2 buttons · $arg3 text boxes · $arg4 joysticks · $arg5 extra assets"

    val exportZip: String get() =
        if (chinese) "导出 ZIP 包"
        else "Export ZIP"

    val exportJson: String get() =
        if (chinese) "导出 JSON"
        else "Export JSON"

    val renameLayoutFolder: String get() =
        if (chinese) "修改布局目录名称"
        else "Rename layout folder"

    val deleteControlLayout: String get() =
        if (chinese) "删除控制布局？"
        else "Delete control layout?"

    fun deleteLayoutWarning(value: Any?): String =
        if (chinese) "将移除布局目录「$value」及其中的图标资源。若当前正在使用它，会自动切回内置默认布局。"
        else "This removes “$value” and its icons. If selected, the built-in layout will take its place."

    val driverConfirmationPending: String get() =
        if (chinese) "已有驱动操作等待确认"
        else "A driver operation is awaiting confirmation"

    val topLeft: String get() =
        if (chinese) "左上"
        else "Top left"

    val topRight: String get() =
        if (chinese) "右上"
        else "Top right"

    val bottomLeft: String get() =
        if (chinese) "左下"
        else "Bottom left"

    val bottomRight: String get() =
        if (chinese) "右下"
        else "Bottom right"

    val gameViewport: String get() =
        if (chinese) "游戏画面实际范围"
        else "Game viewport"

    fun paddingPreviewHint(value: Any?): String =
        if (chinese) "黄色边框标出游戏区域 · 左右各留白 $value px"
        else "Yellow outline shows the game area · $value px on each side"

    fun pxPerSide(value: Any?): String =
        if (chinese) "左右各 $value px"
        else "$value px per side"

    val decreasePadding: String get() =
        if (chinese) "减少左右留白"
        else "Decrease padding"

    val sidePadding: String get() =
        if (chinese) "游戏左右留白"
        else "Side padding"

    val increasePadding: String get() =
        if (chinese) "增加左右留白"
        else "Increase padding"

    val reset: String get() =
        if (chinese) "重置"
        else "Reset"

    val paddingHint: String get() =
        if (chinese) "0 px 为全屏，重置使用系统建议值。"
        else "0 px fills the screen. Reset restores the system recommendation."

    val loadingSettings: String get() =
        if (chinese) "正在加载设置…"
        else "Loading settings…"

    fun gameSettingsReadError(value: Any?): String =
        if (chinese) "读取游戏设置失败：$value"
        else "Cannot read game settings: $value"

    val useGlobalSettings: String get() =
        if (chinese) "使用全局设置"
        else "Use global settings"

    val displayAndInput: String get() =
        if (chinese) "画面与输入"
        else "Display and input"

    val maxJvmHeap: String get() =
        if (chinese) "JVM 最大堆"
        else "Max JVM heap"

    val automaticRecommended: String get() =
        if (chinese) "自动推荐"
        else "Automatic (recommended)"

    val advancedJvmSettings: String get() =
        if (chinese) "高级 JVM 设置"
        else "Advanced JVM settings"

    val preTouchHint: String get() =
        if (chinese) "开启后，JVM 会提前触碰已申请的堆内存页，启动时会更早占用物理内存。"
        else "Pre-touch allocated heap pages to reserve physical memory earlier during startup."

    val on: String get() =
        if (chinese) "开启"
        else "On"

    val versionDefault: String get() =
        if (chinese) "跟随版本"
        else "Version default"

    val customJvmArguments: String get() =
        if (chinese) "自定义 JVM 参数"
        else "Custom JVM arguments"

    val resetAllVersionSettings: String get() =
        if (chinese) "重置所有版本设置"
        else "Reset all version settings"

    val launchSettings: String get() =
        if (chinese) "启动设置"
        else "Launch settings"

    val showKeyboardAutomaticallyInGame: String get() =
        if (chinese) "游戏内自动弹出软键盘"
        else "Show keyboard automatically in game"

    val renderScale: String get() =
        if (chinese) "渲染分辨率比例"
        else "Render scale"

    val renderScaleHint: String get() =
        if (chinese) "降低游戏内部渲染分辨率以提升帧率，画面仍会铺满窗口（下次启动游戏生效）。"
        else "Lower the internal resolution for higher frame rates. The game still fills the window. Applies next launch."

    val auto: String get() =
        if (chinese) "自动"
        else "Auto"

    fun sidePaddingSummary(value: Any?): String =
        if (chinese) "游戏画面左右留白 · $value"
        else "Side padding · $value"

    val restoreAutomaticPadding: String get() =
        if (chinese) "恢复自动留白"
        else "Restore automatic padding"

    val mapBackToEsc: String get() =
        if (chinese) "游戏内返回键映射（ESC）"
        else "Map Back to Esc"

    val modernBackHint: String get() =
        if (chinese) "Android 16+ 默认使用新版返回回调，通常保持自动即可。"
        else "Android 16+ uses the new back callback by default. Auto is recommended."

    val backTestHint: String get() =
        if (chinese) "Android 13–15 建议保持自动并在首次进世界时测试，或直接手动指定。"
        else "On Android 13–15, try Auto when you first enter a world or choose a mode manually."

    val legacyBackHint: String get() =
        if (chinese) "当前系统使用传统返回键拦截。"
        else "This Android version uses the legacy Back key."

    val newCallback: String get() =
        if (chinese) "新版回调"
        else "New callback"

    val legacyBackKey: String get() =
        if (chinese) "传统返回键"
        else "Legacy Back key"

    val jvmArgumentExample: String get() =
        if (chinese) "例如 -Dfoo=bar -XX:+UnlockExperimentalVMOptions"
        else "e.g. -Dfoo=bar -XX:+UnlockExperimentalVMOptions"

    fun parsedArgumentsHint(value: Any?): String =
        if (chinese) "已解析 $value 项参数。按空格或换行分隔，支持引号；堆内存参数（-Xms/-Xmx）由上方最大堆设置管理。"
        else "Parsed $value arguments. Separate with spaces or newlines. Quotes are supported. Use the heap setting above for -Xms/-Xmx."

    val argumentSyntaxHint: String get() =
        if (chinese) "按空格或换行分隔，支持引号；堆内存参数（-Xms/-Xmx）由上方最大堆设置管理。"
        else "Separate with spaces or newlines. Quotes are supported. Use the heap setting above for -Xms/-Xmx."

    val clear: String get() =
        if (chinese) "清空"
        else "Clear"

    val manual: String get() =
        if (chinese) "手动"
        else "Manual"

    val calculatingHeapLimit: String get() =
        if (chinese) "正在计算堆内存上限…"
        else "Calculating heap limit…"

    fun estimatedHeapLimit(value: Any?): String =
        if (chinese) "按当前可用内存估算：$value MiB。实际最大堆在启动时计算。"
        else "Current estimate: $value MiB. The actual limit is calculated at launch."

    val cannotDetermineTheAvailableHeapRange: String get() =
        if (chinese) "无法获取可用的手动堆内存范围。"
        else "Cannot determine the available heap range."

    fun heapLimit(value: Any?): String =
        if (chinese) "最大堆：$value MiB"
        else "Max heap: $value MiB"

    val initialHeapHint: String get() =
        if (chinese) "初始堆沿用版本设置，最大堆须至少达到该值。"
        else "The maximum must cover the initial heap specified by this version."

    val used: String get() =
        if (chinese) "已使用"
        else "Used"

    val lowMemoryThreshold: String get() =
        if (chinese) "低内存阈值"
        else "Low memory threshold"

    val gameHeapLimit: String get() =
        if (chinese) "游戏最大堆"
        else "Game heap limit"

    fun includesMibSwap(value: Any?): String =
        if (chinese) " · 计入 Swap $value MiB"
        else " · Includes $value MiB swap"

    fun physicalMemory(arg1: Any?, arg2: Any?): String =
        if (chinese) "物理内存 $arg1 MiB$arg2"
        else "Physical memory: $arg1 MiB$arg2"

    fun heapOverBudget(value: Any?): String =
        if (chinese) "游戏最大堆超出当前可用预算 $value MiB。"
        else "Game heap exceeds the current budget by $value MiB."

    val importJre: String get() =
        if (chinese) "导入 JRE"
        else "Import JRE"

    val jreImportHint: String get() =
        if (chinese) "支持 Android arm64 的 tar.xz / tar.zst 包；导入后需单独检测。"
        else "Choose an Android ARM64 tar.xz or tar.zst package. Run a check after import."

    val name: String get() =
        if (chinese) "名称"
        else "Name"

    val importLabel: String get() =
        if (chinese) "导入"
        else "Import"

    fun importBundledJre(value: Any?): String =
        if (chinese) "导入内置 JRE：$value"
        else "Import bundled JRE: $value"

    fun confirmLibraryRemoval(value: Any?): String =
        if (chinese) "移除 $value？"
        else "Remove $value?"

    fun removeTheEntireGroup(arg1: Any?, arg2: Any?): String =
        if (chinese) "移除整组 $arg1 $arg2？"
        else "Remove the entire $arg1 $arg2 group?"

    val nativeLibraryOperationFailed: String get() =
        if (chinese) "原生库组件操作失败"
        else "Native library operation failed"

    val cannotOpenZip: String get() =
        if (chinese) "无法打开 ZIP"
        else "Cannot open ZIP"

    val nativeImportHint: String get() =
        if (chinese) "启动时会按实例声明的库版本自动匹配。支持导入完整包或同组单组件热更新 ZIP；原生库会在游戏进程中运行，请只导入可信来源。"
        else "Libraries are matched to instance versions at launch. Import a full ZIP or a single-component update for the same group. Libraries run in the game process. Only import trusted files."

    val working: String get() =
        if (chinese) "正在处理…"
        else "Working…"

    val importZip: String get() =
        if (chinese) "导入 ZIP"
        else "Import ZIP"

    fun importBundledLibraries(value: Any?): String =
        if (chinese) "导入内置原生库：$value"
        else "Import bundled libraries: $value"

    val loadingLibraries: String get() =
        if (chinese) "正在读取原生库…"
        else "Loading libraries…"

    val noLibrariesImported: String get() =
        if (chinese) "尚未导入原生库组件"
        else "No libraries imported"

    fun androidApiComponents(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "$arg1 · Android API $arg2+ · $arg3 个组件"
        else "$arg1 · Android API $arg2+ · $arg3 components"

    val removeGroup: String get() =
        if (chinese) "移除整组"
        else "Remove group"

    val libraryRemovalWarning: String get() =
        if (chinese) "需要这些库的实例可能无法启动，直到重新导入匹配的 ZIP。"
        else "Affected instances may fail to launch until you import a matching ZIP."

    val removeOlderLibraries: String get() =
        if (chinese) "建议移除旧版原生库"
        else "Remove older libraries?"

    val supersededLibrariesHint: String get() =
        if (chinese) "新导入的组件声明以下已安装库存在替代或已知风险，建议彻底移除以防误切回旧版本："
        else "The imported package flags these libraries as superseded or potentially unsafe. Remove them to avoid switching back accidentally."

    fun replacement(value: Any?): String =
        if (chinese) "  替换为：$value\n"
        else "  Replacement: $value\n"

    fun reason(value: Any?): String =
        if (chinese) "  原因：$value"
        else "  Reason: $value"

    val removeOldVersions: String get() =
        if (chinese) "移除旧版"
        else "Remove old versions"

    val keepForNow: String get() =
        if (chinese) "暂不移除"
        else "Keep for now"

    val globalGameSettings: String get() =
        if (chinese) "全局游戏设置"
        else "Global game settings"

    val launcherSettings: String get() =
        if (chinese) "启动器设置"
        else "Launcher settings"

    val about: String get() =
        if (chinese) "关于"
        else "About"

    val refreshFileStatus: String get() =
        if (chinese) "刷新文件状态"
        else "Refresh file status"

    val externalAppStorageUnavailable: String get() =
        if (chinese) "应用外部存储不可用"
        else "External app storage unavailable"

    val instanceFolder: String get() =
        if (chinese) "实例目录"
        else "Instance folder"

    val instanceFolderHint: String get() =
        if (chinese) "实例目录（留空使用应用专属目录）"
        else "Instance folder (leave blank for app storage)"

    fun defaultInstancePath(value: Any?): String =
        if (chinese) "默认位置：$value/versions"
        else "Default: $value/versions"

    val instanceFolderWarning: String get() =
        if (chinese) "自定义路径直接存放实例，切换不会移动文件。依赖库与资源始终保存在应用目录。卸载会删除默认目录内的存档。"
        else "A custom folder holds instances directly. Switching folders does not move files. Libraries and assets stay in app storage. Uninstalling deletes saves in the default folder."

    val customInstanceFolder: String get() =
        if (chinese) "自定义实例目录"
        else "Custom instance folder"

    val allowAllFilesAccess: String get() =
        if (chinese) "授予所有文件访问权限"
        else "Allow all files access"

    val quickStartAndTroubleshooting: String get() =
        if (chinese) "快速上手与排查"
        else "Quick start and troubleshooting"

    val quickStartAccounts: String get() =
        if (chinese) "1. 版本与账号：在「版本库」安装游戏（支持原版、Fabric 与 NeoForge，MC 26.3+），在首页添加离线或微软账号。国内下载慢可在「启动器设置」切换 BMCLAPI。"
        else "1. Install Minecraft 26.3+ (vanilla, Fabric or NeoForge) under Versions. Add an offline or Microsoft account on Home. In China, try BMCLAPI under Launcher settings for faster downloads."

    val quickStartEnvironment: String get() =
        if (chinese) "2. 环境检测：首次使用需在「Java 运行时」与「Vulkan 驱动」中检测并选中可用项；若系统驱动异常，可使用带 Turnip 的安装包或导入外部驱动。"
        else "2. Check and select a Java runtime and Vulkan driver before your first launch. If the system driver fails, try the Turnip APK or import a driver."

    val quickStartTouch: String get() =
        if (chinese) "3. 画面与触控：如画面被挖孔/圆角遮挡，可在「全局游戏设置 → 游戏画面」微调留白；进游戏后点触控设置按钮可调灵敏度与查看手势说明。"
        else "3. Adjust side padding in Global game settings if corners or camera cutouts obscure the game. Open Touch settings in game for sensitivity and gestures."

    val quickStartLogs: String get() =
        if (chinese) "4. 日志与存档：游戏日志位于实例目录的 logs/latest.log 与 crash-reports/。默认实例目录随卸载清除，重要存档建议配置自定义实例目录。"
        else "4. Find logs/latest.log and crash-reports/ in the instance folder. Uninstalling deletes the default folder. Use a custom folder for important saves."

    val tutorialReset: String get() =
        if (chinese) "已重置：下次启动游戏时将重新显示触控引导"
        else "Touch tutorial will appear on next launch"

    val resetTouchTutorial: String get() =
        if (chinese) "重置游戏内触控引导"
        else "Reset touch tutorial"

    val fillInGameOptions: String get() =
        if (chinese) "自动填写游戏选项"
        else "Fill in game options"

    val fillGameOptionsHint: String get() =
        if (chinese) "安装或修复时只追加 options.txt 中缺失的选项。已有空值也会保留，关闭开关后不写入对应选项。"
        else "Installation and repair only add missing options to options.txt. Existing values, even blank ones, are preserved. Disabled options are skipped."

    val gameLanguage: String get() =
        if (chinese) "游戏语言"
        else "Game language"

    val gameLanguageCode: String get() =
        if (chinese) "游戏语言代码"
        else "Game language code"

    val languageCodeHint: String get() =
        if (chinese) "例如 zh_cn，留空时不写入语言"
        else "e.g. en_us. Leave blank to skip."

    val invalidLanguageCharacters: String get() =
        if (chinese) "仅支持字母、数字和下划线"
        else "Use letters, digits and underscores only"

    val enableFullscreen: String get() =
        if (chinese) "启用全屏"
        else "Enable fullscreen"

    val downloadSources: String get() =
        if (chinese) "下载源设置"
        else "Download sources"

    val downloadSourceHint: String get() =
        if (chinese) "使用默认会保留原始下载链接。修改后在下一批需要下载的文件上生效；版本列表不会自动刷新。"
        else "Default keeps the original URLs. Changes apply to the next download batch. Refresh the version list manually."

    val baseGame: String get() =
        if (chinese) "游戏本体"
        else "Base game"

    val noReadableFilesShared: String get() =
        if (chinese) "分享内容中没有可读取的文件"
        else "No readable files shared"

    val identifyingSharedFile: String get() =
        if (chinese) "正在识别分享的文件…"
        else "Identifying shared file…"

    fun importingComponent(value: Any?): String =
        if (chinese) "正在导入$value…"
        else "Importing $value…"

    val layoutImportFinished: String get() =
        if (chinese) "布局导入已结束"
        else "Layout import finished"

    val nativeLibrariesImported: String get() =
        if (chinese) "游戏原生库已导入"
        else "Native libraries imported"

    val removingOlderLibraries: String get() =
        if (chinese) "正在移除旧版原生库…"
        else "Removing older libraries…"

    val olderLibrariesRemoved: String get() =
        if (chinese) "旧版原生库已移除"
        else "Older libraries removed"

    val importFailed: String get() =
        if (chinese) "导入失败"
        else "Import failed"

    val importComponent: String get() =
        if (chinese) "导入组件"
        else "Import component"

    fun importComponentTitle(value: Any?): String =
        if (chinese) "导入$value"
        else "Import $value"

    val chooseImportType: String get() =
        if (chinese) "选择导入类型"
        else "Choose import type"

    val jreName: String get() =
        if (chinese) "JRE 名称"
        else "JRE name"

    val driverImportHint: String get() =
        if (chinese) "识别为 ARM64 动态库，导入后可检测 Vulkan 兼容性。"
        else "ARM64 shared library detected. Check Vulkan compatibility after importing."

    val nativeLibraryWarning: String get() =
        if (chinese) "原生库会在游戏进程中运行，请确认文件来源。"
        else "Libraries run in the game process. Verify their source."

    val ok: String get() =
        if (chinese) "确定"
        else "OK"

    val clearFinished: String get() =
        if (chinese) "清除已结束"
        else "Clear finished"

    val noBackgroundTasks: String get() =
        if (chinese) "暂无后台任务"
        else "No background tasks"

    val running: String get() =
        if (chinese) "进行中"
        else "Running"

    val finished: String get() =
        if (chinese) "已结束"
        else "Finished"

    val pending: String get() =
        if (chinese) "待确认"
        else "Pending"

    val canceling: String get() =
        if (chinese) "正在取消"
        else "Canceling"

    val completed: String get() =
        if (chinese) "已完成"
        else "Completed"

    val failed: String get() =
        if (chinese) "失败"
        else "Failed"

    val taskCanceled: String get() =
        if (chinese) "已取消"
        else "Canceled"

    val openTaskDetails: String get() =
        if (chinese) "打开任务详情"
        else "Open task details"

    fun currentStage(value: Any?): String =
        if (chinese) "当前阶段 · $value"
        else "Current stage · $value"

    val completedStages: String get() =
        if (chinese) "已完成 · "
        else "Completed · "

    fun failedStage(value: Any?): String =
        if (chinese) "失败阶段 · $value"
        else "Failed stage · $value"

    val cancelTask: String get() =
        if (chinese) "取消任务"
        else "Cancel task"

    val updateVanillaConfiguration: String get() =
        if (chinese) "更新原版配置"
        else "Update vanilla configuration"

    fun vanillaUpdatePrompt(arg1: Any?, arg2: Any?): String =
        if (chinese) "实例 $arg1 使用 Minecraft $arg2。上游原版配置的 SHA-1 已变化，更新后将校验并修复所需的游戏文件。"
        else "Instance $arg1 uses Minecraft $arg2. The upstream configuration SHA-1 changed. Updating will verify and repair the required files."

    val updateAndRepair: String get() =
        if (chinese) "更新并修复"
        else "Update and repair"

    val skipForNow: String get() =
        if (chinese) "暂不更新"
        else "Skip for now"

    val fullLog: String get() =
        if (chinese) "完整日志"
        else "Full log"

    val errorSummary: String get() =
        if (chinese) "错误摘要"
        else "Error summary"

    val runInBackground: String get() =
        if (chinese) "后台运行"
        else "Run in background"

    val collapse: String get() =
        if (chinese) "收起"
        else "Collapse"

    val expand: String get() =
        if (chinese) "展开"
        else "Expand"

    fun logEntryCount(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "$arg1 · $arg2 条 · $arg3"
        else "$arg1 · $arg2 entries · $arg3"

    val newestFirst: String get() =
        if (chinese) "最新记录在前"
        else "Newest first"

    val preparingTask: String get() =
        if (chinese) "准备任务"
        else "Preparing task"

    val filePreparationIncomplete: String get() =
        if (chinese) "文件准备未完成"
        else "File preparation incomplete"

    val fileVerificationFailed: String get() =
        if (chinese) "文件校验失败"
        else "File verification failed"

    fun acrossErrorTypes(value: Any?): String =
        if (chinese) "等 $value 类错误"
        else " across $value error types"

    fun fileSummary(arg1: Any?, arg2: Any?, arg3: Any?, arg4: Any?): String =
        if (chinese) "$arg1 个已完成，$arg2 个未完成\n$arg3$arg4"
        else "$arg1 completed, $arg2 incomplete\n$arg3$arg4"

    val minecraftAssetServer: String get() =
        if (chinese) "Minecraft 资源服务器"
        else "Minecraft asset server"

    val server: String get() =
        if (chinese) "服务器"
        else "server"

    fun cannotResolveAddress(value: Any?): String =
        if (chinese) "无法解析 ${value}地址"
        else "Cannot resolve $value address"

    fun cannotResolveHostAddress(value: Any?): String =
        if (chinese) "无法解析 $value 地址"
        else "Cannot resolve $value address"

    fun connectionToTimedOut(value: Any?): String =
        if (chinese) "连接 $value 超时"
        else "Connection to $value timed out"

    fun cannotConnectTo(value: Any?): String =
        if (chinese) "无法连接 $value"
        else "Cannot connect to $value"

    fun returnedHttp(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 返回 HTTP $arg2"
        else "$arg1 returned HTTP $arg2"

    val insufficientStorage: String get() =
        if (chinese) "设备存储空间不足"
        else "Insufficient storage"

    val readingExistingVersionNames: String get() =
        if (chinese) "正在读取已有版本名称"
        else "Reading existing version names"

    val downloadSource: String get() =
        if (chinese) "下载源"
        else "Download source"

    val refreshVersions: String get() =
        if (chinese) "刷新版本"
        else "Refresh versions"

    val instanceName: String get() =
        if (chinese) "实例名称"
        else "Instance name"

    val noVersionsHint: String get() =
        if (chinese) "暂无可安装的版本，请刷新或检查下载源。"
        else "No versions available. Refresh or check the download source."

    val taskLog: String get() =
        if (chinese) "任务日志"
        else "Task log"

    val versionLookupLog: String get() =
        if (chinese) "版本查询日志"
        else "Version lookup log"

    val installThisVersion: String get() =
        if (chinese) "安装此版本"
        else "Install version"

    val grantFileAccess: String get() =
        if (chinese) "授予文件访问权限"
        else "Grant file access"

    val selectMinecraftVersion: String get() =
        if (chinese) "选择 Minecraft 版本"
        else "Select Minecraft version"

    fun loadingVersions(value: Any?): String =
        if (chinese) "正在读取 $value 版本"
        else "Loading $value versions"

    fun failedToLoadVersions(arg1: Any?, arg2: Any?): String =
        if (chinese) "读取 $arg1 版本失败：$arg2"
        else "Failed to load $arg1 versions: $arg2"

    val retry: String get() =
        if (chinese) "重试"
        else "Retry"

    fun noLoaderForThisMinecraftVersion(value: Any?): String =
        if (chinese) "$value 暂无此 Minecraft 版本的 Loader"
        else "No $value loader for this Minecraft version"

    val refreshLoaders: String get() =
        if (chinese) "刷新 Loader"
        else "Refresh loaders"

    val stable: String get() =
        if (chinese) "稳定"
        else "Stable"

    val preview: String get() =
        if (chinese) "预览"
        else "Preview"

    fun loaderVersion(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 · $arg2"
        else "$arg1 · $arg2"

    val loadingVersionManifest: String get() =
        if (chinese) "正在读取版本清单"
        else "Loading version manifest"

    val backgroundProgressHint: String get() =
        if (chinese) "任务在后台继续，可从侧栏查看进度。"
        else "Task running in background. Check progress in the sidebar."

    val viewBackgroundTasks: String get() =
        if (chinese) "查看后台任务"
        else "View background tasks"

    fun appStorageRestricted(value: Any?): String =
        if (chinese) "系统文件管理器无法直接访问应用专属目录：$value"
        else "System file manager cannot open app storage directly: $value"

    val allowAllFilesAccessFirst: String get() =
        if (chinese) "请先授予所有文件访问权限"
        else "Allow all files access first"

    val versionFolderMissing: String get() =
        if (chinese) "版本文件夹不存在"
        else "Version folder missing"

    fun noFileManager(value: Any?): String =
        if (chinese) "未找到支持打开该文件夹的文件管理器：$value"
        else "No file manager can open this folder: $value"

    fun verifyingFiles(arg1: Any?, arg2: Any?): String =
        if (chinese) "校验已有文件 $arg1 / $arg2"
        else "Verifying files $arg1 / $arg2"

    fun downloadingFiles(arg1: Any?, arg2: Any?, arg3: Any?, arg4: Any?): String =
        if (chinese) "下载 $arg1 / $arg2 个文件 · $arg3$arg4"
        else "Downloading $arg1 / $arg2 files · $arg3$arg4"

    val cannotCheckForVanillaUpdates: String get() =
        if (chinese) "无法检查实例原版更新"
        else "Cannot check for vanilla updates"

    val instanceOrVersionManifestChanged: String get() =
        if (chinese) "实例或版本清单已变化"
        else "Instance or version manifest changed"

    fun updateInstanceConfiguration(value: Any?): String =
        if (chinese) "更新原版配置 · $value"
        else "Update vanilla configuration · $value"

    val upstreamVanillaConfigurationUpdated: String get() =
        if (chinese) "上游原版配置已更新"
        else "Upstream vanilla configuration updated"

    val skipForThisSession: String get() =
        if (chinese) "本次会话暂不更新"
        else "Skip for this session"

    val versionManifestChanged: String get() =
        if (chinese) "版本清单已变化"
        else "Version manifest changed"

    val updateFailed: String get() =
        if (chinese) "更新失败"
        else "Update failed"

    val install: String get() =
        if (chinese) "安装"
        else "Install"

    val repair: String get() =
        if (chinese) "修复"
        else "Repair"

    fun taskFailedWithName(value: Any?): String =
        if (chinese) "${value}失败"
        else "$value failed"

    val checkInstanceFolder: String get() =
        if (chinese) "实例目录已切换，请在版本库确认后重试"
        else "Instance folder changed. Check Versions and try again."

    val installCanceled: String get() =
        if (chinese) "操作已取消，已下载文件会保留，可从版本管理中修复"
        else "Canceled. Downloaded files were kept. Resume with Repair under Versions."

    fun operationComplete(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 ${arg2}完成"
        else "$arg1 $arg2 complete"

    val enterAVersionName: String get() =
        if (chinese) "请输入版本名称"
        else "Enter a version name"

    val removeLeadingOrTrailingWhitespace: String get() =
        if (chinese) "名称首尾不能有空白"
        else "Remove leading or trailing whitespace"

    val nameCannotEndWithAPeriod: String get() =
        if (chinese) "名称不能以点结尾"
        else "Name cannot end with a period"

    val invalidVersionNameCharacters: String get() =
        if (chinese) "名称不能包含路径分隔符或特殊字符"
        else "Name cannot contain path separators or special characters"

    val nameTooLong: String get() =
        if (chinese) "名称过长"
        else "Name too long"

    val refreshLocalVersions: String get() =
        if (chinese) "刷新本地版本"
        else "Refresh local versions"

    fun versionCount(value: Any?): String =
        if (chinese) "$value 个版本"
        else "$value versions"

    val noGameVersionsYet: String get() =
        if (chinese) "还没有游戏版本"
        else "No game versions yet"

    val firstInstallHint: String get() =
        if (chinese) "安装第一个 Minecraft 版本，然后返回首页启动游戏。"
        else "Install your first Minecraft version, then launch it from Home."

    val versionIsolationHint: String get() =
        if (chinese) "支持原版、Fabric 和 NeoForge，每个版本独立保存存档与模组。"
        else "Vanilla, Fabric and NeoForge supported. Each version keeps its own saves and mods."

    val selected: String get() =
        if (chinese) "当前启动"
        else "Selected"

    fun manageVersion(value: Any?): String =
        if (chinese) "管理 $value"
        else "Manage $value"

    val openVersionFolder: String get() =
        if (chinese) "打开版本文件夹"
        else "Open version folder"

    val renameVersionAction: String get() =
        if (chinese) "重命名"
        else "Rename"

    val deleteVersion: String get() =
        if (chinese) "删除版本"
        else "Delete version"

    val renameVersion: String get() =
        if (chinese) "重命名版本"
        else "Rename version"

    val versionName: String get() =
        if (chinese) "版本名称"
        else "Version name"

    val versionNameHint: String get() =
        if (chinese) "名称与版本文件夹保持一致"
        else "The name matches the version folder"

    val confirmVersionDeletion: String get() =
        if (chinese) "删除版本？"
        else "Delete version?"

    fun deleteVersionWarning(value: Any?): String =
        if (chinese) "将永久删除“$value”及其存档、模组、配置和截图，无法恢复。"
        else "This permanently deletes “$value” and its saves, mods, settings and screenshots."

    val checkForVanillaUpdatesAutomatically: String get() =
        if (chinese) "自动检查原版更新"
        else "Check for vanilla updates automatically"

    val cannotReadInstanceSettings: String get() =
        if (chinese) "无法读取实例设置"
        else "Cannot read instance settings"

    val cannotDetermineTotalDeviceMemory: String get() =
        if (chinese) "无法获取有效的设备总内存"
        else "Cannot determine total device memory"

    fun metadataDownloadFailed(value: Any?): String =
        if (chinese) "元数据下载失败：$value"
        else "Metadata download failed: $value"

    fun skippedAssetIndex(value: Any?): String =
        if (chinese) "[skip] assets/indexes/$value.json（未开启 assets 下载）"
        else "[skip] assets/indexes/$value.json (asset downloads disabled)"

    fun ruleProfileOsArch(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "规则画像：$arg1（os=$arg2, arch=$arg3"
        else "Rule profile: $arg1 (os=$arg2, arch=$arg3"

    fun nativeUsingBundledNativeComponents(value: Any?): String =
        if (chinese) "[native] 使用启动器提供的原生组件：$value"
        else "[native] Using bundled native components: $value"

    fun pathOutsideGameDirectory(value: Any?): String =
        if (chinese) "文件路径越出游戏目录：$value"
        else "Path outside game directory: $value"

    val assetIndexLacksObjectsField: String get() =
        if (chinese) "asset index 里没有 objects 字段"
        else "Asset index lacks objects field"

    fun skippingAssetWithNoValidHash(value: Any?): String =
        if (chinese) "asset object $value 没有可用的 hash，已跳过"
        else "Skipping asset $value with no valid hash"

    val readingVersionManifest: String get() =
        if (chinese) "读取版本清单"
        else "Reading version manifest"

    val readingVersionConfiguration: String get() =
        if (chinese) "读取版本配置"
        else "Reading version configuration"

    val readingModLoaderConfiguration: String get() =
        if (chinese) "读取模组加载器配置"
        else "Reading mod loader configuration"

    val clientAndLibraries: String get() =
        if (chinese) "客户端与依赖库"
        else "Client and libraries"

    val readingAssetIndex: String get() =
        if (chinese) "读取资源索引"
        else "Reading asset index"

    val gameAssetFiles: String get() =
        if (chinese) "游戏资源文件"
        else "Game asset files"

    val processingLoaderFiles: String get() =
        if (chinese) "处理加载器文件"
        else "Processing loader files"

    val installComplete: String get() =
        if (chinese) "完成"
        else "Done"

    val clientFiles: String get() =
        if (chinese) "客户端文件"
        else "Client files"

    val gameLibraries: String get() =
        if (chinese) "游戏依赖库"
        else "Game libraries"

    val gameAssets: String get() =
        if (chinese) "游戏资源"
        else "Game assets"

    val modLoaderFiles: String get() =
        if (chinese) "模组加载器文件"
        else "Mod loader files"

    val missing: String get() =
        if (chinese) "缺失"
        else "missing"

    val damaged: String get() =
        if (chinese) "损坏"
        else "damaged"

    val unreadable: String get() =
        if (chinese) "无法读取"
        else "unreadable"

    val gameFiles: String get() =
        if (chinese) "游戏文件"
        else "Game files"

    val missingOrDamaged: String get() =
        if (chinese) "缺失或损坏"
        else "missing or damaged"

    fun moreIssues(value: Any?): String =
        if (chinese) "（另有 $value 项问题）"
        else " ($value more issues)"

    fun gameFileCheckFailed(arg1: Any?, arg2: Any?, arg3: Any?): String =
        if (chinese) "游戏文件校验失败：$arg1（$arg2）$arg3"
        else "Game file check failed: $arg1 ($arg2)$arg3"

    fun assetIndex(value: Any?): String =
        if (chinese) "资源索引（$value）"
        else "Asset index ($value)"

    val loggingConfiguration: String get() =
        if (chinese) "日志配置文件"
        else "Logging configuration"

    val assetIndexHashMissing: String get() =
        if (chinese) "版本信息缺少资源索引 SHA-1"
        else "Version metadata missing asset index SHA-1"

    fun assetIndexJson(value: Any?): String =
        if (chinese) "资源索引（$value.json）"
        else "Asset index ($value.json)"

    val assetIndexDamagedOrUnreadable: String get() =
        if (chinese) "资源索引损坏或无法读取"
        else "Asset index damaged or unreadable"

    val assetIndexMissing: String get() =
        if (chinese) "资源索引缺失"
        else "Asset index missing"

    val invalidAssetIndexObject: String get() =
        if (chinese) "资源索引中的对象信息无效"
        else "Invalid asset index object"

    fun andOthersTotal(arg1: Any?, arg2: Any?): String =
        if (chinese) "$arg1 等 $arg2 项"
        else "$arg1 and others ($arg2 total)"

    val fileSizeMismatch: String get() =
        if (chinese) "文件大小不匹配"
        else "File size mismatch"

    val localSha1Missing: String get() =
        if (chinese) "缺少本地 SHA-1 校验值"
        else "Local SHA-1 missing"

    val sha1Mismatch: String get() =
        if (chinese) "SHA-1 不匹配"
        else "SHA-1 mismatch"

    val cannotReadFileOrChecksum: String get() =
        if (chinese) "无法读取文件或校验值"
        else "Cannot read file or checksum"

    fun resourcesTargetFilesMb(arg1: Any?, arg2: Any?): String =
        if (chinese) "[resources] 目标 $arg1 个 / $arg2 MB"
        else "[resources] Target: $arg1 files / $arg2 MB"

    fun installBatchSummary(arg1: Any?, arg2: Any?): String =
        if (chinese) "[install] 第一批：复用 $arg1 个，新下载 $arg2 个"
        else "[install] First batch: $arg1 reused, $arg2 downloaded"

    val skippingAssets: String get() =
        if (chinese) "[assets] 第一批有失败项，跳过资源对象下载（先修好依赖库再说）"
        else "[assets] First batch failed. Skipping asset downloads until libraries are repaired."

    fun assetIndexReadFailure(value: Any?): String =
        if (chinese) "[assets] ✗ 读不出 assets/indexes/$value.json（上一步没下成？）"
        else "[assets] Cannot read assets/indexes/$value.json"

    val reinstallMissingAssets: String get() =
        if (chinese) "资源索引缺失，请重新安装"
        else "Asset index missing. Reinstall this version."

    fun assetsReusedDownloaded(arg1: Any?, arg2: Any?): String =
        if (chinese) "[assets] 复用 $arg1 个，新下载 $arg2 个，"
        else "[assets] $arg1 reused, $arg2 downloaded, "

    fun average(value: Any?): String =
        if (chinese) "平均 $value"
        else "average $value"

    fun invalidSha1For(value: Any?): String =
        if (chinese) "依赖 $value 的 SHA-1 无效"
        else "Invalid SHA-1 for $value"

    fun gameDirectoryNotReadableOrWritable(value: Any?): String =
        if (chinese) "游戏目录不可读写：$value"
        else "Game directory not readable or writable: $value"

    val customFolderPermissionRequired: String get() =
        if (chinese) "自定义实例目录需要所有文件访问权限"
        else "Custom instance folders require all files access"

    val instanceFolderPathMustBeAbsolute: String get() =
        if (chinese) "实例目录必须是绝对路径"
        else "Instance folder path must be absolute"

    val instanceFolderInsideApp: String get() =
        if (chinese) "请选择应用目录以外的独立实例目录"
        else "Choose a separate instance folder outside app storage"

    val loaderVersionMismatch: String get() =
        if (chinese) "加载器配置与原版版本不匹配"
        else "Loader configuration does not match vanilla version"

    val loaderFileNameMismatch: String get() =
        if (chinese) "加载器配置与文件名不匹配"
        else "Loader configuration does not match filename"

    val vanillaClientOverride: String get() =
        if (chinese) "加载器配置不能覆盖原版客户端"
        else "Loader configuration cannot replace vanilla client"

    val multipleLoaderConfigs: String get() =
        if (chinese) "实例目录包含多个加载器配置"
        else "Multiple loader configurations in instance folder"

    val separateConfigsRequired: String get() =
        if (chinese) "请使用独立的原版与加载器配置"
        else "Use separate vanilla and loader configurations"

    val repairVersionJson: String get() =
        if (chinese) "读不到版本 JSON，请修复此实例"
        else "Cannot read version JSON. Repair this instance."

    val invalidGameLanguage: String get() =
        if (chinese) "游戏语言应为语言代码，例如 zh_cn 或 en_us"
        else "Enter a game language code such as zh_cn or en_us"

    val selectAModLoaderVersion: String get() =
        if (chinese) "未选择模组加载器版本"
        else "Select a mod loader version"

    val instanceFolderChanged: String get() =
        if (chinese) "实例目录已切换"
        else "Instance folder changed"

    val originalLoaderRequired: String get() =
        if (chinese) "单文件实例需使用其原有加载器配置"
        else "Single-file instances require the original loader configuration"

    val differentLoader: String get() =
        if (chinese) "此实例使用其他模组加载器"
        else "This instance uses another mod loader"

    val vanillaConfigurationMissing: String get() =
        if (chinese) "实例缺少原版配置"
        else "Vanilla configuration missing"

    val minecraftVersionChangedForThisInstance: String get() =
        if (chinese) "实例的 Minecraft 版本已变化"
        else "Minecraft version changed for this instance"

    val refreshVanillaManifest: String get() =
        if (chinese) "实例原版配置已变化，请刷新版本清单"
        else "Vanilla configuration changed. Refresh the version manifest."

    val instanceBusyTryAgainLater: String get() =
        if (chinese) "此实例正在准备启动或管理中，请稍后重试。"
        else "Instance busy. Try again later."

    val missingVersionJson: String get() =
        if (chinese) "缺少版本 JSON"
        else "Missing version JSON"

    val cannotReadVersionJson: String get() =
        if (chinese) "无法读取版本 JSON"
        else "Cannot read version JSON"

    val versionDirectoryMissing: String get() =
        if (chinese) "版本目录不存在"
        else "Version directory missing"

    val fabricVersionMismatch: String get() =
        if (chinese) "Fabric 启动配置与请求版本不匹配"
        else "Fabric profile does not match requested version"

    val fabricProfileMissingDependencies: String get() =
        if (chinese) "Fabric 启动配置缺少依赖列表"
        else "Fabric profile missing dependencies"

    val invalidNeoforgeManifest: String get() =
        if (chinese) "无效的 NeoForge 版本清单"
        else "Invalid NeoForge manifest"

    val neoforgeReleaseDoesNotMatchSelection: String get() =
        if (chinese) "NeoForge 发布信息与所选版本不匹配"
        else "NeoForge release does not match selection"

    val invalidInstallerChecksum: String get() =
        if (chinese) "缺少唯一的 NeoForge 安装包校验信息"
        else "Expected a single NeoForge installer checksum"

    val invalidNeoforgeInstallerSize: String get() =
        if (chinese) "无效的 NeoForge 安装包大小"
        else "Invalid NeoForge installer size"

    val neoforgeInstallerDownloadFailed: String get() =
        if (chinese) "NeoForge 安装包下载失败"
        else "NeoForge installer download failed"

    val neoforgeInstallerVersionMismatch: String get() =
        if (chinese) "NeoForge 安装包与所选版本不匹配"
        else "NeoForge installer version mismatch"

    val unsupportedNeoforgeClientInstallationFormat: String get() =
        if (chinese) "暂不支持此 NeoForge 客户端安装格式"
        else "Unsupported NeoForge client installation format"

    val invalidNeoforgeInstanceVersion: String get() =
        if (chinese) "无效的 NeoForge 实例版本"
        else "Invalid NeoForge instance version"

    val neoforgeClientPatch: String get() =
        if (chinese) "NeoForge 客户端补丁"
        else "NeoForge client patch"

    val missingNeoforgeClientPatch: String get() =
        if (chinese) "NeoForge 客户端补丁缺失"
        else "Missing NeoForge client patch"

    val neoforgePatchVerificationFailed: String get() =
        if (chinese) "NeoForge 客户端补丁损坏或校验未通过"
        else "NeoForge client patch damaged or verification failed"

    val neoforgeDependencyDownloadFailed: String get() =
        if (chinese) "NeoForge 附加依赖下载失败"
        else "NeoForge dependency download failed"

    val unsupportedNeoforgePatchFormat: String get() =
        if (chinese) "不支持的 NeoForge 补丁格式"
        else "Unsupported NeoForge patch format"

    fun duplicateClientPatch(value: Any?): String =
        if (chinese) "重复的客户端补丁：$value"
        else "Duplicate client patch: $value"

    fun incompatibleClientAndPatch(value: Any?): String =
        if (chinese) "客户端与补丁不兼容：$value"
        else "Incompatible client and patch: $value"

    fun patchSourceVerificationFailed(value: Any?): String =
        if (chinese) "补丁源校验失败：$value"
        else "Patch source verification failed: $value"

    val invalidAssetIndexSha1: String get() =
        if (chinese) "资源索引 SHA-1 无效"
        else "Invalid asset index SHA-1"

    fun skipExcludedByProfileRules(value: Any?): String =
        if (chinese) "[skip] $value（rules 判定为当前画像不需要）"
        else "[skip] $value (excluded by profile rules)"

    val versionDetailsMissing: String get() =
        if (chinese) "版本缺少基本信息"
        else "Version details missing"

    val clientDownloadInformationMissing: String get() =
        if (chinese) "版本缺少客户端下载信息"
        else "Client download information missing"

    val assetIndexInformationMissing: String get() =
        if (chinese) "版本缺少资源索引信息"
        else "Asset index information missing"

    val missingArgumentsOrDependencies: String get() =
        if (chinese) "版本缺少参数或依赖列表"
        else "Missing arguments or dependencies"

    fun dependencyMissingArtifactPath(value: Any?): String =
        if (chinese) "依赖 $value 缺少 artifact 路径"
        else "Dependency $value missing artifact path"

    val missingMavenCoordinates: String get() =
        if (chinese) "依赖缺少 Maven 坐标"
        else "Missing Maven coordinates"

    fun dependencyMissingArtifactDownloadInformation(value: Any?): String =
        if (chinese) "依赖 $value 缺少 artifact 下载信息"
        else "Dependency $value missing artifact download information"

    fun invalidDownloadUrlFor(value: Any?): String =
        if (chinese) "依赖 $value 下载地址无效"
        else "Invalid download URL for $value"

    val expectedJsonArguments: String get() =
        if (chinese) "参数必须是 JSON"
        else "Expected JSON arguments"

    val argumentValueMustBeAString: String get() =
        if (chinese) "参数值必须是字符串"
        else "Argument value must be a string"

    val argumentObjectMissingValue: String get() =
        if (chinese) "参数对象缺少 value"
        else "Argument object missing value"

    val expectedAStringOrObjectArgument: String get() =
        if (chinese) "参数必须是字符串或对象"
        else "Expected a string or object argument"

    val readOnlyVersionArgument: String get() =
        if (chinese) "VersionArgument 仅支持只读反序列化，请直接操作原始 JsonObject"
        else "VersionArgument only supports deserialization. Edit the original JsonObject."

    fun invalidMavenCoordinates(value: Any?): String =
        if (chinese) "无效的 Maven 坐标：$value"
        else "Invalid Maven coordinates: $value"

    fun manifestMissingVersion(value: Any?): String =
        if (chinese) "版本清单里找不到 $value"
        else "Manifest missing version $value"

    val onlyStableReleasesAreSupported: String get() =
        if (chinese) "仅支持正式版（release）"
        else "Only stable releases are supported"

    fun invalidReleaseNumber(value: Any?): String =
        if (chinese) "无效的正式版版本号：$value"
        else "Invalid release number: $value"

    fun versionIsUnsupportedMinimum(arg1: Any?, arg2: Any?): String =
        if (chinese) "版本 $arg1 不在支持范围内（最低 $arg2）"
        else "Version $arg1 is unsupported (minimum $arg2)"

    val metadataUrlMissing: String get() =
        if (chinese) "版本缺少元数据 URL"
        else "Metadata URL missing"

    val metadataSha1Missing: String get() =
        if (chinese) "版本缺少元数据 SHA-1"
        else "Metadata SHA-1 missing"

    val versionJsonSha1Mismatch: String get() =
        if (chinese) "版本 JSON 的 SHA-1 不匹配"
        else "Version JSON SHA-1 mismatch"

    val versionMetadataDiffersFromManifest: String get() =
        if (chinese) "版本元数据与清单不一致"
        else "Version metadata differs from manifest"

    val versionListMissingFromManifest: String get() =
        if (chinese) "版本清单缺少版本列表"
        else "Version list missing from manifest"

    val metadataUrlMissingFromManifest: String get() =
        if (chinese) "版本清单缺少元数据 URL"
        else "Metadata URL missing from manifest"

    val metadataSha1MissingFromManifest: String get() =
        if (chinese) "版本清单缺少元数据 SHA-1"
        else "Metadata SHA-1 missing from manifest"

    val duplicateVersionInManifest: String get() =
        if (chinese) "版本清单包含重复版本"
        else "Duplicate version in manifest"

    fun missingOsVersion(value: Any?): String =
        if (chinese) "规则含 os.version=$value，未提供系统版本，按不命中处理"
        else "Rule specifies os.version=$value but no OS version is available. Treating as unmatched."

    fun assetIndexStats(id: String, count: Int, size: String): String =
        if (chinese) "[assets] 索引 $id：$count 个对象 / $size"
        else "[assets] Index $id: $count objects / $size"

    val listSeparator get() = if (chinese) "、" else ", "
    val launcherLanguage get() = if (chinese) "启动器语言" else "Launcher language"
    val followSystem get() = if (chinese) "跟随系统" else "System default"

    val confirmDriver get() = if (chinese) "请先确认 Vulkan 驱动" else "Confirm the Vulkan driver first"

    val driverReimport get() = if (chinese) "驱动文件已变更，请重新导入" else "Driver file changed. Import it again."

    val probeSendFailed get() = if (chinese) "无法发送检测结果" else "Cannot send check result"

    val probeExited get() = if (chinese) "检测进程意外退出" else "Check process exited unexpectedly"

    val probeFailure get() = if (chinese) "组件检测失败" else "Component check failed"

    val componentMissing get() = if (chinese) "组件文件缺失" else "Component files missing"

    val invalidProbe get() = if (chinese) "检测结果无效" else "Invalid check result"

    val unrecognizedVersion get() = if (chinese) "无法识别 Minecraft 版本" else "Unrecognized Minecraft version"

    val capsCollected get() = if (chinese) "已采集能力" else "Capabilities collected"

    val graphicsComputeQueue get() = if (chinese) "同时支持图形与计算的队列族" else "A queue family supporting both graphics and compute"

    fun deviceReadFailure(operation: String) =
        if (chinese) "读取设备能力失败（$operation）" else "Cannot read device capabilities ($operation)"

    fun unsupportedDriver(version: String) =
        if (chinese) "所选驱动不满足 Minecraft $version 的 Vulkan 要求"
        else "The selected driver does not meet the Vulkan requirements for Minecraft $version"

    val missingLoaderPrefix get() = if (chinese) "\nLoader 缺少：" else "\nMissing from loader: "
}
