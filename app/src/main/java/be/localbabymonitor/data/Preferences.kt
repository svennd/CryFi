package be.localbabymonitor.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import be.localbabymonitor.audio.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

private val Context.preferences by preferencesDataStore("listening")
private val key = stringPreferencesKey("options")

suspend fun Context.saveOptions(s: Settings) {
    val value = JSONObject().apply {
        put("mode", s.mode.name); put("threshold", s.threshold); put("margin", s.margin)
        put("baseline", s.baseline); put("hold", s.holdMs); put("open", s.openMs)
        put("delay", s.delayMs); put("attenuation", s.attenuation); put("alerts", s.alerts)
        put("alertDb", s.alertDb); put("alertMs", s.alertMs); put("cooldown", s.cooldown)
        put("unplug", s.unplug); put("drain", s.drainMinutes)
    }.toString()
    preferences.edit { it[key] = value }
}

suspend fun Context.loadOptions(): Settings = runCatching {
    val j = JSONObject(preferences.data.first()[key] ?: return Settings())
    with(j) {
        Settings(Mode.valueOf(getString("mode")), getInt("threshold"), getInt("margin"),
            if (has("baseline")) getInt("baseline") else null, getInt("hold"), getInt("open"),
            getInt("delay"), getInt("attenuation"), getBoolean("alerts"), getInt("alertDb"),
            getInt("alertMs"), getInt("cooldown"), getBoolean("unplug"), getInt("drain"))
    }
}.getOrDefault(Settings())

private val themeKey = stringPreferencesKey("appearance")
val Context.appearance get() = preferences.data.map { prefs ->
    be.localbabymonitor.Appearance.entries.find { it.name == prefs[themeKey] } ?: be.localbabymonitor.Appearance.SYSTEM
}.distinctUntilChanged()
suspend fun Context.setAppearance(value: be.localbabymonitor.Appearance) {
    preferences.edit { it[themeKey] = value.name }
}
