package it.viaggio.giappone.net

import it.viaggio.giappone.core.LatLon
import java.time.LocalDate
import org.json.JSONObject

data class DayWeather(val date: LocalDate, val rain: Int, val min: Int, val max: Int) {
    val rainy get() = rain >= 60
    val text get() = "${if (rainy) "🌧️" else if (rain >= 30) "🌥️" else "☀️"} ${if (min < 0) "da $min a $max" else "$min–$max"} °C 💧$rain%"
}

class Weather(private val http: Http) {
    /** Previsione del giorno; null oltre i 16 giorni coperti dal servizio. */
    suspend fun forDay(p: LatLon, day: LocalDate): DayWeather? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(java.util.Locale.US, p.lat, p.lon) +
            "&daily=precipitation_probability_max,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=16"
        return http.legible("Open-Meteo") {
            val d = JSONObject(http.get(url, "Open-Meteo", 90)).getJSONObject("daily")
            val days = d.getJSONArray("time")
            for (i in 0 until days.length()) if (days.getString(i) == day.toString()) {
                fun v(k: String) = d.getJSONArray(k).let { if (it.isNull(i)) null else Math.round(it.getDouble(i)).toInt() }
                return DayWeather(day, v("precipitation_probability_max") ?: return null, v("temperature_2m_min") ?: return null, v("temperature_2m_max") ?: return null)
            }
            null
        }
    }
}