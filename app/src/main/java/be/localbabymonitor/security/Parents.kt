package be.localbabymonitor.security

import kotlinx.coroutines.flow.*
import java.io.*
import java.security.MessageDigest

const val MAX_PARENTS = 4

// Display the same non-secret identifier on both phones. Never display a verifier.
fun pairingId(verifier: ByteArray) = encode(digest(verifier)).take(8)
data class Phone(val id: String, val name: String = "")

class Parents private constructor(private val entries: List<Entry>) {
    private class Entry(val verifier: ByteArray, val name: String) {
        val id = pairingId(verifier)
    }
    val phones get() = entries.map { Phone(it.id,it.name) }

    fun authenticate(credentials: ByteArray): String {
        require(credentials.size == 48)
        val candidate = digest(credentials)
        return entries.single { MessageDigest.isEqual(it.verifier,candidate) }.id
    }

    fun add(verifier: ByteArray): Parents {
        require(verifier.size == 32 && entries.size < MAX_PARENTS)
        val item = Entry(verifier.copyOf(),"")
        require(entries.none { it.id == item.id })
        return Parents(entries + item)
    }

    fun edit(id: String, name: String?): Parents {
        val item = entries.single { it.id == id }
        if (name == null) return Parents(entries - item)
        require(name.length <= 32)
        return Parents(entries.map { if (it === item) Entry(it.verifier,name.trim()) else it })
    }

    fun pack(): ByteArray? {
        if (entries.isEmpty()) return null
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { data ->
            data.writeByte(1)
            data.writeByte(entries.size)
            for (entry in entries) {
                data.write(entry.verifier)
                data.writeUTF(entry.name)
            }
        }
        return out.toByteArray()
    }

    companion object {
        fun read(bytes: ByteArray?): Parents {
            var result = Parents(emptyList())
            if (bytes == null) return result
            // The original single-parent file stored exactly one SHA-256 digest.
            if (bytes.size == 32) return result.add(bytes)
            DataInputStream(bytes.inputStream()).use { data ->
                require(data.readUnsignedByte() == 1)
                val count = data.readUnsignedByte()
                require(count in 1..MAX_PARENTS)
                repeat(count) {
                    val verifier = ByteArray(32).also(data::readFully)
                    result = result.add(verifier).edit(pairingId(verifier),data.readUTF())
                }
                require(data.read() == -1)
            }
            return result
        }
    }
}

// Authentication and revocation share a lock. A removed phone cannot race a
// new login between the durable write and disconnection of the old session.
class ParentAccess {
    private val sockets = mutableMapOf<String,Closeable>()
    private val online = MutableStateFlow<Set<String>>(emptySet())
    val connected = online.asStateFlow()

    @Synchronized fun phones(load: () -> ByteArray?) = Parents.read(load()).phones

    @Synchronized fun add(verifier: ByteArray,load: () -> ByteArray?,save: (ByteArray?) -> Unit) {
        save(Parents.read(load()).add(verifier).pack())
    }

    @Synchronized fun edit(id: String,name: String?,load: () -> ByteArray?,save: (ByteArray?) -> Unit) {
        save(Parents.read(load()).edit(id,name).pack())
        if (name == null) {
            val socket = sockets.remove(id)
            online.value = sockets.keys.toSet()
            socket?.close()
        }
    }

    @Synchronized fun join(credentials: ByteArray,socket: Closeable,load: () -> ByteArray?): String {
        val id = Parents.read(load()).authenticate(credentials)
        // After a Wi-Fi change the old connection can linger for seconds. The same
        // authenticated phone returning replaces it instead of being refused.
        val previous = sockets.put(id,socket)
        online.value = sockets.keys.toSet()
        previous?.close()
        return id
    }

    @Synchronized fun leave(id: String,socket: Closeable) {
        if (sockets[id] === socket) {
            sockets.remove(id)
            online.value = sockets.keys.toSet()
        }
    }
}

val parentAccess = ParentAccess()
fun Vault.phones() = parentAccess.phones { read(BABY) }
fun Vault.addParent(verifier: ByteArray) = parentAccess.add(verifier,{ read(BABY) },{ save(BABY,it) })
fun Vault.editParent(id: String,name: String?) = parentAccess.edit(id,name,{ read(BABY) },{ save(BABY,it) })
