@file:Suppress("DEPRECATION")
package be.localbabymonitor.discovery

import android.content.Context
import android.net.*
import android.net.nsd.*
import android.os.Build
import android.util.Patterns
import kotlinx.coroutines.*
import java.io.Closeable
import java.net.*

data class Endpoint(val host: String, val port: Int)

class Lan(private val context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val type = "_localbaby._tcp."
    private val network = cm.allNetworks.firstOrNull {
        val caps = cm.getNetworkCapabilities(it)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    } ?: error("Wi-Fi")
    private val links = checkNotNull(cm.getLinkProperties(network))
    private val addresses = links.linkAddresses.filter {
        !it.address.isLinkLocalAddress && !it.address.isLoopbackAddress
    }.sortedBy { it.address is Inet6Address }
    val local = addresses.first().address
    fun current() = cm.getLinkProperties(network)?.linkAddresses == links.linkAddresses
    fun address(text: String): InetAddress {
        require(Patterns.IP_ADDRESS.matcher(text).matches() ||
            (text.contains(':') && text.matches(Regex("[a-fA-F0-9:]{2,45}"))))
        val addr = InetAddress.getByName(text)
        require(!addr.isMulticastAddress && !addr.isAnyLocalAddress && !addr.isLoopbackAddress)
        require(addresses.any { sameSubnet(it.address.address, addr.address, it.prefixLength) })
        return addr
    }
    fun connect(socket: Socket, endpoint: Endpoint) {
        val addr = address(endpoint.host)
        network.bindSocket(socket)
        socket.connect(InetSocketAddress(addr, endpoint.port), 2500)
    }
    fun listen() = ServerSocket(0, 4, local).apply { soTimeout = 500 }

    fun advertise(id: String, port: Int): Closeable {
        val info = NsdServiceInfo().apply {
            serviceName = "LB1-$id"
            serviceType = type
            this.port = port
            if (Build.VERSION.SDK_INT >= 33) network = this@Lan.network
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(s: NsdServiceInfo, code: Int) {}
            override fun onUnregistrationFailed(s: NsdServiceInfo, code: Int) {}
            override fun onServiceRegistered(s: NsdServiceInfo) {}
            override fun onServiceUnregistered(s: NsdServiceInfo) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
        return Closeable { runCatching { nsd.unregisterService(listener) } }
    }

    suspend fun find(id: String): Endpoint? {
        val result = CompletableDeferred<Endpoint?>()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(s: NsdServiceInfo) {
                if (!s.serviceName.startsWith("LB1-$id") || !result.isActive) return
                runCatching {
                    nsd.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            if (runCatching { address(host) }.isSuccess)
                                result.complete(Endpoint(host, info.port))
                        }
                    })
                }
            }
            override fun onStartDiscoveryFailed(t: String, code: Int) { result.complete(null) }
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStopDiscoveryFailed(t: String, code: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
        }
        return try {
            if (Build.VERSION.SDK_INT >= 33)
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, network, context.mainExecutor, discovery)
            else nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, discovery)
            withTimeoutOrNull(2200) { result.await() }
        } finally {
            result.cancel()
            runCatching { nsd.stopServiceDiscovery(discovery) }
        }
    }
}

// Close the transport on cancellation or deadline, even during a blocking TLS operation.
suspend fun <T> guarded(socket: Socket, lan: Lan, action: suspend (extend: () -> Unit) -> T): T =
    coroutineScope {
        val until = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime() + 6000)
        val guard = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                while (true) {
                    delay(200)
                    if (!lan.current() || android.os.SystemClock.elapsedRealtime() > until.get()) break
                }
            } finally { socket.close() }
        }
        try {
            action { until.set(android.os.SystemClock.elapsedRealtime() + 3500) }
        } finally {
            guard.cancel()
            socket.close()
        }
    }

fun sameSubnet(a: ByteArray, b: ByteArray, bits: Int): Boolean =
    a.size == b.size && bits in 1..a.size * 8 && (0 until bits).all {
        ((a[it / 8].toInt() xor b[it / 8].toInt()) and (128 shr (it % 8))) == 0
    }
