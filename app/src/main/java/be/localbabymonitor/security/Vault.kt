package be.localbabymonitor.security

import android.content.Context
import android.security.keystore.*
import android.util.AtomicFile
import java.io.File
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.KeyManagerFactory

class Vault(context: Context) {
    private companion object { val fileLock = Any() }
    private val directory = context.noBackupFilesDir
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(): Key = store.getKey("storage", null) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder("storage", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        generateKey()
    }
    fun publicId(): ByteArray = read("discovery-id") ?: randomBytes(12).also { save("discovery-id", it) }
    fun identity(): ByteArray {
        if (!store.containsAlias("identity")) {
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder("identity", KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_NONE, "SHA-256", "SHA-384", "SHA-512")
                    .setCertificateNotBefore(Date(0)).setCertificateNotAfter(Date(System.currentTimeMillis() + 315576000000L)).build())
                generateKeyPair()
            }
        }
        return digest(store.getCertificate("identity").encoded)
    }
    fun server() = tls(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
        init(store, null)
    }.keyManagers)

    fun read(name: String): ByteArray? = synchronized(fileLock) {
        val file = AtomicFile(File(directory, name))
        if (!file.baseFile.exists()) return@synchronized null
        val bytes = file.readFully()
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOf(12)))
            updateAAD(name.toByteArray())
            doFinal(bytes, 12, bytes.size - 12)
        }
    }
    fun save(name: String, bytes: ByteArray?) = synchronized(fileLock) {
        val file = AtomicFile(File(directory, name))
        if (bytes == null) { file.delete(); check(!file.baseFile.exists()); return@synchronized }
        val payload = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key())
            updateAAD(name.toByteArray())
            iv + doFinal(bytes)
        }
        val stream = file.startWrite()
        try {
            stream.write(payload)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        check(read(name)!!.contentEquals(bytes))
    }
}
