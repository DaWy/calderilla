package app.calderilla.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.CopyOnWriteArraySet

/** Conexiones limitadas a la red local. La app nunca abre un socket hacia una dirección pública. */
class LocalNetwork(context: Context, private val onChange: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val networks = CopyOnWriteArraySet<Network>()
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networks += network
            onChange()
        }

        override fun onLost(network: Network) {
            networks -= network
        }
    }

    fun start() {
        if (registered) return
        // Sin exigir acceso a Internet: basta con que los dos móviles compartan Wi-Fi.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        registered = true
    }

    fun stop() {
        if (!registered) return
        connectivity.unregisterNetworkCallback(callback)
        networks.clear()
        registered = false
    }

    /**
     * Prueba primero por la Wi-Fi explícitamente (si no tiene Internet, Android enviaría el tráfico
     * por los datos móviles) y después por la ruta normal, que cubre el caso de ser el punto de acceso.
     */
    fun connect(host: String, port: Int): Socket {
        val address = InetAddress.getByName(host)
        if (!address.isLocal()) throw IOException("Dirección fuera de la red local")
        val target = InetSocketAddress(address, port)
        var failure: IOException? = null
        for (network in networks.toList() + null) {
            val socket = Socket()
            try {
                network?.bindSocket(socket)
                socket.connect(target, CONNECT_TIMEOUT)
                socket.soTimeout = READ_TIMEOUT
                return socket
            } catch (e: IOException) {
                socket.close()
                failure = e
            }
        }
        throw failure ?: IOException("Sin conexión")
    }

    companion object {
        private const val CONNECT_TIMEOUT = 2_500
        const val READ_TIMEOUT = 15_000
        private val notLocalInterfaces = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "v4-", "dummy")

        fun InetAddress.isLocal(): Boolean {
            val uniqueLocalV6 = address.size == 16 && (address[0].toInt() and 0xFE) == 0xFC
            return isSiteLocalAddress || isLinkLocalAddress || isLoopbackAddress || uniqueLocalV6
        }

        /** Direcciones por las que otro móvil puede encontrarnos, sin contar datos móviles ni VPN. */
        fun ownAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { nic -> nic.isUp && !nic.isLoopback && notLocalInterfaces.none(nic.name::startsWith) }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is Inet4Address && it.isSiteLocalAddress }
                .mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
    }
}
