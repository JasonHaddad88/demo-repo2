package com.webneneh.app

import org.json.JSONArray
import org.json.JSONObject

enum class City(val label: Int, val lat: Double, val lon: Double) {
    BEIRUT(R.string.city_beirut, 33.89, 35.50),
    TRIPOLI(R.string.city_tripoli, 34.44, 35.83),
    JOUNIEH(R.string.city_jounieh, 33.98, 35.62),
    SAIDA(R.string.city_saida, 33.56, 35.37),
    TYRE(R.string.city_tyre, 33.27, 35.20),
    ZAHLE(R.string.city_zahle, 33.85, 35.90),
    BAALBEK(R.string.city_baalbek, 34.01, 36.21),
    NABATIEH(R.string.city_nabatieh, 33.38, 35.48)
}

class Weather(val city: City, val temp: Double, val code: Int, val wind: Double)
class Quake(val place: String, val magnitude: Double, val time: Long, val url: String)
class Rate(val lbpPerUsd: Double, val time: Long)

/** Readers for the live figures on the Info tab. */
object Info {
    val WEATHER_URL = "https://api.open-meteo.com/v1/forecast" +
        "?latitude=${City.entries.joinToString(",") { it.lat.toString() }}" +
        "&longitude=${City.entries.joinToString(",") { it.lon.toString() }}" +
        "&current=temperature_2m,weather_code,wind_speed_10m&timezone=Asia%2FBeirut"
    const val QUAKES_URL = "https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson" +
        "&latitude=33.9&longitude=35.8&maxradiuskm=400&minmagnitude=2.5&limit=3&orderby=time"
    const val RATE_URL = "https://open.er-api.com/v6/latest/USD"

    fun weather(json: String): List<Weather> {
        val a = JSONArray(json)
        return City.entries.mapIndexed { i, city ->
            val c = a.getJSONObject(i).getJSONObject("current")
            Weather(city, c.getDouble("temperature_2m"), c.getInt("weather_code"), c.getDouble("wind_speed_10m"))
        }
    }

    fun quakes(json: String): List<Quake> {
        val a = JSONObject(json).getJSONArray("features")
        return (0 until a.length()).mapNotNull { i ->
            val p = a.getJSONObject(i).getJSONObject("properties")
            if (p.isNull("mag")) null
            else Quake(p.optString("place"), p.getDouble("mag"), p.getLong("time"), p.optString("url"))
        }
    }

    fun rate(json: String): Rate {
        val o = JSONObject(json)
        return Rate(o.getJSONObject("rates").getDouble("LBP"), o.getLong("time_last_update_unix") * 1000)
    }

    fun weatherText(code: Int): Int = when (code) {
        0, 1 -> R.string.sky_clear
        2, 3 -> R.string.sky_cloudy
        45, 48 -> R.string.sky_fog
        71, 73, 75, 77, 85, 86 -> R.string.sky_snow
        in 95..99 -> R.string.sky_thunder
        in 51..82 -> R.string.sky_rain
        else -> R.string.sky_cloudy
    }
}
