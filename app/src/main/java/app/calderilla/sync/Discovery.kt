package app.calderilla.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.net.Inet4Address

/** Anuncia este móvil en la red local (mDNS) y avisa cuando aparece otro con la app abierta. */
class Discovery(context: Context, private val onFound: (deviceId: String, host: String, port: Int) -> Unit) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var ownId = ""
    private var registration: NsdManager.RegistrationListener? = null
    private var browsing: NsdManager.DiscoveryListener? = null

    @Synchronized
    fun start(deviceId: String, port: Int) {
        stop()
        ownId = deviceId
        val service = NsdServiceInfo().apply {
            serviceName = PREFIX + deviceId
            serviceType = TYPE
            this.port = port
        }
        registration = Registration().also { nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, it) }
        browsing = Browser().also { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, it) }
    }

    @Synchronized
    fun stop() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        browsing?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        registration = null
        browsing = null
        pending.clear()
        resolving = false
    }

    private fun idOf(service: NsdServiceInfo): String? =
        // Android añade " (2)" al nombre si cree que está repetido.
        service.serviceName.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.substringBefore(' ')

    @Synchronized
    private fun enqueue(service: NsdServiceInfo) {
        pending += service
        resolveNext()
    }

    /** NsdManager solo admite una resolución a la vez en versiones antiguas. */
    @Suppress("DEPRECATION")
    @Synchronized
    private fun resolveNext() {
        if (resolving) return
        val service = pending.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host
                val id = idOf(info)
                if (host is Inet4Address && id != null) onFound(id, host.hostAddress.orEmpty(), info.port)
                finished()
            }

            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.i(TAG, "No se pudo resolver el servicio: $errorCode")
                finished()
            }
        })
    }

    @Synchronized
    private fun finished() {
        resolving = false
        resolveNext()
    }

    private class Registration : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) = Unit
        override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
            Log.w(TAG, "No se pudo anunciar el servicio: $errorCode")
        }
    }

    private inner class Browser : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) {
            val id = idOf(info)
            if (id != null && id != ownId) enqueue(info)
        }

        override fun onServiceLost(info: NsdServiceInfo) = Unit
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
        override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
            Log.w(TAG, "No se pudo buscar en la red: $errorCode")
        }
    }

    private companion object {
        const val TAG = "Discovery"
        const val TYPE = "_calderilla._tcp"
        const val PREFIX = "calderilla-"
    }
}
