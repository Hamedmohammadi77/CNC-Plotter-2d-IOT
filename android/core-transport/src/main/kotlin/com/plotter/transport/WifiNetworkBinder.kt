package com.plotter.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

interface WifiSocketFactoryProvider {
    fun wifiSocketFactory(): SocketFactory?
    fun isWifiDirectBound(): Boolean
    fun observeWifiBinding(): Flow<Boolean>
}

class AndroidWifiNetworkBinder(context: Context) : WifiSocketFactoryProvider {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val boundWifiNetwork = AtomicReference<Network?>(null)

    override fun wifiSocketFactory(): SocketFactory? =
        resolveWifiNetwork()?.socketFactory

    override fun isWifiDirectBound(): Boolean =
        resolveWifiNetwork() != null

    override fun observeWifiBinding(): Flow<Boolean> = callbackFlow {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                boundWifiNetwork.set(network)
                trySend(true)
            }

            override fun onLost(network: Network) {
                if (boundWifiNetwork.compareAndSet(network, null)) {
                    trySend(resolveWifiNetwork() != null)
                }
            }
        }

        trySend(resolveWifiNetwork() != null)
        try {
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: SecurityException) {
            trySend(false)
        }

        awaitClose {
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (_: IllegalArgumentException) {
            }
            boundWifiNetwork.set(null)
        }
    }

    private fun resolveWifiNetwork(): Network? {
        val tracked = boundWifiNetwork.get()
        if (tracked != null && isDirectWifi(tracked)) return tracked
        val active = connectivityManager.activeNetwork ?: return null
        return if (isDirectWifi(active)) active else null
    }

    private fun isDirectWifi(network: Network): Boolean {
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }
}