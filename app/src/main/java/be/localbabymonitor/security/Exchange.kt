package be.localbabymonitor.security

import android.content.Context
import android.os.SystemClock.elapsedRealtime
import be.localbabymonitor.discovery.*
import be.localbabymonitor.transport.*
import kotlinx.coroutines.*
import java.net.*
import javax.net.ssl.*

const val BABY = "authorized-parent"
const val PARENT = "paired-baby"
const val PAIRING_MS = 300000L

class Peer(val pin: ByteArray, val credentials: ByteArray, val address: Endpoint, val identifier: ByteArray) {
    val id get() = encode(identifier)
    fun at(endpoint: Endpoint) = Peer(pin, credentials, endpoint, identifier)
    fun pack() = pin + credentials + identifier + "${address.host}|${address.port}".toByteArray()
    companion object {
        fun unpack(data: ByteArray): Peer {
            val p = String(data.copyOfRange(92, data.size)).split('|')
            return Peer(data.copyOf(32), data.copyOfRange(32, 80), Endpoint(p[0], p[1].toInt()), data.copyOfRange(80,92))
        }
    }
}

fun secure(socket: Socket, ctx: SSLContext, client: Boolean): Wire {
    val ssl = ctx.socketFactory.createSocket(socket, socket.inetAddress.hostAddress, socket.port, true) as SSLSocket
    return ssl.negotiate(client)
}

suspend fun enroll(context: Context, show: (Ticket, Long, Enrollment) -> Unit) {
    val vault = Vault(context)
    check(vault.phones().size < MAX_PARENTS)
    val pin = vault.identity()
    val tls = vault.server()
    val lan = Lan(context)
    lan.listen().use { listener ->
        val expiry = elapsedRealtime() + PAIRING_MS
        val invite = Enrollment(expiry)
        var accepted = false
        try {
            show(Ticket(lan.local.hostAddress!!, listener.localPort, pin, invite.issue(), vault.publicId()), expiry, invite)
            while (elapsedRealtime() < expiry) {
                currentCoroutineContext().ensureActive()
                check(lan.current())
                val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                try {
                    guarded(socket, lan) {
                        lan.address(socket.inetAddress.hostAddress!!)
                        val wire = secure(socket, tls, false)
                        wire.hello()
                        invite.accept(elapsedRealtime(), wire.receive(Kind.PAIR).second) { vault.addParent(it); accepted = true }
                        wire.send(Kind.OK, randomBytes(8))
                    }
                    return
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (accepted) return
                    delay(350)
                }
            }
            error("Expired")
        } finally { invite.cancel() }
    }
}

suspend fun pair(context: Context, ticket: Ticket) {
    val vault = Vault(context)
    check(vault.read(PARENT) == null)
    val peer = Peer(ticket.pin, randomBytes(48), Endpoint(ticket.host, ticket.port), ticket.identifier)
    // The invitation port closes after pairing. Remember where monitoring will listen.
    val record = peer.at(Endpoint(ticket.host, STREAM_PORT)).pack()
    val lan = Lan(context)
    val socket = Socket()
    guarded(socket, lan) {
        lan.connect(socket, peer.address)
        val wire = secure(socket, tls(pin = peer.pin), true)
        vault.save("pending", record)
        wire.authenticate(peer.credentials, ticket.token)
        vault.save(PARENT, record)
        vault.save("pending", null)
    }
}
