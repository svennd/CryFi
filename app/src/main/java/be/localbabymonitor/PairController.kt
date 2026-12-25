package be.localbabymonitor

import android.Manifest.permission.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.*
import androidx.lifecycle.*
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
    var message by mutableIntStateOf(0)
    private var task: Job? = null
    @Volatile private var invite: Enrollment? = null

    suspend fun refresh(choice: Role) {
        val baby = choice == Role.BABY
        val status = withContext(Dispatchers.IO) {
            val vault = Vault(owner)
            (vault.read(if (baby) BABY else PARENT) != null) to (!baby && vault.read("pending") != null)
        }
        linked = status.first
        pending = status.second && !linked
    }

    fun cancel() {
        invite?.cancel()
        task?.cancel()
        ticket = null
        busy = false
        message = 0
    }

    fun run(choice: Role, text: String = "", remove: Boolean = false) {
        check(!busy && Monitor.state.value.role == null)
        busy = true
        message = 0
        task = owner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (remove) {
                        val vault = Vault(owner)
                        if (choice == Role.BABY) vault.save(BABY, null)
                        else { vault.save("pending", null); vault.save(PARENT, null); Monitor.manual = "" }
                    } else if (choice == Role.BABY) {
                        enroll(owner) { value, until, invitation ->
                            invite = invitation
                            owner.runOnUiThread {
                                if (isActive) { expiry = until; ticket = value }
                            }
                        }
                    } else pair(owner, Ticket.parse(text))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = R.string.pair_error }
            finally {
                if (isActive) {
                    ticket = null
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
