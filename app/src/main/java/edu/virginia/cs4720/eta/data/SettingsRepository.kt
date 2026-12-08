package edu.virginia.cs4720.eta.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** A place you often leave from, like Home or Work. */
data class SavedPlace(
    val label: String,     // "Home", "Work", ...
    val address: String,   // what the search returned, or "Current location when saved"
    val lat: Double,
    val lng: Double,
)

data class Settings(
    val defaultMode: String = "walk",   // walk | bike | bus
    val defaultBuffer: Int = 5,         // minutes to arrive early
    val simulateGps: Boolean = false,   // demo helper on the Route screen
    val places: List<SavedPlace> = emptyList(),
    // Learned from recorded walks (step count + GPS)
    val usePace: Boolean = true,        // use my pace for walking ETAs
    val walkPaceMps: Double = 0.0,      // meters per second; 0 = not learned yet
    val strideM: Double = 0.0,          // meters per step; 0 = no step data yet
    val walksLearned: Int = 0,
    // Privacy
    val stepsAsked: Boolean = false,    // physical-activity permission asked once automatically
    val calendarOn: Boolean = true,     // false after "Disconnect" in Settings: don't load Google Calendar
    val declinedShares: Set<String> = emptySet(),   // shared plans you declined (hidden from your calendar)
)

/** Local user settings, persisted with DataStore (not in Firestore). */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val MODE = stringPreferencesKey("default_mode")
        val BUFFER = intPreferencesKey("default_buffer")
        val SIMULATE = booleanPreferencesKey("simulate_gps")
        val PLACES = stringPreferencesKey("saved_places")   // JSON array
        val USE_PACE = booleanPreferencesKey("use_pace")
        val PACE = doublePreferencesKey("walk_pace_mps")
        val STRIDE = doublePreferencesKey("stride_m")
        val WALKS = intPreferencesKey("walks_learned")
        val STEPS_ASKED = booleanPreferencesKey("steps_asked")
        val CALENDAR_ON = booleanPreferencesKey("calendar_on")
        val DECLINED = stringSetPreferencesKey("declined_shares")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            defaultMode = p[Keys.MODE] ?: "walk",
            defaultBuffer = p[Keys.BUFFER] ?: 5,
            simulateGps = p[Keys.SIMULATE] ?: false,
            places = decodePlaces(p[Keys.PLACES]),
            usePace = p[Keys.USE_PACE] ?: true,
            walkPaceMps = p[Keys.PACE] ?: 0.0,
            strideM = p[Keys.STRIDE] ?: 0.0,
            walksLearned = p[Keys.WALKS] ?: 0,
            stepsAsked = p[Keys.STEPS_ASKED] ?: false,
            calendarOn = p[Keys.CALENDAR_ON] ?: true,
            declinedShares = p[Keys.DECLINED] ?: emptySet(),
        )
    }

    suspend fun setDefaultMode(mode: String) = context.dataStore.edit { it[Keys.MODE] = mode }
    suspend fun setDefaultBuffer(min: Int) = context.dataStore.edit { it[Keys.BUFFER] = min }
    suspend fun setSimulateGps(on: Boolean) = context.dataStore.edit { it[Keys.SIMULATE] = on }
    suspend fun setUsePace(on: Boolean) = context.dataStore.edit { it[Keys.USE_PACE] = on }
    suspend fun markStepsAsked() = context.dataStore.edit { it[Keys.STEPS_ASKED] = true }
    suspend fun setCalendarOn(on: Boolean) = context.dataStore.edit { it[Keys.CALENDAR_ON] = on }
    suspend fun declineShare(shareId: String) = context.dataStore.edit { it[Keys.DECLINED] = (it[Keys.DECLINED] ?: emptySet()) + shareId }
    suspend fun undeclineShare(shareId: String) = context.dataStore.edit { it[Keys.DECLINED] = (it[Keys.DECLINED] ?: emptySet()) - shareId }

    /**
     * Learns from one recorded walk: pace = distance ÷ time, stride = distance ÷ steps.
     * Each walk is averaged in, so the numbers settle as you record more.
     */
    suspend fun learnWalk(distanceM: Double, seconds: Long, steps: Long) = context.dataStore.edit { p ->
        if (distanceM < 50 || seconds < 30) return@edit
        val n = p[Keys.WALKS] ?: 0
        val pace = distanceM / seconds
        p[Keys.PACE] = ((p[Keys.PACE] ?: 0.0) * n + pace) / (n + 1)
        if (steps > 20) {
            val stride = distanceM / steps
            val oldStride = p[Keys.STRIDE] ?: 0.0
            p[Keys.STRIDE] = if (oldStride > 0) (oldStride + stride) / 2 else stride
        }
        p[Keys.WALKS] = n + 1
    }

    /** Whether this account has seen the "Before you start" screen on this phone (asked once, after first sign-in). */
    suspend fun isSetupDone(uid: String): Boolean =
        context.dataStore.data.first()[booleanPreferencesKey("setup_done_$uid")] ?: false

    suspend fun markSetupDone(uid: String) = context.dataStore.edit { it[booleanPreferencesKey("setup_done_$uid")] = true }

    suspend fun resetPace() = context.dataStore.edit {
        it.remove(Keys.PACE)
        it.remove(Keys.STRIDE)
        it.remove(Keys.WALKS)
    }

    /** Adds a place, replacing any existing one with the same label (so "Home" can be updated). */
    suspend fun addPlace(place: SavedPlace) = context.dataStore.edit { p ->
        val list = decodePlaces(p[Keys.PLACES]).filterNot { it.label.equals(place.label, ignoreCase = true) } + place
        p[Keys.PLACES] = encodePlaces(list)
    }

    suspend fun removePlace(label: String) = context.dataStore.edit { p ->
        p[Keys.PLACES] = encodePlaces(decodePlaces(p[Keys.PLACES]).filterNot { it.label == label })
    }

    private fun encodePlaces(list: List<SavedPlace>): String {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("label", it.label).put("address", it.address).put("lat", it.lat).put("lng", it.lng))
        }
        return arr.toString()
    }

    private fun decodePlaces(json: String?): List<SavedPlace> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedPlace(o.optString("label"), o.optString("address"), o.optDouble("lat"), o.optDouble("lng"))
            }
        }.getOrDefault(emptyList())
    }
}
