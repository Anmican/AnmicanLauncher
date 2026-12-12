/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.summaryTitle
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.files.ResourceVerificationIssue

sealed interface LaunchError {
    val summary: String

    companion object {
        internal fun from(instanceId: String, error: Exception): LaunchError = when (error) {
            is NativePackagesMissing -> NativePackages(error.requirements)
            is ResourceVerificationException ->
                ResourceVerification(instanceId, error.issues.summaryTitle(), error.issues)
            else -> {
                val detail = error.message?.takeIf { it.isNotBlank() } ?: "启动失败，请重试。"
                General(detail.lineSequence().first().trim().ifEmpty { "启动失败" }, detail)
            }
        }
    }

    data class ResourceVerification(
        val instanceId: String,
        override val summary: String,
        val issues: List<ResourceVerificationIssue>,
    ) : LaunchError

    data class General(
        override val summary: String,
        val detail: String = summary,
    ) : LaunchError

    data class NativePackages(val requirements: List<String>) : LaunchError {
        override val summary = "缺少适配的 Android 原生库"
    }
}

data class LauncherUiState(
    val selectedInstanceId: String? = null,
    val versionDirectory: InstanceDirectorySnapshot = InstanceDirectorySnapshot(),
    val scanningInstalled: Boolean = false,
    val launchProgress: String? = null,
    val launchError: LaunchError? = null,
    val managingVersion: Boolean = false,
    val gameSidePaddingPx: Int = 0,
    val defaultGameSidePaddingPx: Int = 0,
    val settingsReady: Boolean = false,
    val message: String? = null,
) {
    val installedVersions get() = versionDirectory.versions
    val busy: Boolean get() = !settingsReady || launchProgress != null || managingVersion
    val launchVersionId: String? get() = installedVersions.firstOrNull { it.id == selectedInstanceId && it.launchable }?.id
    internal fun canLaunch(
        runtimesReady: Boolean,
        hasAccount: Boolean,
        accountBusy: Boolean
    ): Boolean =
        !busy && !accountBusy && hasAccount &&
                !scanningInstalled && runtimesReady && launchVersionId != null
}

