package com.archieapps.calendar.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

class Connectivity(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    val online: Boolean
        get() {
            val active = manager?.activeNetwork ?: return false

            return manager.getNetworkCapabilities(active)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }

    fun changes(): Flow<Boolean> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(online)
            }

            override fun onUnavailable() {
                trySend(false)
            }
        }

        trySend(online)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        manager?.registerNetworkCallback(request, callback)

        awaitClose { runCatching { manager?.unregisterNetworkCallback(callback) } }
    }.conflate().distinctUntilChanged()
}
