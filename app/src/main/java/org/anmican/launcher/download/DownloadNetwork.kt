/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DownloadNetworkType { Unmetered, Metered, Offline }

interface DownloadNetworkMonitor {
    val state: StateFlow<DownloadNetworkType>
    fun current(): DownloadNetworkType = state.value
}

interface DownloadNetworkGuard {
    suspend fun shouldPauseOnMetered(): Boolean
    fun onPausedForMetered(handle: DownloadHandle)
    fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean)
}

internal fun classifyNetworkCapabilities(
    hasInternet: Boolean,
    isNotMetered: Boolean,
): DownloadNetworkType = when {
    !hasInternet -> DownloadNetworkType.Offline
    isNotMetered -> DownloadNetworkType.Unmetered
    else -> DownloadNetworkType.Metered
}

class AndroidDownloadNetworkMonitor(context: Context) : DownloadNetworkMonitor {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val lock = Any()
    private var activeNetwork: Network? = connectivityManager?.activeNetwork
    private val mutableState = MutableStateFlow(readCurrentLocked())
    override val state: StateFlow<DownloadNetworkType> = mutableState.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val cm = connectivityManager ?: return
            synchronized(lock) {
                activeNetwork = network
                cm.getNetworkCapabilities(network)?.let { mutableState.value = classify(it) }
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            synchronized(lock) {
                activeNetwork = network
                mutableState.value = classify(networkCapabilities)
            }
        }

        override fun onLost(network: Network) {
            val cm = connectivityManager ?: return
            synchronized(lock) {
                if (activeNetwork != network) return
                val current = cm.activeNetwork
                activeNetwork = current
                mutableState.value = if (current == null) {
                    DownloadNetworkType.Offline
                } else {
                    classify(cm.getNetworkCapabilities(current))
                }
            }
        }
    }

    init {
        connectivityManager?.registerDefaultNetworkCallback(callback)
    }

    override fun current(): DownloadNetworkType = synchronized(lock) {
        val next = readCurrentLocked()
        mutableState.value = next
        next
    }

    fun close() {
        try {
            connectivityManager?.unregisterNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // Callback was already unregistered or not registered.
        }
    }

    private fun readCurrentLocked(): DownloadNetworkType {
        val cm = connectivityManager ?: return DownloadNetworkType.Unmetered
        val network = cm.activeNetwork
        activeNetwork = network
        return classify(cm.getNetworkCapabilities(network))
    }

    private fun classify(capabilities: NetworkCapabilities?): DownloadNetworkType {
        if (capabilities == null) return DownloadNetworkType.Offline
        return classifyNetworkCapabilities(
            hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isNotMetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        )
    }
}
