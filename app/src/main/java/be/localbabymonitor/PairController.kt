package be.localbabymonitor

import android.Manifest.permission.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.*
import androidx.lifecycle.*
import be.localbabymonitor.data.setSoundChecked
import be.localbabymonitor.security.*
import be.localbabymonitor.service.*
import kotlinx.coroutines.*

fun Context.needed(role: Role) = buildList {
    if (role == Role.BABY) add(RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33) add(POST_NOTIFICATIONS)
    if (Build.VERSION.SDK_INT >= 37) add(ACCESS_LOCAL_NETWORK)
}.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

class PairController(private val owner: MainActivity) {
    var role by mutableStateOf<Role?>(null)
    var ticket by mutableStateOf<Ticket?>(null)
    var expiry by mutableLongStateOf(0L)
    var busy by mutableStateOf(false)
    var linked by mutableStateOf(false)
    var pending by mutableStateOf(false)
    var phones by mutableStateOf(emptyList<Phone>())
        private set
    var message by mutableIntStateOf(0)
    private var task: Job? = null
    @Volatile private var invite: Enrollment? = null

    suspend fun refresh(choice: Role) {
        val baby = choice == Role.BABY
        val status = withContext(Dispatchers.IO) {
            val vault = Vault(owner)
            if (baby) vault.phones() to false
            else {
                val paired = vault.read(PARENT)
                val peer = (paired ?: vault.read("pending"))?.let(Peer::unpack)
                val phone = peer?.let { Phone(pairingId(digest(it.credentials))) }
                listOfNotNull(phone) to (paired == null && peer != null)
            }
        }
        phones = status.first
        pending = status.second
        linked = phones.isNotEmpty() && !pending
    }

    fun cancel() {
        invite?.cancel()
        task?.cancel()
        ticket = null
        busy = false
        message = 0
    }

    fun editParent(id: String, name: String?) = perform(Role.BABY) {
        Vault(owner).editParent(id,name)
    }

    fun forgetBaby() = perform(Role.PARENT) {
        val vault = Vault(owner)
        vault.save("pending", null)
        vault.save(PARENT, null)
        Monitor.manual = ""
    }

    fun run(choice: Role, text: String = "") = perform(choice) {
        if (choice == Role.BABY) {
            enroll(owner) { value, until, invitation ->
                invite = invitation
                owner.runOnUiThread {
                    if (isActive) { expiry = until; ticket = value }
                }
            }
        } else {
            pair(owner, Ticket.parse(text))
            owner.setSoundChecked(false)
        }
    }

    private fun perform(choice: Role, operation: suspend CoroutineScope.() -> Unit) {
        val active = Monitor.state.value.role
        if (busy || active != null && !(choice == Role.BABY && active == Role.BABY)) return
        busy = true
        message = 0
        task = owner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO,operation)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = R.string.pair_error }
            finally {
                if (isActive) {
                    ticket = null
                    invite = null
                    runCatching { refresh(choice) }.onFailure { message = R.string.failed }
                    busy = false
                }
            }
        }
    }

    fun start(choice: Role) {
        check(Monitor.state.value.role == null)
        check(owner.lifecycle.currentState == Lifecycle.State.RESUMED && !busy)
        check(owner.needed(choice).isEmpty() && (linked || pending))
        owner.startForegroundService(Intent(owner, MonitorService::class.java).setAction(choice.name))
    }
}
