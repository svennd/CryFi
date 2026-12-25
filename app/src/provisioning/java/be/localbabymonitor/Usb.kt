package be.localbabymonitor

import android.app.KeyguardManager
import be.localbabymonitor.data.rememberRole
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import androidx.lifecycle.*
import be.localbabymonitor.security.Vault
import be.localbabymonitor.security.MAX_PARENTS
import be.localbabymonitor.service.*
import java.io.File
import kotlinx.coroutines.*


@Suppress("DEPRECATION")
internal fun MainActivity.handleUsb() {
    lifecycleScope.launch {
        lifecycle.withResumed { }
        val dir = noBackupFilesDir
        val request = File(dir, "usb-request")
        val response = File(dir, "usb-response")
        val nonceFile = File(dir, "usb-last")
        val cmd = withContext(Dispatchers.IO) {
            if (response.exists() && System.currentTimeMillis() - response.lastModified() > 15000) response.delete()
            if (!request.exists()) return@withContext null
            runCatching {
                val text = request.inputStream().use { input ->
                    val bytes = ByteArray(97)
                    String(bytes, 0, input.read(bytes))
                }
                check(request.delete())
                val parsed = Request.parse(text, System.currentTimeMillis()/1000)
                require(!nonceFile.exists() || nonceFile.readLines().none { it == parsed.nonce })
                nonceFile.writeText(((if (nonceFile.exists()) nonceFile.readLines() else emptyList()) +
                    parsed.nonce).takeLast(64).joinToString("\n"))
                parsed
            }.getOrNull()
        } ?: return@launch
        val result = try {
            check(!getSystemService(KeyguardManager::class.java).isDeviceLocked)
            check(lifecycle.currentState == Lifecycle.State.RESUMED)
            val cm = getSystemService(ConnectivityManager::class.java)
            val wifi = cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            val missing = needed(Role.BABY)
            val state = Monitor.state.value
            check(state.role != Role.PARENT)
            setup.refresh(Role.BABY)
            check(lifecycle.currentState == Lifecycle.State.RESUMED)
            when (cmd.command) {
                Command.status, Command.diagnostics -> {
                    val battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    "api=${Build.VERSION.SDK_INT} wifi=$wifi missing=$missing paired=${setup.linked} phase=${state.phase} battery=$battery endpoint=${state.endpoint}"
                }
                Command.configure -> {
                    check(state.role == null && !setup.busy)
                    withContext(Dispatchers.IO) { Vault(applicationContext).identity() }
                    setup.role = Role.BABY
                    rememberRole(Role.BABY)
                    "Baby identity ready"
                }
                Command.pair -> {
                    check(state.role == null && setup.phones.size < MAX_PARENTS && !setup.busy && missing.isEmpty() && wifi)
                    setup.role = Role.BABY
                    rememberRole(Role.BABY)
                    setup.run(Role.BABY)
                    withTimeout(8000) { while (setup.ticket == null && setup.busy) delay(50) }
                    check(lifecycle.currentState == Lifecycle.State.RESUMED)
                    checkNotNull(setup.ticket).export()
                }
                Command.start -> {
                    check(wifi && state.role == null && missing.isEmpty())
                    setup.start(Role.BABY)
                    withTimeout(5000) { while (Monitor.state.value.role != Role.BABY) delay(100) }
                    "Baby service started. Check status for parent connection."
                }
                Command.stop -> {
                    setup.cancel()
                    stopService(android.content.Intent(this@handleUsb, MonitorService::class.java))
                    "Stop requested"
                }
            }
        } catch (_: Exception) {
            "ERROR Unlock phone, check permissions, Wi-Fi and pairing state. Use status for details."
        }
        withContext(Dispatchers.IO) {
            val tmp = File(dir, "usb-result-tmp")
            tmp.writeText("${cmd.nonce} $result\n")
            check(tmp.renameTo(response))
        }
        try { delay(15000) } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                if (response.exists() && runCatching { response.readText().startsWith(cmd.nonce) }.getOrDefault(false))
                    response.delete()
            }
        }
    }
}
