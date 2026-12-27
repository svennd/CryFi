package be.localbabymonitor

import be.localbabymonitor.security.*
import be.localbabymonitor.transport.*
import java.net.*
import be.localbabymonitor.service.*
import be.localbabymonitor.monitoring.Beat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.nio.file.Files
import java.security.*
import java.util.concurrent.*
import javax.net.ssl.*
import org.junit.Assert.*
import org.junit.Test

class TlsTest {
    private fun withIdentity(block: (SSLContext,ByteArray) -> Unit) {
        val dir = Files.createTempDirectory("lb-test").toFile()
        try {
            val file = dir.resolve("identity.p12")
            val pass = "temporary"
            val process = ProcessBuilder(requireNotNull(System.getProperty("java.home")) + "/bin/keytool",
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
            block(server,pin)
        } finally { dir.deleteRecursively() }
    }

    @Test(timeout = 30000) fun pinnedEnrollmentAndAuthentication() = withIdentity { server,pin ->
        val executor = Executors.newSingleThreadExecutor()
        try {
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
        }
    }

    @Test(timeout = 30000) fun babyCanDialOutWhileKeepingItsIdentityRole() = withIdentity { server,pin ->
        val executor = Executors.newSingleThreadExecutor()
        val loopback = InetAddress.getLoopbackAddress()
        val secret = randomBytes(48)
        val stored = Parents.read(digest(secret)).pack()
        try {
            for ((credentials,expected) in listOf(secret to true, randomBytes(48) to false)) {
                ServerSocket(0,1,loopback).use { parent ->
                    parent.soTimeout = 4000
                    val baby = executor.submit<Boolean> {
                        Socket(loopback,parent.localPort).use { socket ->
                            runCatching {
                                val wire = secure(socket,server,false)
                                wire.hello()
                                ParentAccess().join(wire.receive(Kind.AUTH).second,socket) { stored }
                                wire.send(Kind.OK,ByteArray(8))
                            }.isSuccess
                        }
                    }
                    parent.accept().use { socket ->
                        assertEquals(expected,runCatching {
                            secure(socket,tls(pin = pin),true).authenticate(credentials)
                        }.isSuccess)
                    }
                    assertEquals(expected,baby.get(5,TimeUnit.SECONDS))
                }
            }
        } finally { executor.shutdownNow() }
    }

    @Test(timeout = 30000) fun twoLiveTlsParentsAndSelectiveRemoval() = withIdentity { server,pin ->
        runBlocking(Dispatchers.IO) {
            val access = ParentAccess()
            val first = randomBytes(48)
            val second = randomBytes(48)
            var bytes = Parents.read(digest(first)).add(digest(second)).pack()
            val input = Channel<AudioFrame>()
            val hub = MicrophoneHub(this,{ send -> for (frame in input) send(frame) }) { _,_,_ -> }
            val loopback = InetAddress.getLoopbackAddress()
            ServerSocket(0,3,loopback).use { listener ->
                listener.soTimeout = 4000
                val clients = mutableListOf<Socket>()
                suspend fun connect(secret: ByteArray): Wire {
                    val socket = Socket(loopback,listener.localPort)
                    clients.add(socket)
                    val remote = listener.accept()
                    launch {
                        remote.use {
                            try {
                                val wire = secure(remote,server,false)
                                wire.hello()
                                val id = access.join(wire.receive(Kind.AUTH).second,remote) { bytes }
                                try {
                                    val session = randomBytes(8)
                                    wire.send(Kind.OK,session)
                                    val queue = hub.subscribe()
                                    try { transmit(wire,session.number(),{},queue,remote) { System.nanoTime()/1000000 } }
                                    finally { hub.unsubscribe(queue) }
                                } finally { access.leave(id,remote) }
                            } catch (_: java.io.IOException) { /* closed transport */ }
                            catch (_: NoSuchElementException) { /* revoked credentials */ }
                        }
                    }
                    val client = secure(socket,tls(pin = pin),true)
                    val session = client.authenticate(secret).number()
                    val status = Beat.parse(client.receive(Kind.STATUS).second)
                    assertEquals(session,status.session)
                    return client
                }
                fun Wire.nextAudio(): AudioFrame {
                    while (true) {
                        val (kind,body) = receive(Kind.AUDIO,Kind.STATUS,Kind.PING)
                        if (kind == Kind.PING) send(Kind.PONG,body)
                        if (kind == Kind.AUDIO) return AudioCodec.read(packet(kind,body).inputStream())
                    }
                }
                suspend fun emit(i: Long) = withTimeout(3000) {
                    input.send(AudioFrame(i,System.nanoTime(),ShortArray(SAMPLES) { i.toShort() }))
                }
                try {
                    val a = connect(first)
                    emit(0)
                    assertEquals(0L,a.nextAudio().sequence)
                    val b = connect(second)
                    emit(1)
                    val frameA = a.nextAudio()
                    val frameB = b.nextAudio()
                    assertEquals(1L,frameA.sequence)
                    assertEquals(0L,frameB.sequence)
                    assertArrayEquals(frameA.pcm,frameB.pcm)
                    assertEquals(frameA.captureNs,frameB.captureNs)
                    access.edit(pairingId(digest(first)),null,{ bytes },{ bytes = it })
                    assertThrows(java.io.IOException::class.java) { a.nextAudio() }
                    assertTrue(runCatching { connect(first) }.exceptionOrNull() is java.io.IOException)
                    emit(2)
                    assertEquals(1L,b.nextAudio().sequence)
                    assertEquals(setOf(pairingId(digest(second))),access.connected.value)
                } finally { clients.forEach { it.close() } }
            }
        }
    }
}
