@file:Suppress("DEPRECATION")
package be.localbabymonitor.discovery

import android.content.Context
import android.net.*
import android.net.nsd.*
import android.os.Build
import android.util.Patterns
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.Closeable
import java.net.*

// Fixed so a parent on another subnet, where discovery cannot reach, can find the
// baby again after a restart. Below Android's ephemeral port range.
const val STREAM_PORT = 28765
// A parent without a connection waits here for a baby phone behind a second router.
const val PARENT_PORT = 28766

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
    // LinkAddress equality includes IPv6 lifetimes since Android 11. Comparing whole
    // lists would end the session on every router advertisement or address rotation.
    fun current() = cm.getLinkProperties(network)?.linkAddresses?.any { it.address == local } == true
    fun address(text: String): InetAddress {
        require(Patterns.IP_ADDRESS.matcher(text).matches() ||
            (text.contains(':') && text.matches(Regex("[a-fA-F0-9:]{2,45}"))))
        val addr = InetAddress.getByName(text)
        require(!addr.isMulticastAddress && !addr.isAnyLocalAddress && !addr.isLoopbackAddress)
        // Home networks may route between subnets. Pinned TLS and credentials identify the
        // peer. This check only keeps the stream off public addresses.
        require(isPrivate(addr) || addresses.any { sameSubnet(it.address.address, addr.address, it.prefixLength) })
        return addr
    }
    fun connect(socket: Socket, endpoint: Endpoint, timeout: Int = 2500) {
        val addr = address(endpoint.host)
        network.bindSocket(socket)
        socket.connect(InetSocketAddress(addr, endpoint.port), timeout)
    }
    fun listen(port: Int = 0) = bind(local, port).apply { soTimeout = 500 }

    // One probe to a reserved documentation address expires at the second router, whose
    // reply reveals the outer network. It never reaches a real host.
    private fun upstream(): List<String> {
        for (route in listOf(listOf("-I", links.interfaceName.orEmpty()), emptyList())) {
            val process = runCatching {
                ProcessBuilder(listOf("/system/bin/ping", "-n", "-c", "1", "-W", "1", "-t", "2") + route + "192.0.2.1")
                    .redirectErrorStream(true).start()
            }.getOrNull() ?: return emptyList()
            try {
                if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) continue
                val hosts = outerHosts(process.inputStream.bufferedReader().readText(), addresses.map { it.address })
                if (hosts.isNotEmpty()) return hosts
            } finally { process.destroy() }
        }
        return emptyList()
    }

    // Hands over every open connection. The receiver owns and closes the socket.
    suspend fun sweep(port: Int, found: (Socket, Endpoint) -> Unit) = coroutineScope {
        val turns = Semaphore(24)
        for (host in upstream()) launch(Dispatchers.IO) {
            turns.withPermit {
                val socket = Socket()
                val endpoint = Endpoint(host, port)
                if (runCatching { connect(socket, endpoint, 600) }.isSuccess && isActive) found(socket, endpoint)
                else socket.close()
            }
        }
    }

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
            action { until.set(android.os.SystemClock.elapsedRealtime() + 8000) }
        } finally {
            guard.cancel()
            socket.close()
        }
    }

// Falls back to any free port if another app already uses the preferred one.
fun bind(local: InetAddress, port: Int): ServerSocket {
    if (port != 0) {
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(local, port), 4)
            return socket
        } catch (_: BindException) { socket.close() }
    }
    return ServerSocket(0, 4, local)
}

// RFC 1918 IPv4 ranges and IPv6 unique local addresses.
fun isPrivate(addr: InetAddress): Boolean =
    if (addr is Inet4Address) addr.isSiteLocalAddress else addr.address[0].toInt() and 0xfe == 0xfc

// Only a 192.168.x.x network directly above our own qualifies. Providers use other private
// ranges for their own equipment, which must never be scanned.
fun outerHosts(ping: String, own: List<InetAddress>): List<String> {
    val prefix = Regex("""From (192\.168\.\d{1,3}\.)\d{1,3}\b""").find(ping)?.groupValues?.get(1) ?: return emptyList()
    if (own.any { it.hostAddress.orEmpty().startsWith(prefix) }) return emptyList()
    return (1..254).map { "$prefix$it" }
}

fun sameSubnet(a: ByteArray, b: ByteArray, bits: Int): Boolean =
    a.size == b.size && bits in 1..a.size * 8 && (0 until bits).all {
        ((a[it / 8].toInt() xor b[it / 8].toInt()) and (128 shr (it % 8))) == 0
    }
