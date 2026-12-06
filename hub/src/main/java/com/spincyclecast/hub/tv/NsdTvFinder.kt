package com.spincyclecast.hub.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.spincyclecast.shared.LinkProtocol
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Finds the TV Companion on the home network over NSD (DNS-SD), as it advertises its link. */
class NsdTvFinder(context: Context) : TvFinder {
    private val nsd = context.getSystemService(NsdManager::class.java)

    override fun find(): Flow<TvAddress?> = callbackFlow {
        trySend(null)
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                resolve(service) { address -> trySend(address) }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                trySend(null)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                trySend(null)
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsd.discoverServices(LinkProtocol.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
        awaitClose { runCatching { nsd.stopServiceDiscovery(discovery) } }
    }.distinctUntilChanged()

    // resolveService is deprecated from Android 14 but still works, and minSdk is 31.
    @Suppress("DEPRECATION")
    private fun resolve(service: NsdServiceInfo, onResolved: (TvAddress) -> Unit) {
        nsd.resolveService(
            service,
            object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress ?: return
                    onResolved(TvAddress(host, resolved.port))
                }

                override fun onResolveFailed(service: NsdServiceInfo, errorCode: Int) = Unit
            },
        )
    }
}
