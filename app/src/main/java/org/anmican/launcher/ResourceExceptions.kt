/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import androidx.annotation.StringRes

/** Keep the resource and arguments until a consumer requests the failure description. */
internal class InvalidInput(
    @StringRes val reason: Int,
    vararg val arguments: Any?,
) : IllegalArgumentException() {
    override val message get() = appString(reason, *arguments)
}

internal class InvalidState(
    @StringRes val reason: Int,
    vararg val arguments: Any?,
) : IllegalStateException() {
    override val message get() = appString(reason, *arguments)
}
