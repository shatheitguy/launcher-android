package com.shatheitguy.launcher.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class WeatherNow(
    val place: String,
    val temp: Int,
    val code: Int,
    val high: Int,
    val low: Int,
    val isDay: Boolean,
    val fetchedAt: Long,
)

/**
 * Weather for the Weather widget, from Open-Meteo (free, no account). Uses the device's coarse
 * location, rounded to about a kilometre, only after the user allows location for Home.
 * The last result is kept so the widget shows something straight away.
 */
class WeatherSource(private val context: Context) {
    private val sp = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private val _now = MutableStateFlow(load())
    val now: StateFlow<WeatherNow?> = _now
    private val _allowed = MutableStateFlow(hasPermission())
    val allowed: StateFlow<Boolean> = _allowed

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** A fetch is under way; returning to Home again meanwhile doesn't start another. */
    private val inFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    /** When the last attempt began, so a failing one (offline, no fix) isn't retried on every return to Home. */
    @Volatile private var lastAttempt = 0L

    suspend fun refresh(force: Boolean = false) {
        _allowed.value = hasPermission()
        if (!_allowed.value) return
        val last = _now.value
        val now = System.currentTimeMillis()
        if (!force && last != null && now - last.fetchedAt < 30 * 60_000L) return
        if (!force && now - lastAttempt < 2 * 60_000L) return
        if (!inFlight.compareAndSet(false, true)) return
        lastAttempt = now
        try { fetch(last) } finally { inFlight.set(false) }
    }

    private suspend fun fetch(last: WeatherNow?) {
        withContext(Dispatchers.IO) {
            try {
                val loc = location() ?: return@withContext
                val lat = (loc.latitude * 100).roundToInt() / 100.0
                val lon = (loc.longitude * 100).roundToInt() / 100.0
                val fahrenheit = Locale.getDefault().country in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")
                val url = URL(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min" +
                        "&timezone=auto&forecast_days=1" + if (fahrenheit) "&temperature_unit=fahrenheit" else "",
                )
                val conn = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
                val body = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
                val j = JSONObject(body)
                val cur = j.getJSONObject("current")
                val daily = j.getJSONObject("daily")
                val w = WeatherNow(
                    place = placeName(loc) ?: last?.place.orEmpty(),
                    temp = cur.getDouble("temperature_2m").roundToInt(),
                    code = cur.getInt("weather_code"),
                    high = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
                    low = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
                    isDay = cur.optInt("is_day", 1) == 1,
                    fetchedAt = System.currentTimeMillis(),
                )
                _now.value = w
                save(w)
            } catch (e: Exception) {
                Log.w("WeatherSource", "refresh failed", e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun location(): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < 3 * 3600_000L) return recent
        if (Build.VERSION.SDK_INT >= 30) {
            val p = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER } ?: return recent
            val fresh = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = android.os.CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    runCatching {
                        lm.getCurrentLocation(p, signal, context.mainExecutor) { cont.resume(it) }
                    }.onFailure { cont.resume(null) }
                }
            }
            return fresh ?: recent
        }
        return recent
    }

    @Suppress("DEPRECATION")
    private fun placeName(loc: Location): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val a = Geocoder(context, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
        a?.locality ?: a?.subAdminArea ?: a?.adminArea
    }.getOrNull()

    private fun load(): WeatherNow? {
        if (!sp.contains("t")) return null
        return WeatherNow(
            sp.getString("place", "").orEmpty(), sp.getInt("t", 0), sp.getInt("code", 0),
            sp.getInt("hi", 0), sp.getInt("lo", 0), sp.getBoolean("day", true), sp.getLong("at", 0),
        )
    }

    private fun save(w: WeatherNow) {
        sp.edit().putString("place", w.place).putInt("t", w.temp).putInt("code", w.code)
            .putInt("hi", w.high).putInt("lo", w.low).putBoolean("day", w.isDay).putLong("at", w.fetchedAt).apply()
    }

    companion object {
        /** WMO weather code to a short description. */
        fun describe(code: Int): String = when (code) {
            0 -> "Clear"
            1 -> "Mostly Clear"
            2 -> "Partly Cloudy"
            3 -> "Cloudy"
            45, 48 -> "Foggy"
            51, 53, 55, 56, 57 -> "Drizzle"
            61, 63, 65, 66, 67 -> "Rain"
            71, 73, 75, 77 -> "Snow"
            80, 81, 82 -> "Showers"
            85, 86 -> "Snow Showers"
            95, 96, 99 -> "Thunderstorms"
            else -> "—"
        }
    }
}
