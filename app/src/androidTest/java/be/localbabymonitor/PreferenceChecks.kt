package be.localbabymonitor

import androidx.datastore.preferences.core.*
import be.localbabymonitor.audio.*
import be.localbabymonitor.data.*
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject

/** Reopen a scratch store to exercise disk persistence without touching the actual phone settings. */
fun checkPreferences(cache: File) = runBlocking {
    val file = File(cache,"preview-${System.nanoTime()}.preferences_pb")
    val options = Settings(Mode.VOX,automatic = true,baseline = -58,explained = true,
        restored = true,connected = false,lowBattery = false,drainAlert = false).withSensitivity(.8f)
    val key = stringPreferencesKey("options")
    repeat(2) { pass ->
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            if (pass == 0) {
                check(store.rememberedRole(emptySet()) == null)
                check(store.loadOptions() == Settings())
                store.rememberRole(Role.BABY)
                store.rememberRole(Role.PARENT)
                store.saveOptions(options)
            } else {
                check(store.rememberedRole(setOf(Role.BABY)) == Role.PARENT)
                check(store.loadOptions() == options)
                for (mode in listOf("FIXED","ADAPTIVE","ADAPTIVE")) {
                    store.edit { prefs ->
                        val legacy = JSONObject(prefs[key]!!)
                        if (legacy.getString("mode") == "ADAPTIVE") legacy.remove("baseline")
                        legacy.put("mode",mode)
                        for (field in listOf("automatic","explained","invalid","mute","hysteresis","lowBattery","drainAlert","restored","connected")) legacy.remove(field)
                        prefs[key] = legacy.toString()
                    }
                    val result = store.loadOptions()
                    check(!result.restored && result.connected && result.lowBattery && result.drainAlert)
                    if (mode == "FIXED") check(result.mode == Mode.VOX && !result.automatic)
                    else if (result.baseline != null) check(result.mode == Mode.VOX && result.automatic)
                    else check(result.mode == Mode.CONTINUOUS && result.calibrationInvalid)
                }
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
    file.delete()
    Unit
}
