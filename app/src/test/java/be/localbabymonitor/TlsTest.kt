package be.localbabymonitor

import be.localbabymonitor.security.*
import be.localbabymonitor.transport.*
import java.net.*
import java.nio.file.Files
import java.security.*
import java.util.concurrent.*
import javax.net.ssl.*
import org.junit.Assert.*
import org.junit.Test

class TlsTest {
    @Test(timeout = 30000) fun pinnedEnrollmentAndAuthentication() {
        val dir = Files.createTempDirectory("lb-test").toFile()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val file = dir.resolve("identity.p12")
            val pass = "temporary"
            val process = ProcessBuilder(System.getProperty("java.home") + "/bin/keytool",
                "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-alias", "device",
                "-dname", "CN=loopback", "-keystore", file.path, "-storepass", pass,
                "-storetype", "PKCS12", "-validity", "1").redirectErrorStream(true).start()
            assertEquals(process.inputStream.bufferedReader().readText(), 0, process.waitFor())
            val keys = KeyStore.getInstance("PKCS12")
            file.inputStream().use { keys.load(it,pass.toCharArray()) }
            val server = tls(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, pass.toCharArray())
            }.keyManagers)
            val pin = digest(keys.getCertificate("device").encoded)
            val secret = randomBytes(48)
            val token = randomBytes(32)
            val enroll = Enrollment(100,token.copyOf())
            var verifier: ByteArray? = null
            val loopback = InetAddress.getLoopbackAddress()
            ServerSocket(0, 1, loopback).use { listener ->
                listener.soTimeout = 4000
                fun exchange(expected: ByteArray, credential: ByteArray, invitation: ByteArray?): Boolean {
                    val result = executor.submit<Boolean> {
                        listener.accept().use { socket ->
                            runCatching {
                                val wire = secure(socket,server,false)
                                wire.hello()
                                val (type,body) = wire.receive(Kind.AUTH, Kind.PAIR)
                                if (type == Kind.PAIR) enroll.accept(10,body) { verifier = it }
                                else require(MessageDigest.isEqual(verifier, digest(body)))
                                wire.send(Kind.OK,ByteArray(8))
                            }.isSuccess
                        }
                    }
                    val client = Socket(loopback,listener.localPort).use { socket ->
                        runCatching {
                            secure(socket,tls(pin = expected),true).authenticate(credential,invitation)
                        }.isSuccess
                    }
                    val accepted = result.get(5,TimeUnit.SECONDS)
                    assertEquals(accepted,client)
                    return accepted
                }
                assertFalse(exchange(randomBytes(32), secret, token))
                assertNull(verifier)
                assertTrue(exchange(pin, secret, token))
                assertFalse(exchange(pin, secret, token))
                assertFalse(exchange(pin, randomBytes(48), null))
                assertTrue(exchange(pin, secret, null))
            }
        } finally {
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }
}
