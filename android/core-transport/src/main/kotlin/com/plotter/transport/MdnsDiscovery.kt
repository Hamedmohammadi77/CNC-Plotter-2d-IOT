package com.plotter.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class DiscoveredPlotter(
    val serviceName: String,
    val host: String,
    val port: Int
)

interface PlotterDiscovery {
    fun discover(): Flow<List<DiscoveredPlotter>>
}

class AndroidMdnsDiscovery(context: Context) : PlotterDiscovery {
    private val nsdManager =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager

    override fun discover(): Flow<List<DiscoveredPlotter>> = callbackFlow {
        val found = ConcurrentHashMap<String, DiscoveredPlotter>()
        val executor = Executors.newSingleThreadExecutor()
        val activeCallbacks = mutableListOf<Any>()

        fun emitSnapshot() {
            trySend(found.values.sortedBy { it.serviceName })
        }

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (found.remove(serviceInfo.serviceName) != null) {
                    emitSnapshot()
                }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_plotter._tcp")) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val cb = object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                        override fun onServiceLost() {
                            found.remove(serviceInfo.serviceName)
                            emitSnapshot()
                        }
                        override fun onServiceInfoCallbackUnregistered() = Unit
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            val addr = info.hostAddresses.firstOrNull { it is Inet4Address }
                                ?: info.hostAddresses.firstOrNull()
                            val host = addr?.hostAddress ?: return
                            found[info.serviceName] = DiscoveredPlotter(info.serviceName, host, info.port)
                            emitSnapshot()
                        }
                    }
                    synchronized(activeCallbacks) { activeCallbacks.add(cb) }
                    nsdManager.registerServiceInfoCallback(serviceInfo, executor, cb)
                } else {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val host = info.host?.hostAddress ?: return
                                found[info.serviceName] = DiscoveredPlotter(info.serviceName, host, info.port)
                                emitSnapshot()
                            }
                        }
                    )
                }
            }
        }

        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (_: Exception) {
            trySend(emptyList())
            close()
        }

        awaitClose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                synchronized(activeCallbacks) {
                    for (cb in activeCallbacks) {
                        if (cb is NsdManager.ServiceInfoCallback) {
                            try {
                                nsdManager.unregisterServiceInfoCallback(cb)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    activeCallbacks.clear()
                }
            }
            try {
                nsdManager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
            }
            executor.shutdownNow()
        }
    }

    companion object {
        const val SERVICE_TYPE: String = "_plotter._tcp."
    }
}