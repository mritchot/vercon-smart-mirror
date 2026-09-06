package me.ritchot.mirror

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

class Weather(val temp: Int, val hi: Int, val lo: Int, val cond: String, val kana: String)

/** WMO weather codes to a display pair, as in jp-startpage. */
private val WMO: Map<Int, Pair<String, String>> = mapOf(
    0 to ("CLEAR" to "晴"), 1 to ("MOSTLY CLEAR" to "快晴"), 2 to ("PARTLY CLOUDY" to "薄曇"), 3 to ("OVERCAST" to "曇"),
    45 to ("FOG" to "霧"), 48 to ("RIME FOG" to "霧"),
    51 to ("DRIZZLE" to "霧雨"), 53 to ("DRIZZLE" to "霧雨"), 55 to ("DRIZZLE" to "霧雨"),
    56 to ("ICE DRIZZLE" to "凍雨"), 57 to ("ICE DRIZZLE" to "凍雨"),
    61 to ("RAIN" to "雨"), 63 to ("RAIN" to "雨"), 65 to ("HEAVY RAIN" to "大雨"),
    66 to ("FREEZING RAIN" to "凍雨"), 67 to ("FREEZING RAIN" to "凍雨"),
    71 to ("SNOW" to "雪"), 73 to ("SNOW" to "雪"), 75 to ("HEAVY SNOW" to "大雪"), 77 to ("SNOW GRAINS" to "雪"),
    80 to ("SHOWERS" to "俄雨"), 81 to ("SHOWERS" to "俄雨"), 82 to ("HEAVY SHOWERS" to "豪雨"),
    85 to ("SNOW SHOWERS" to "俄雪"), 86 to ("SNOW SHOWERS" to "俄雪"),
    95 to ("THUNDERSTORM" to "雷雨"), 96 to ("HAIL STORM" to "雹"), 99 to ("HAIL STORM" to "雹"),
)

/** Fixed to the apartment, rounded to about a kilometre. */
private const val LATITUDE = "1.29"
private const val LONGITUDE = "103.84"
private const val ENDPOINT = "https://api.open-meteo.com/v1/forecast" +
    "?latitude=$LATITUDE&longitude=$LONGITUDE" +
    "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min" +
    "&forecast_days=1&timezone=auto"

private const val REFRESH_MS = 30L * 60_000L
private const val RETRY_MS = 5L * 60_000L
private const val FIRST_RETRY_MS = 30_000L

suspend fun fetchWeather(): Weather = withContext(Dispatchers.IO) {
    val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    try {
        val json = JSONObject(conn.inputStream.bufferedReader().readText())
        val current = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        val code = WMO[current.getInt("weather_code")] ?: ("—" to "—")
        Weather(
            temp = current.getDouble("temperature_2m").roundToInt(),
            hi = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
            lo = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
            cond = code.first,
            kana = code.second,
        )
    } finally {
        conn.disconnect()
    }
}

/**
 * Latest forecast, or null until the first fetch lands. Keeps the last value
 * across failures, retries quickly while the panel still shows nothing, and
 * restarts when the network comes back.
 */
@Composable
fun rememberWeather(networkVersion: Int): State<Weather?> {
    val state = remember { mutableStateOf<Weather?>(null) }
    LaunchedEffect(networkVersion) {
        while (isActive) {
            val ok = try {
                state.value = fetchWeather()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Mirror", "weather fetch failed: ${e.javaClass.simpleName}: ${e.message}")
                false
            }
            delay(if (ok) REFRESH_MS else if (state.value == null) FIRST_RETRY_MS else RETRY_MS)
        }
    }
    return state
}
