package com.example.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.example.domain.DailyWeatherForecast
import com.example.domain.ExteriorWeatherRiskAnalyzer
import com.example.domain.ProjectWeatherReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume

data class HubCurrentWeather(
    val resolvedLocation: String,
    val currentTempF: Double,
    val conditionLabel: String,
    val weatherCode: Int,
    val highTempF: Double,
    val lowTempF: Double,
    val precipProbabilityPct: Int,
    val windSpeedMph: Double,
    val isDay: Boolean,
    val fetchedAtMs: Long,
    val isFromDeviceLocation: Boolean
)

/**
 * Live weather service API client backed by Open-Meteo (free, keyless HTTPS weather forecast API)
 * with multi-tier address geocoding (OpenStreetMap Nominatim -> Open-Meteo Geocoding -> Android Geocoder)
 * and privacy-friendly foreground coarse location support for the Hub dashboard.
 */
class WeatherService(
    private val context: Context
) {
    private data class GeocodedPoint(
        val latitude: Double,
        val longitude: Double,
        val displayName: String
    )

    private data class CachedReport(
        val report: ProjectWeatherReport,
        val expiresAtMs: Long
    )

    private data class CachedHubWeather(
        val weather: HubCurrentWeather,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CachedReport>()
    private val hubCache = ConcurrentHashMap<String, CachedHubWeather>()

    fun hasCoarseLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    /**
     * Resolves current device coordinates using Android's built-in LocationManager
     * (network/passive/GPS last-known first, then single current fix on API 30+).
     */
    @SuppressLint("MissingPermission")
    suspend fun getCurrentDeviceCoordinates(): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        if (!hasCoarseLocationPermission()) return@withContext null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        val recentCutoffMs = System.currentTimeMillis() - (2L * 60L * 60L * 1000L)
        val bestLastKnown = providers
            .mapNotNull { provider ->
                runCatching {
                    if (lm.isProviderEnabled(provider) || provider == LocationManager.PASSIVE_PROVIDER) {
                        lm.getLastKnownLocation(provider)
                    } else {
                        null
                    }
                }.getOrNull()
            }
            .maxByOrNull { it.time }

        if (bestLastKnown != null && bestLastKnown.time >= recentCutoffMs) {
            return@withContext bestLastKnown.latitude to bestLastKnown.longitude
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val activeProvider = providers.firstOrNull { provider ->
                provider != LocationManager.PASSIVE_PROVIDER && runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            }
            if (activeProvider != null) {
                val fresh = withTimeoutOrNull(7_000L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        val executor = Executors.newSingleThreadExecutor()
                        runCatching {
                            lm.getCurrentLocation(activeProvider, signal, executor) { loc ->
                                executor.shutdown()
                                if (cont.isActive) cont.resume(loc)
                            }
                        }.onFailure {
                            executor.shutdown()
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) {
                    return@withContext fresh.latitude to fresh.longitude
                }
            }
        }

        bestLastKnown?.let { it.latitude to it.longitude }
    }

    suspend fun fetchCurrentWeatherForDeviceLocation(
        forceRefresh: Boolean = false
    ): HubCurrentWeather {
        val coords = getCurrentDeviceCoordinates()
            ?: throw IllegalStateException(
                "Could not read device location. Enable Location Services or enter a City / ZIP."
            )
        return fetchCurrentWeatherByCoordinates(
            latitude = coords.first,
            longitude = coords.second,
            locationLabelOverride = null,
            isFromDeviceLocation = true,
            forceRefresh = forceRefresh
        )
    }

    suspend fun fetchCurrentWeatherForLocationQuery(
        query: String,
        forceRefresh: Boolean = false,
        areaHint: String = ""
    ): HubCurrentWeather = withContext(Dispatchers.IO) {
        val clean = query.trim()
        require(clean.isNotEmpty()) { "Enter a city, state, or ZIP code." }
        val point = geocodeAddress(clean, areaHint)
            ?: throw IllegalStateException("Could not locate \"$clean\". Try a city, state, or ZIP.")
        fetchCurrentWeatherByCoordinates(
            latitude = point.latitude,
            longitude = point.longitude,
            locationLabelOverride = point.displayName,
            isFromDeviceLocation = false,
            forceRefresh = forceRefresh
        )
    }

    suspend fun fetchCurrentWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
        locationLabelOverride: String? = null,
        isFromDeviceLocation: Boolean = true,
        forceRefresh: Boolean = false
    ): HubCurrentWeather = withContext(Dispatchers.IO) {
        val cacheKey = String.format(Locale.US, "%.2f,%.2f", latitude, longitude)
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            hubCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { cached ->
                return@withContext if (!locationLabelOverride.isNullOrBlank()) {
                    cached.weather.copy(resolvedLocation = locationLabelOverride)
                } else {
                    cached.weather
                }
            }
        }

        val forecastUrl = buildString {
            append("https://api.open-meteo.com/v1/forecast")
            append("?latitude=").append(String.format(Locale.US, "%.4f", latitude))
            append("&longitude=").append(String.format(Locale.US, "%.4f", longitude))
            append("&current=temperature_2m,weather_code,wind_speed_10m,is_day")
            append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max")
            append("&temperature_unit=fahrenheit")
            append("&wind_speed_unit=mph")
            append("&precipitation_unit=inch")
            append("&timezone=auto")
            append("&forecast_days=1")
        }

        val rawJson = httpGet(forecastUrl)
            ?: throw IllegalStateException("Weather service did not respond. Check your internet connection.")

        val resolvedLabel = locationLabelOverride?.takeIf { it.isNotBlank() }
            ?: reverseGeocodeLabel(latitude, longitude)
            ?: "Current Location"

        val weather = parseOpenMeteoCurrent(
            rawJson = rawJson,
            resolvedLocation = resolvedLabel,
            fetchedAtMs = now,
            isFromDeviceLocation = isFromDeviceLocation
        )
        hubCache[cacheKey] = CachedHubWeather(weather = weather, expiresAtMs = now + HUB_CACHE_TTL_MS)
        weather
    }

    private fun reverseGeocodeLabel(latitude: Double, longitude: Double): String? {
        // 1. Try device Android Geocoder first (fast and doesn't burn extra network hops if available)
        @Suppress("DEPRECATION")
        runCatching {
            if (Geocoder.isPresent()) {
                val results = Geocoder(context, Locale.US).getFromLocation(latitude, longitude, 1)
                val first = results?.firstOrNull()
                if (first != null) {
                    val label = listOfNotNull(
                        first.locality?.takeIf { it.isNotBlank() } ?: first.subAdminArea?.takeIf { it.isNotBlank() },
                        first.adminArea?.takeIf { it.isNotBlank() }
                    ).joinToString(", ")
                    if (label.isNotBlank()) return label
                }
            }
        }

        // 2. Fallback to OpenStreetMap Nominatim reverse lookup
        return runCatching {
            val url = String.format(
                Locale.US,
                "https://nominatim.openstreetmap.org/reverse?format=json&zoom=10&addressdetails=1&lat=%.4f&lon=%.4f",
                latitude,
                longitude
            )
            val body = httpGet(url) ?: return@runCatching null
            val root = JSONObject(body)
            val addrObj = root.optJSONObject("address")
            val city = addrObj?.optString("city")?.takeIf { it.isNotBlank() }
                ?: addrObj?.optString("town")?.takeIf { it.isNotBlank() }
                ?: addrObj?.optString("village")?.takeIf { it.isNotBlank() }
                ?: addrObj?.optString("county")?.takeIf { it.isNotBlank() }
            val state = addrObj?.optString("state")?.takeIf { it.isNotBlank() }
            listOfNotNull(city, state).joinToString(", ").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun parseOpenMeteoCurrent(
        rawJson: String,
        resolvedLocation: String,
        fetchedAtMs: Long,
        isFromDeviceLocation: Boolean
    ): HubCurrentWeather {
        val root = JSONObject(rawJson)
        val current = root.optJSONObject("current")
        val daily = root.optJSONObject("daily")

        val dailyCodes = daily?.optJSONArray("weather_code")
        val highs = daily?.optJSONArray("temperature_2m_max")
        val lows = daily?.optJSONArray("temperature_2m_min")
        val precipProbs = daily?.optJSONArray("precipitation_probability_max")
        val dailyWinds = daily?.optJSONArray("wind_speed_10m_max")

        val code = current?.optInt("weather_code", dailyCodes?.optInt(0, 0) ?: 0)
            ?: dailyCodes?.optInt(0, 0)
            ?: 0
        val highTemp = highs?.optDouble(0, 72.0)?.takeUnless { it.isNaN() } ?: 72.0
        val lowTemp = lows?.optDouble(0, 52.0)?.takeUnless { it.isNaN() } ?: 52.0
        val currentTemp = current?.optDouble("temperature_2m", (highTemp + lowTemp) / 2.0)
            ?.takeUnless { it.isNaN() }
            ?: ((highTemp + lowTemp) / 2.0)
        val precipPct = precipProbs?.optInt(0, 0)?.coerceIn(0, 100) ?: 0
        val windMph = current?.optDouble("wind_speed_10m", Double.NaN)
            ?.takeUnless { it.isNaN() }
            ?.coerceAtLeast(0.0)
            ?: dailyWinds?.optDouble(0, 0.0)?.takeUnless { it.isNaN() }?.coerceAtLeast(0.0)
            ?: 0.0
        val isDay = (current?.optInt("is_day", 1) ?: 1) == 1

        return HubCurrentWeather(
            resolvedLocation = resolvedLocation,
            currentTempF = currentTemp,
            conditionLabel = ExteriorWeatherRiskAnalyzer.wmoConditionLabel(code),
            weatherCode = code,
            highTempF = highTemp,
            lowTempF = lowTemp,
            precipProbabilityPct = precipPct,
            windSpeedMph = windMph,
            isDay = isDay,
            fetchedAtMs = fetchedAtMs,
            isFromDeviceLocation = isFromDeviceLocation
        )
    }

    suspend fun fetch7DayForecastForAddress(
        address: String,
        forceRefresh: Boolean = false,
        areaHint: String = ""
    ): ProjectWeatherReport = withContext(Dispatchers.IO) {
        val cleanAddress = address.trim()
        require(cleanAddress.isNotEmpty()) { "Enter a project address to check weather." }

        val cacheKey = "${cleanAddress.lowercase(Locale.US)}|${areaHint.trim().lowercase(Locale.US)}"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.report }
        }

        val location = geocodeAddress(cleanAddress, areaHint)
            ?: throw IllegalStateException(
                "Could not locate \"$cleanAddress\". Include a city, state, or ZIP code."
            )

        val forecastUrl = buildString {
            append("https://api.open-meteo.com/v1/forecast")
            append("?latitude=").append(String.format(Locale.US, "%.4f", location.latitude))
            append("&longitude=").append(String.format(Locale.US, "%.4f", location.longitude))
            append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_speed_10m_max")
            append("&temperature_unit=fahrenheit")
            append("&wind_speed_unit=mph")
            append("&precipitation_unit=inch")
            append("&timezone=auto")
            append("&forecast_days=7")
        }

        val rawJson = httpGet(forecastUrl)
            ?: throw IllegalStateException("Weather service did not respond. Check your internet connection.")

        val days = parseOpenMeteoDaily(rawJson)
        if (days.isEmpty()) {
            throw IllegalStateException("Weather service returned no daily forecast data.")
        }

        val report = ProjectWeatherReport(
            resolvedLocation = location.displayName,
            latitude = location.latitude,
            longitude = location.longitude,
            fetchedAtMs = now,
            days = days
        )
        cache[cacheKey] = CachedReport(report = report, expiresAtMs = now + CACHE_TTL_MS)
        report
    }

    /**
     * Resolves a job address to coordinates. [areaHint] is the company's city/state/ZIP: when the
     * address has no town, state or ZIP (e.g. "7 orman"), it's searched within the company's area
     * first, and searches stay in the company's country, so a bare street name can't land overseas.
     */
    private fun geocodeAddress(address: String, areaHint: String = ""): GeocodedPoint? {
        val hint = areaHint.trim().trim(',').trim()
        val countryCode = if (Regex("\\b\\d{5}(-\\d{4})?\\b").containsMatchIn(hint)) "us" else ""
        val complete = looksLikeCompleteAddress(address)

        // 0. Incomplete address: search it within the company's area, else use the company's area itself.
        //    (A nationwide search for a bare street name could land in the wrong state.)
        if (hint.isNotBlank() && !complete) {
            geocodeViaNominatim("$address, $hint", countryCode)?.let { return it }
            geocodeViaNominatim(hint, countryCode)?.let { return it.copy(displayName = "Near ${it.displayName}") }
        }

        // 1. OpenStreetMap Nominatim handles full street addresses, city/state, and ZIP codes.
        geocodeViaNominatim(address, countryCode)?.let { return it }

        // 2. Open-Meteo Geocoding API using extracted ZIP / City+State / City fallback tokens.
        val fallbacks = ExteriorWeatherRiskAnalyzer.extractGeocodeFallbackQueries(address)
        for (query in fallbacks) {
            geocodeViaOpenMeteo(query, countryCode)?.let { return it }
        }

        // 3. Device Android Geocoder (worldwide) only when there's no area hint to fall back on.
        if (hint.isBlank() || complete) {
            geocodeViaAndroidGeocoder(address)?.let { return it }
        }

        // 4. Last resort: the company's own area, labeled so it's clear it's approximate.
        if (hint.isNotBlank()) {
            geocodeViaNominatim(hint, countryCode)?.let { return it.copy(displayName = "Near ${it.displayName}") }
        }
        return null
    }

    private fun geocodeViaNominatim(query: String, countryCode: String = ""): GeocodedPoint? = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val country = if (countryCode.isNotBlank()) "&countrycodes=$countryCode" else ""
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&addressdetails=1$country&q=$encoded"
        val body = httpGet(url) ?: return@runCatching null
        val arr = JSONArray(body)
        if (arr.length() == 0) return@runCatching null
        val first = arr.getJSONObject(0)
        val lat = first.optString("lat").toDoubleOrNull() ?: return@runCatching null
        val lon = first.optString("lon").toDoubleOrNull() ?: return@runCatching null
        val addrObj = first.optJSONObject("address")
        val city = addrObj?.optString("city")?.takeIf { it.isNotBlank() }
            ?: addrObj?.optString("town")?.takeIf { it.isNotBlank() }
            ?: addrObj?.optString("village")?.takeIf { it.isNotBlank() }
            ?: addrObj?.optString("county")?.takeIf { it.isNotBlank() }
        val state = addrObj?.optString("state")?.takeIf { it.isNotBlank() }
        val shortName = listOfNotNull(city, state).joinToString(", ")
            .ifBlank { first.optString("display_name", query).split(",").take(2).joinToString(",").trim() }
        GeocodedPoint(lat, lon, shortName.ifBlank { query })
    }.getOrNull()

    private fun geocodeViaOpenMeteo(query: String, countryCode: String = ""): GeocodedPoint? = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val countryFilter = if (countryCode.isNotBlank()) "&countryCode=${countryCode.uppercase(Locale.US)}" else ""
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json$countryFilter"
        val body = httpGet(url) ?: return@runCatching null
        val root = JSONObject(body)
        val results = root.optJSONArray("results") ?: return@runCatching null
        if (results.length() == 0) return@runCatching null
        val first = results.getJSONObject(0)
        val lat = first.optDouble("latitude", Double.NaN)
        val lon = first.optDouble("longitude", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return@runCatching null
        val name = first.optString("name", "").trim()
        val admin1 = first.optString("admin1", "").trim()
        val country = first.optString("country_code", "").trim()
        val display = listOf(name, admin1.ifBlank { country })
            .filter { it.isNotBlank() }
            .joinToString(", ")
            .ifBlank { query }
        GeocodedPoint(lat, lon, display)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun geocodeViaAndroidGeocoder(address: String): GeocodedPoint? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        val geocoder = Geocoder(context, Locale.US)
        val results = geocoder.getFromLocationName(address, 1)
        val first = results?.firstOrNull() ?: return@runCatching null
        val label = listOfNotNull(first.locality, first.adminArea)
            .filter { it.isNotBlank() }
            .joinToString(", ")
            .ifBlank { address }
        GeocodedPoint(first.latitude, first.longitude, label)
    }.getOrNull()

    private fun parseOpenMeteoDaily(rawJson: String): List<DailyWeatherForecast> {
        val root = JSONObject(rawJson)
        val daily = root.optJSONObject("daily") ?: return emptyList()

        val times = daily.optJSONArray("time") ?: return emptyList()
        val codes = daily.optJSONArray("weather_code")
        val highs = daily.optJSONArray("temperature_2m_max")
        val lows = daily.optJSONArray("temperature_2m_min")
        val precipSums = daily.optJSONArray("precipitation_sum")
        val precipProbs = daily.optJSONArray("precipitation_probability_max")
        val winds = daily.optJSONArray("wind_speed_10m_max")

        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayFmt = SimpleDateFormat("EEE", Locale.US)

        return buildList {
            for (i in 0 until times.length()) {
                val dateIso = times.optString(i, "")
                if (dateIso.isBlank()) continue
                val dayLabel = if (i == 0) {
                    "Today"
                } else {
                    runCatching {
                        val parsed = isoFmt.parse(dateIso)
                        if (parsed != null) dayFmt.format(parsed) else dateIso.takeLast(5)
                    }.getOrDefault(dateIso.takeLast(5))
                }
                val code = codes?.optInt(i, 0) ?: 0
                add(
                    DailyWeatherForecast(
                        dateIso = dateIso,
                        dayLabel = dayLabel,
                        weatherCode = code,
                        conditionLabel = ExteriorWeatherRiskAnalyzer.wmoConditionLabel(code),
                        highTempF = highs?.optDouble(i, 70.0)?.takeUnless { it.isNaN() } ?: 70.0,
                        lowTempF = lows?.optDouble(i, 50.0)?.takeUnless { it.isNaN() } ?: 50.0,
                        precipProbabilityPct = precipProbs?.optInt(i, 0)?.coerceIn(0, 100) ?: 0,
                        precipInches = precipSums?.optDouble(i, 0.0)?.takeUnless { it.isNaN() }?.coerceAtLeast(0.0) ?: 0.0,
                        maxWindMph = winds?.optDouble(i, 0.0)?.takeUnless { it.isNaN() }?.coerceAtLeast(0.0) ?: 0.0
                    )
                )
            }
        }
    }

    private fun httpGet(urlString: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "JobSiteQuoteAndroid/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) {
                return null
            }
            BufferedReader(InputStreamReader(connection.inputStream)).use { reader ->
                reader.readText()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private val US_STATE_CODES = setOf(
            "AL", "AK", "AZ", "AR", "CA", "CO", "CT", "DE", "DC", "FL", "GA", "HI", "ID", "IL", "IN", "IA",
            "KS", "KY", "LA", "ME", "MD", "MA", "MI", "MN", "MS", "MO", "MT", "NE", "NV", "NH", "NJ", "NM",
            "NY", "NC", "ND", "OH", "OK", "OR", "PA", "RI", "SC", "SD", "TN", "TX", "UT", "VT", "VA", "WA",
            "WV", "WI", "WY"
        )

        /** True when the address includes a ZIP, a town (comma-separated part), or ends in a state code. */
        fun looksLikeCompleteAddress(address: String): Boolean {
            val a = address.trim()
            if (Regex("\\b\\d{5}(-\\d{4})?\\b").containsMatchIn(a)) return true
            if (a.contains(',')) return true
            val words = a.split(Regex("\\s+"))
            return words.size >= 3 && words.last().uppercase(Locale.US) in US_STATE_CODES && words.last().length == 2
        }

        private const val CACHE_TTL_MS = 30L * 60L * 1000L
        private const val HUB_CACHE_TTL_MS = 15L * 60L * 1000L
    }
}
