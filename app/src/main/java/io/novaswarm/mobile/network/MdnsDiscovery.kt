package io.novaswarm.mobile.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class DiscoveredService(
    val serviceName: String,
    val host: String,
    val port: Int,
) {
    val baseUrl: String get() = "http://$host:$port"
}

/**
 * Android NsdManager wrapper discovering NovaSwarm servers via mDNS (`_novaswarm._tcp`).
 */
class MdnsDiscovery(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    fun discover(serviceType: String = "_novaswarm._tcp"): Flow<DiscoveredService> = callbackFlow {
        val manager = nsdManager ?: run {
            close()
            return@callbackFlow
        }
        val normalizedType = if (serviceType.endsWith(".")) serviceType else "$serviceType."

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(service: NsdServiceInfo) {
                try {
                    @Suppress("DEPRECATION")
                    manager.resolveService(
                        service,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit

                            override fun onServiceResolved(info: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val hostAddr = info.host?.hostAddress ?: return
                                trySend(
                                    DiscoveredService(
                                        serviceName = info.serviceName,
                                        host = hostAddr,
                                        port = info.port,
                                    ),
                                )
                            }
                        },
                    )
                } catch (_: Exception) {
                    // Ignore transient NSD resolve failures
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

        try {
            manager.discoverServices(normalizedType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (_: Exception) {
            close()
        }

        awaitClose {
            try {
                manager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
                // Already stopped
            }
        }
    }
}
