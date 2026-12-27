package be.localbabymonitor.data

import android.content.Context
import be.localbabymonitor.Role
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import be.localbabymonitor.audio.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

private val Context.preferences by preferencesDataStore("listening")
private val key = stringPreferencesKey("options")

suspend fun Context.saveOptions(s: Settings) = preferences.saveOptions(s)
suspend fun DataStore<Preferences>.saveOptions(s: Settings) {
    val value = JSONObject().apply {
        put("automatic",s.automatic); put("mute",s.mute); put("hysteresis",s.hysteresis)
        put("explained",s.explained); put("invalid",s.calibrationInvalid)
        put("mode", s.mode.name); put("threshold", s.threshold); put("margin", s.margin)
        put("baseline", s.baseline); put("hold", s.holdMs); put("open", s.openMs)
        put("delay", s.delayMs); put("attenuation", s.attenuation); put("alerts", s.alerts)
        put("alertDb", s.alertDb); put("alertMs", s.alertMs); put("cooldown", s.cooldown)
        put("lowBattery",s.lowBattery); put("drainAlert",s.drainAlert); put("restored",s.restored)
        put("connected",s.connected); put("alarmMinutes",s.alarmMinutes)
        put("unplug", s.unplug); put("drain", s.drainMinutes)
    }.toString()
    edit { it[key] = value }
}

suspend fun Context.loadOptions() = preferences.loadOptions()
suspend fun DataStore<Preferences>.loadOptions(): Settings = runCatching {
    val j = JSONObject(data.first()[key] ?: return Settings())
    with(j) {
        Settings(Mode.CONTINUOUS, getInt("threshold"), getInt("margin"),
            if (has("baseline")) getInt("baseline") else null, getInt("hold"), getInt("open"),
            getInt("delay"), getInt("attenuation"), getBoolean("alerts"), getInt("alertDb"),
            getInt("alertMs"), getInt("cooldown"), getBoolean("unplug"), getInt("drain"),
            optBoolean("automatic",false),optBoolean("mute",true),optInt("hysteresis",4),
            optBoolean("explained",false),optBoolean("invalid",false),
            optBoolean("lowBattery",true),optBoolean("drainAlert",true),optBoolean("restored",false),
            optBoolean("connected",true),optInt("alarmMinutes",Settings().alarmMinutes).coerceIn(1,15)).migrate(getString("mode"))
    }
}.getOrDefault(Settings(calibrationInvalid = true))

private val themeKey = stringPreferencesKey("appearance")
val Context.appearance get() = preferences.data.map { prefs ->
    be.localbabymonitor.Appearance.entries.find { it.name == prefs[themeKey] } ?: be.localbabymonitor.Appearance.SYSTEM
}.distinctUntilChanged()
suspend fun Context.setAppearance(value: be.localbabymonitor.Appearance) {
    preferences.edit { it[themeKey] = value.name }
}

private val roleKey = stringPreferencesKey("phone-role")
private val nameKey = stringPreferencesKey("display-name")

fun resolveRole(saved: String?, paired: Set<Role>): Role? =
    Role.entries.find { it.name == saved } ?: paired.singleOrNull()

suspend fun Context.rememberedRole(paired: Set<Role>): Role? =
    preferences.rememberedRole(paired)

suspend fun DataStore<Preferences>.rememberedRole(paired: Set<Role>) =
    resolveRole(data.first()[roleKey],paired)

suspend fun Context.rememberRole(role: Role) = preferences.rememberRole(role)
suspend fun DataStore<Preferences>.rememberRole(role: Role) {
    edit { it[roleKey] = role.name }
}

suspend fun Context.forgetRole() { preferences.edit { it.remove(roleKey) } }

private val checkedKey = booleanPreferencesKey("sound-checked")
val Context.soundChecked get() = preferences.data.map { it[checkedKey] == true }.distinctUntilChanged()
suspend fun Context.setSoundChecked(value: Boolean) { preferences.edit { it[checkedKey] = value } }

val Context.roomName get() = preferences.data.map { it[nameKey].orEmpty() }.distinctUntilChanged()
suspend fun Context.saveRoomName(name: String) {
    preferences.edit { it[nameKey] = name.trim().take(32) }
}
