package be.localbabymonitor.security

import be.localbabymonitor.transport.Wire
import java.security.*
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.*

fun randomBytes(count: Int) = ByteArray(count).also(SecureRandom()::nextBytes)
fun digest(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
fun decode(value: String, size: Int) = Base64.getUrlDecoder().decode(value).also {
    require(it.size == size && encode(it) == value)
}

class Ticket(val host: String, val port: Int, val pin: ByteArray, val token: ByteArray, val identifier: ByteArray = randomBytes(12)) {
    val id get() = encode(identifier)
    fun export() = "LB1|$id|$host|$port|${encode(pin)}|${encode(token)}"
    companion object {
        fun parse(text: String): Ticket {
            require(text.length <= 256)
            val p = text.trim().split('|')
            require(p.size == 6 && p[0] == "LB1" && p[2].matches(Regex("[a-fA-F0-9:.]{2,45}")))
            return Ticket(p[2], p[3].toInt(), decode(p[4], 32), decode(p[5], 32), decode(p[1], 12)).also {
                require(it.port in 1..65535 && p[1] == it.id)
            }
        }
    }
}

class Enrollment(private val expires: Long, private val token: ByteArray = randomBytes(32)) {
    @Synchronized fun issue() = token.copyOf()
    private var used = false
    @Synchronized fun cancel() { used = true; token.fill(0) }
    @Synchronized fun accept(now: Long, request: ByteArray, store: (ByteArray) -> Unit) {
        require(!used && now < expires && request.size == 80)
        require(MessageDigest.isEqual(token, request.copyOf(32)))
        store(digest(request.copyOfRange(32, 80)))
        cancel()
    }
}

class PinnedTrust(private val pin: ByteArray) : X509TrustManager {
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
        throw java.security.cert.CertificateException()
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val cert = chain.singleOrNull() ?: throw java.security.cert.CertificateException()
        cert.checkValidity()
        if (cert.publicKey.algorithm != "EC" || !MessageDigest.isEqual(pin, digest(cert.encoded)))
            throw java.security.cert.CertificateException()
        cert.verify(cert.publicKey)
    }
}

fun tls(keys: Array<KeyManager>? = null, pin: ByteArray? = null): SSLContext =
    SSLContext.getInstance("TLS").apply {
        init(keys, pin?.let { arrayOf<TrustManager>(PinnedTrust(it)) }, SecureRandom())
    }

fun SSLSocket.negotiate(client: Boolean): Wire {
    useClientMode = client
    enabledProtocols = supportedProtocols.filter { it in listOf("TLSv1.3", "TLSv1.2") }.toTypedArray()
    soTimeout = 3500
    tcpNoDelay = true
    startHandshake()
    return Wire(inputStream, outputStream)
}
