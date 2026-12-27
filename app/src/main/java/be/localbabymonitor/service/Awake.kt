package be.localbabymonitor.service

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import java.io.Closeable

// Held only while monitoring. Open audio keeps the processor awake, but reconnecting
// and the loss alarm must also run on time when no audio is open and the screen is off.
class Awake(context: Context) : Closeable {
    private val power = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CryFi:monitoring").apply { setReferenceCounted(false) }

    // From Android 14 the system honours this only while the screen is on. The parent's
    // playback buffer covers power saving there.
    @Suppress("DEPRECATION")
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        .createWifiLock(if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "CryFi:monitoring").apply { setReferenceCounted(false) }

    // Monitoring runs all night and ends only when stopped, so no timeout applies.
    @SuppressLint("WakelockTimeout")
    fun acquire() {
        power.acquire()
        wifi.acquire()
    }

    override fun close() {
        if (wifi.isHeld) wifi.release()
        if (power.isHeld) power.release()
    }
}
