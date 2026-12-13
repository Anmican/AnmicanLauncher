/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import org.anmican.launcher.Messages
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.GameInstance.NameIssue
import org.anmican.launcher.version.InstanceManager

internal val INSTANCE_NAME_OCCUPIED_MESSAGE get() = Messages.nameAlreadyInUse

internal fun NameIssue.message(): String = when (this) {
    NameIssue.BLANK -> Messages.enterAVersionName
    NameIssue.OUTER_WHITESPACE -> Messages.removeLeadingOrTrailingWhitespace
    NameIssue.TRAILING_DOT -> Messages.nameCannotEndWithAPeriod
    NameIssue.INVALID_CHARACTER -> Messages.invalidVersionNameCharacters
    NameIssue.TOO_LONG -> Messages.nameTooLong
}

internal fun Exception.instanceNameMessage(): String? = when (this) {
    is GameInstance.InvalidNameException -> issue.message()
    is InstanceManager.NameOccupiedException -> INSTANCE_NAME_OCCUPIED_MESSAGE
    else -> null
}
