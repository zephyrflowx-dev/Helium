package com.helium.assistant.actions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WeatherSummary(
    val placeLabel: String,
    val tempC: Double,
    val apparentC: Double,
    val windKmh: Double,
    val condition: String
)

object WeatherService {

    suspend fun fetchWeather(context: Context, locationQuery: String): Result<WeatherSummary> =
        withContext(Dispatchers.IO) {
            try {
                val (lat, lon, label) = resolveCoords(context, locationQuery)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Need location permission or a city name to check the weather, sugar.")
                    )

                val url = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
                    "&timezone=auto"
                val json = JSONObject(httpGet(url))
                val cur = json.getJSONObject("current")
                val temp = cur.getDouble("temperature_2m")
                val feels = cur.getDouble("apparent_temperature")
                val wind = cur.getDouble("wind_speed_10m")
                val code = cur.getInt("weather_code")

                Result.success(
                    WeatherSummary(
                        placeLabel = label,
                        tempC = temp,
                        apparentC = feels,
                        windKmh = wind,
                        condition = weatherCodeToText(code)
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    @SuppressLint("MissingPermission")
    private fun resolveCoords(context: Context, locationQuery: String): Triple<Double, Double, String>? {
        val q = locationQuery.trim()
        if (q.isNotEmpty() && !q.equals("current", ignoreCase = true)) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1"
            val geo = JSONObject(httpGet(geoUrl))
            val results = geo.optJSONArray("results")
            if (results != null && results.length() > 0) {
                val first = results.getJSONObject(0)
                val name = first.optString("name", q)
                return Triple(first.getDouble("latitude"), first.getDouble("longitude"), name)
            }
        }

        val hasPerm = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = lm.getProviders(true)
        var best: Location? = null
        for (p in providers) {
            val loc = lm.getLastKnownLocation(p) ?: continue
            if (best == null || loc.accuracy < best.accuracy) best = loc
        }
        return best?.let { Triple(it.latitude, it.longitude, "your area") }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw RuntimeException("Weather service returned HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun weatherCodeToText(code: Int): String = when (code) {
        0 -> "clear skies"
        1, 2 -> "partly cloudy"
        3 -> "overcast"
        45, 48 -> "foggy"
        51, 53, 55 -> "light drizzle"
        61, 63, 65 -> "rainy"
        71, 73, 75 -> "snowy"
        80, 81, 82 -> "rain showers"
        95, 96, 99 -> "thunderstorms"
        else -> "mixed skies"
    }
}
