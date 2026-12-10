/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.GameInstance.NameIssue
import org.anmican.launcher.version.InstanceManager

internal const val INSTANCE_NAME_OCCUPIED_MESSAGE = "名称已存在"

internal fun NameIssue.message(): String = when (this) {
    NameIssue.BLANK -> "请输入版本名称"
    NameIssue.OUTER_WHITESPACE -> "名称首尾不能有空白"
    NameIssue.TRAILING_DOT -> "名称不能以点结尾"
    NameIssue.INVALID_CHARACTER -> "名称不能包含路径分隔符或特殊字符"
    NameIssue.TOO_LONG -> "名称过长"
}

internal fun Exception.instanceNameMessage(): String? = when (this) {
    is GameInstance.InvalidNameException -> issue.message()
    is InstanceManager.NameOccupiedException -> INSTANCE_NAME_OCCUPIED_MESSAGE
    else -> null
}
