package com.spincyclecast.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.spincyclecast.shared.LinkProtocol

/** Advertises the TV Companion's link on the home network over NSD (DNS-SD), so the Ride Hub can find it. */
class NsdAdvertiser(private val context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener? = null

    /** Advertises the link listening on [port]. */
    fun advertise(port: Int) {
        val service = NsdServiceInfo().apply {
            serviceName = context.getString(R.string.app_name)
            serviceType = LinkProtocol.NSD_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(service: NsdServiceInfo) {
                Log.i(LOG_TAG, "Advertising the link as ${service.serviceName} on port $port")
            }

            override fun onRegistrationFailed(service: NsdServiceInfo, errorCode: Int) {
                Log.e(LOG_TAG, "Couldn't advertise the link: error $errorCode")
            }

            override fun onServiceUnregistered(service: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(service: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        registration = listener
    }

    /** Stops advertising, if it was. */
    fun stop() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
    }
}
