/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.vulkan.KnownVulkanDrivers

/** A confirmation belongs to one operation and one measured digest. */
internal class DriverRiskPrompt {
    data class Request(val identity: KnownVulkanDrivers.Identity) {
        internal val decision = CompletableDeferred<Boolean>()
    }

    private val mutableRequest = MutableStateFlow<Request?>(null)
    val request = mutableRequest.asStateFlow()

    suspend fun approveImport(identity: KnownVulkanDrivers.Identity): Boolean {
        if (identity.known) return true
        val pending = Request(identity)
        if (!mutableRequest.compareAndSet(null, pending))
            throw InvalidState(R.string.driver_confirmation_pending)
        return try {
            pending.decision.await()
        } finally {
            mutableRequest.compareAndSet(pending, null)
        }
    }

    fun respond(request: Request, accepted: Boolean) {
        if (mutableRequest.value === request) request.decision.complete(accepted)
    }
}
