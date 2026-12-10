/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import kotlinx.serialization.Serializable

@Serializable
data class LauncherAccount(val id: String, val name: String, val type: AccountType, val skinHash: String? = null)

@Serializable
enum class AccountType { OFFLINE, MICROSOFT }
