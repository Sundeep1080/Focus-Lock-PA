package com.focuslock.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Weather from MET Norway (free, commercial use allowed with attribution; it asks apps to identify themselves
 * and to go through your own proxy so users' IP addresses are not exposed). Set your own contact in UA before release.
 */
object Weather {
    const val UA = "FocusLockAssistant/0.1 (set-your-contact-email@example.com)"

    class Fix(val lat: Double, val lon: Double, val name: String)

    /** Network and geocoder calls: run off the main thread. */
    fun locate(c: Context, place: String): Fix? {
        if (place.isNotBlank()) {
            try {
                if (Geocoder.isPresent()) {
                    @Suppress("DEPRECATION")
                    val r = Geocoder(c, Locale.getDefault()).getFromLocationName(place, 1)
                    if (r != null && r.isNotEmpty()) return Fix(r[0].latitude, r[0].longitude, place)
                }
            } catch (e: Exception) {
            }
            return null
        }
        if (c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try {
                lm.getLastKnownLocation(p)
            } catch (e: SecurityException) {
                null
            }
            val b = best
            if (l != null && (b == null || l.time > b.time)) best = l
        }
        val b = best ?: return null
        return Fix(b.latitude, b.longitude, "your location")
    }

    private fun words(code: String): String {
        val base = code.substringBefore("_day").substringBefore("_night").substringBefore("_polartwilight")
        return base.replace("partlycloudy", "partly cloudy").replace("clearsky", "clear sky").replace("fair", "fair")
            .replace("lightrain", "light rain").replace("heavyrain", "heavy rain").replace("lightsleet", "light sleet")
            .replace("rainshowers", "rain showers").replace("thunder", "thunder").replace("_", " ")
    }

    private fun fetch(c: Context, f: Fix): JSONObject? {
        val proxy = AgentPrefs.proxyUrl(c)
        val lat = String.format(Locale.US, "%.4f", f.lat)
        val lon = String.format(Locale.US, "%.4f", f.lon)
        val url = if (proxy.isNotEmpty()) "$proxy/weather?lat=$lat&lon=$lon"
        else "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$lat&lon=$lon"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 6000
        conn.setRequestProperty("User-Agent", UA)
        if (proxy.isNotEmpty()) conn.setRequestProperty("X-Install-Token", AgentPrefs.proxyToken(c))
        if (conn.responseCode !in 200..299) return null
        return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    }

    /** A short text report, or null if it could not be found. */
    fun report(c: Context, place: String): String? {
        try {
            val f = locate(c, place) ?: return null
            val ts = fetch(c, f)?.getJSONObject("properties")?.getJSONArray("timeseries") ?: return null
            if (ts.length() == 0) return null
            val first = ts.getJSONObject(0).getJSONObject("data")
            val d = first.getJSONObject("instant").getJSONObject("details")
            val temp = d.optDouble("air_temperature", Double.NaN)
            val wind = d.optDouble("wind_speed", 0.0) * 3.6
            val sym = first.optJSONObject("next_1_hours")?.optJSONObject("summary")?.optString("symbol_code", "")
                ?: first.optJSONObject("next_6_hours")?.optJSONObject("summary")?.optString("symbol_code", "") ?: ""
            var lo = temp
            var hi = temp
            var rain = 0.0
            for (i in 0 until minOf(24, ts.length())) {
                val dd = ts.getJSONObject(i).getJSONObject("data")
                val t = dd.getJSONObject("instant").getJSONObject("details").optDouble("air_temperature", temp)
                if (t < lo) lo = t
                if (t > hi) hi = t
                if (i < 12) rain += dd.optJSONObject("next_1_hours")?.optJSONObject("details")?.optDouble("precipitation_amount", 0.0) ?: 0.0
            }
            val sb = StringBuilder("🌤 " + f.name.replaceFirstChar { it.uppercase() } + ": ")
            sb.append(Math.round(temp)).append("°C")
            if (sym.isNotEmpty()) sb.append(", ").append(words(sym))
            sb.append("\nNext 24 h: ").append(Math.round(lo)).append("–").append(Math.round(hi)).append("°C · wind ").append(Math.round(wind)).append(" km/h")
            if (rain >= 0.5) sb.append("\n☔ Rain likely: about ").append(String.format(Locale.US, "%.1f", rain)).append(" mm in the next 12 h")
            else sb.append("\nNo significant rain expected in the next 12 h")
            sb.append("\n(Weather data: MET Norway)")
            return sb.toString()
        } catch (e: Exception) {
            return null
        }
    }

    /** One line for the morning summary (only if location is already allowed). */
    fun brief(c: Context): String {
        val r = report(c, "") ?: return ""
        return r.lines().take(2).joinToString(" · ").replace("\n", " ")
    }
}
