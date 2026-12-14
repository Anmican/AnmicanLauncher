/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.annotation.StringRes
import org.anmican.launcher.R
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.GameInstance.NameIssue
import org.anmican.launcher.version.InstanceManager

@StringRes
internal fun NameIssue.messageRes(): Int = when (this) {
    NameIssue.BLANK -> R.string.enter_a_version_name
    NameIssue.OUTER_WHITESPACE -> R.string.remove_leading_or_trailing_whitespace
    NameIssue.TRAILING_DOT -> R.string.name_cannot_end_with_a_period
    NameIssue.INVALID_CHARACTER -> R.string.invalid_version_name_characters
    NameIssue.TOO_LONG -> R.string.name_too_long
}

@StringRes
internal fun Exception.instanceNameMessageRes(): Int? = when (this) {
    is GameInstance.InvalidNameException -> issue.messageRes()
    is InstanceManager.NameOccupiedException -> R.string.name_already_in_use
    else -> null
}
