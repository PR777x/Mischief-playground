package com.mischief.launcher.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** The weather where you are, right now and for today. Temperatures are in the unit asked for. */
data class Weather(
    val temperature: Int,
    val high: Int,
    val low: Int,
    val code: Int,
    val isDay: Boolean,
    val fahrenheit: Boolean,
    val fetchedAt: Long,
) {
    /** "☀ 72°", for the line under the clock. */
    val short: String get() = "${weatherSymbol(code, isDay)} $temperature\u00b0"
}

/** A city found by name, for the weather. */
data class Place(val name: String, val lat: Float, val lon: Float)

/**
 * Weather from Open-Meteo (open-meteo.com): free, no account or key, and it gets only
 * coordinates. Those come from a city the user typed, or the phone's rough location.
 */
class WeatherRepository(private val context: Context) {
    private val cache = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    private val _weather = MutableStateFlow(readCache())
    val weather: StateFlow<Weather?> = _weather.asStateFlow()

    private val lock = Mutex()

    fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Fetches fresh weather if what we have is older than [maxAgeMs] or was for other settings. */
    suspend fun refresh(settings: LauncherSettings, force: Boolean = false, maxAgeMs: Long = 30 * MINUTE) = lock.withLock {
        if (!settings.showWeather) return@withLock
        val fahrenheit = useFahrenheit(settings.tempUnit)
        val current = _weather.value
        val fresh = current != null && current.fahrenheit == fahrenheit &&
            System.currentTimeMillis() - current.fetchedAt < maxAgeMs &&
            cache.getString(KEY_SOURCE, null) == sourceKey(settings)
        if (fresh && !force) return@withLock

        val coordinates = if (settings.weatherLat != NO_COORDINATE) {
            settings.weatherLat.toDouble() to settings.weatherLon.toDouble()
        } else {
            deviceLocation()?.let { it.latitude to it.longitude }
        } ?: return@withLock

        withContext(Dispatchers.IO) {
            runCatching { fetch(coordinates.first, coordinates.second, fahrenheit) }
        }.onSuccess { weather ->
            _weather.value = weather
            writeCache(weather, sourceKey(settings))
        }.onFailure { Log.w(TAG, "Weather fetch failed", it) }
    }

    /** Forgets the weather, e.g. when it's turned off or the city changes. */
    fun clear() {
        _weather.value = null
        cache.edit().clear().apply()
    }

    /** Looks a city up by name. Returns up to five matches. */
    suspend fun findPlaces(query: String): List<Place> = withContext(Dispatchers.IO) {
        val name = URLEncoder.encode(query.trim(), "UTF-8")
        val language = Locale.getDefault().language.ifBlank { "en" }
        val json = get("https://geocoding-api.open-meteo.com/v1/search?name=$name&count=5&language=$language&format=json")
        parsePlaces(json)
    }

    private fun fetch(lat: Double, lon: Double, fahrenheit: Boolean): Weather {
        val unit = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        val url = "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f".format(Locale.US, lat, lon) +
            "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=1$unit"
        return parseForecast(get(url), fahrenheit, System.currentTimeMillis())
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "MischiefLauncher")
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    /** The last known rough location, or a fresh one if the phone has none. */
    @SuppressLint("MissingPermission")
    private suspend fun deviceLocation(): Location? {
        if (!hasLocationPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = manager.getProviders(true)
        val known = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (known != null && System.currentTimeMillis() - known.time < 6 * HOUR) return known
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return known
        val provider = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { it in providers } ?: return known
        return withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
            }
        } ?: known
    }

    private fun readCache(): Weather? {
        if (!cache.contains(KEY_AT)) return null
        return Weather(
            temperature = cache.getInt("temperature", 0),
            high = cache.getInt("high", 0),
            low = cache.getInt("low", 0),
            code = cache.getInt("code", 0),
            isDay = cache.getBoolean("isDay", true),
            fahrenheit = cache.getBoolean("fahrenheit", false),
            fetchedAt = cache.getLong(KEY_AT, 0L),
        )
    }

    private fun writeCache(w: Weather, source: String) {
        cache.edit()
            .putInt("temperature", w.temperature).putInt("high", w.high).putInt("low", w.low)
            .putInt("code", w.code).putBoolean("isDay", w.isDay).putBoolean("fahrenheit", w.fahrenheit)
            .putLong(KEY_AT, w.fetchedAt).putString(KEY_SOURCE, source)
            .apply()
    }

    private fun sourceKey(s: LauncherSettings) =
        if (s.weatherLat == NO_COORDINATE) "device" else "${s.weatherLat},${s.weatherLon}"

    companion object {
        private const val TAG = "Weather"
        private const val KEY_AT = "fetchedAt"
        private const val KEY_SOURCE = "source"
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
    }
}

/** Whether to show °F: asked for, or AUTO in a country that uses it. */
fun useFahrenheit(unit: TempUnit, country: String = Locale.getDefault().country): Boolean = when (unit) {
    TempUnit.CELSIUS -> false
    TempUnit.FAHRENHEIT -> true
    TempUnit.AUTO -> country.uppercase(Locale.ROOT) in FAHRENHEIT_COUNTRIES
}

private val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH", "PR", "GU", "VI", "AS")

/** Reads an Open-Meteo forecast response. */
fun parseForecast(json: String, fahrenheit: Boolean, now: Long): Weather {
    val o = JSONObject(json)
    val current = o.getJSONObject("current")
    val daily = o.optJSONObject("daily")
    val temp = current.getDouble("temperature_2m")
    return Weather(
        temperature = Math.round(temp).toInt(),
        high = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, temp)?.let { Math.round(it).toInt() } ?: Math.round(temp).toInt(),
        low = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, temp)?.let { Math.round(it).toInt() } ?: Math.round(temp).toInt(),
        code = current.optInt("weather_code", 0),
        isDay = current.optInt("is_day", 1) == 1,
        fahrenheit = fahrenheit,
        fetchedAt = now,
    )
}

/** Reads an Open-Meteo geocoding response into "City, Region, Country" places. */
fun parsePlaces(json: String): List<Place> {
    val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
    return (0 until results.length()).map { i ->
        val r = results.getJSONObject(i)
        val name = listOf(r.optString("name"), r.optString("admin1"), r.optString("country"))
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        Place(name, r.getDouble("latitude").toFloat(), r.getDouble("longitude").toFloat())
    }
}

/** A symbol for a WMO weather code, as Open-Meteo reports it. */
fun weatherSymbol(code: Int, isDay: Boolean = true): String = when (code) {
    0 -> if (isDay) "\u2600" else "\u263E"            // clear: sun / moon
    1, 2 -> if (isDay) "\u26C5" else "\u2601"         // partly cloudy
    3 -> "\u2601"                                      // overcast
    45, 48 -> "\u2248"                                 // fog
    in 51..57, in 61..67, in 80..82 -> "\u2602"        // drizzle, rain, showers
    in 71..77, 85, 86 -> "\u2744"                      // snow
    in 95..99 -> "\u26A1"                              // thunderstorm
    else -> "\u2601"
}

/** A word or two for a WMO weather code. */
fun weatherDescription(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Cloudy"
    45, 48 -> "Fog"
    in 51..57 -> "Drizzle"
    in 61..67 -> "Rain"
    in 71..77 -> "Snow"
    in 80..82 -> "Showers"
    85, 86 -> "Snow showers"
    in 95..99 -> "Thunderstorm"
    else -> "Cloudy"
}
