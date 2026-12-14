package com.zulfakar.kidshome

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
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
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** Where the TV is: drives the weather and the prayer schedule. */
data class Place(
    val name: String,
    val lat: Double,
    val lon: Double,
    /** Kabupaten/kota, e.g. "Kab. Lombok Timur". */
    val regency: String?,
    /** myQuran (Kemenag) city id for [regency]; null → prayer times by coordinates. */
    val myQuranId: String?,
    /** True when this came from the TV's location, false for the built-in default or a pick. */
    val detected: Boolean,
    /** A parent chose it in "Pilih lokasi". */
    val manual: Boolean = false,
) {
    /** Changes whenever the weather/prayer data must be fetched again. */
    val key: String get() = myQuranId?.let { "mq:$it" } ?: "ll:%.2f,%.2f".format(Locale.US, lat, lon)
}

enum class LocationStatus { Ok, NoPermission, LocationOff, NotFound, Default }

/** A search result in "Pilih lokasi". */
data class PlaceCandidate(val name: String, val regency: String?, val province: String?, val lat: Double, val lon: Double)

object PlaceRepo {
    private const val TAG = "KidsHomePlace"
    private const val PREFS = "place"
    /** Look again at most this often on its own (the parent screen can force it). */
    private const val REFRESH_MS = 6 * 3600_000L
    /** Ignore moves smaller than this (Wi-Fi location wobbles). */
    private const val MOVE_METERS = 3_000f

    val DEFAULT = Place(Config.PLACE_NAME, Config.LATITUDE, Config.LONGITUDE, "Kab. Lombok Timur", Config.MYQURAN_CITY_ID, false)

    private val _place = MutableStateFlow<Place?>(null)
    val place: StateFlow<Place?> = _place
    val status = MutableStateFlow(LocationStatus.Default)

    fun current(ctx: Context): Place {
        _place.value?.let { return it }
        val p = load(ctx) ?: DEFAULT
        _place.value = p
        return p
    }

    /** What's stopping the TV from finding its location right now, without looking it up. */
    fun quickStatus(ctx: Context): LocationStatus = when {
        !hasPermission(ctx) -> LocationStatus.NoPermission
        ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled != true -> LocationStatus.LocationOff
        else -> status.value.takeIf { it == LocationStatus.NotFound } ?: LocationStatus.Ok
    }

    /** The parent answered the location question (yes or no); don't ask again on every start. */
    fun answered(ctx: Context) = prefs(ctx).getBoolean("answered", false)
    fun setAnswered(ctx: Context) = prefs(ctx).edit().putBoolean("answered", true).apply()

    fun hasPermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Updates the place from the TV's location if it's due (or [force]). Never throws. */
    suspend fun refresh(ctx: Context, force: Boolean = false): Place {
        val saved = current(ctx)
        val prefs = prefs(ctx)
        if (!force && System.currentTimeMillis() - prefs.getLong("checkedAt", 0) < REFRESH_MS) return saved
        if (!hasPermission(ctx)) { status.value = LocationStatus.NoPermission; return saved }
        val lm = ctx.getSystemService(LocationManager::class.java)
        if (lm == null || !lm.isLocationEnabled) { status.value = LocationStatus.LocationOff; return saved }
        val loc = locate(ctx, lm)
        prefs.edit().putLong("checkedAt", System.currentTimeMillis()).apply()
        if (loc == null) { status.value = LocationStatus.NotFound; return saved }
        status.value = LocationStatus.Ok
        val moved = FloatArray(1).also { Location.distanceBetween(saved.lat, saved.lon, loc.latitude, loc.longitude, it) }[0]
        if (saved.detected && moved < MOVE_METERS && !force) return saved
        if (saved.detected && moved < MOVE_METERS && saved.myQuranId != null) return saved
        val p = withContext(Dispatchers.IO) { describe(ctx, loc.latitude, loc.longitude) }
        Log.d(TAG, "place: ${p.name} / ${p.regency} / ${p.myQuranId}")
        save(ctx, p)
        return p
    }

    @SuppressLint("MissingPermission")
    private suspend fun locate(ctx: Context, lm: LocationManager): Location? {
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < REFRESH_MS }
            .maxByOrNull { it.time }
        if (recent != null) return recent
        val provider = providers.firstOrNull() ?: return null
        return withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine { cont ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(l: Location) { lm.removeUpdates(this); if (cont.isActive) cont.resume(l) }
                    @Deprecated("old API") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                    override fun onProviderEnabled(p: String) {}
                    override fun onProviderDisabled(p: String) {}
                }
                runCatching { lm.requestSingleUpdate(provider, listener, Looper.getMainLooper()) }
                    .onFailure { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { lm.removeUpdates(listener) }
            }
        }
    }

    /** Names the spot and finds its Kemenag regency. Falls back to coordinates only. */
    private fun describe(ctx: Context, lat: Double, lon: Double): Place {
        var name: String? = null
        var regency: String? = null
        runCatching {
            if (Geocoder.isPresent()) {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale("id", "ID")).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { a ->
                    name = a.subLocality ?: a.locality
                    regency = a.subAdminArea
                }
            }
        }.onFailure { Log.d(TAG, "geocoder: ${it.message}") }
        if (regency == null) runCatching {
            // OpenStreetMap's reverse geocoder, used only when the TV has none.
            val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=14&accept-language=id" +
                "&lat=$lat&lon=$lon"
            val a = JSONObject(httpGet(url, "KidsHome-TV-Launcher") ?: return@runCatching).getJSONObject("address")
            name = name ?: listOf("village", "suburb", "town", "city_district", "city").firstNotNullOfOrNull { a.optString(it).ifBlank { null } }
            regency = listOf("county", "city", "regency", "state_district").firstNotNullOfOrNull { a.optString(it).ifBlank { null } }
        }.onFailure { Log.d(TAG, "nominatim: ${it.message}") }
        val match = regency?.let { runCatching { findMyQuran(it) }.getOrNull() }
        return Place(
            name = name ?: regency ?: "%.2f, %.2f".format(Locale.US, lat, lon),
            lat = lat, lon = lon,
            regency = match?.second ?: regency,
            myQuranId = match?.first,
            detected = true,
        )
    }

    /** "Kabupaten Lombok Timur" / "Lombok Timur Regency" / "Kota Bandung" → myQuran (id, label). */
    internal fun findMyQuran(regency: String): Pair<String, String>? {
        val q = RegencyName.parse(regency)
        val body = httpGet("https://api.myquran.com/v2/sholat/kota/cari/" + URLEncoder.encode(q.name.lowercase(), "UTF-8").replace("+", "%20"))
            ?: return null
        val json = JSONObject(body)
        if (!json.optBoolean("status")) return null
        val data = json.getJSONArray("data")
        val options = (0 until data.length()).map { data.getJSONObject(it).let { o -> o.getString("id") to o.getString("lokasi") } }
        return RegencyName.pick(q, options)?.let { (id, lokasi) -> id to RegencyName.pretty(lokasi) }
    }

    /** Places in Indonesia matching [query] (Open-Meteo geocoding). */
    suspend fun search(query: String): List<PlaceCandidate> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val body = httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=12&language=id&countryCode=ID&format=json")
            ?: throw java.io.IOException("offline")
        val arr = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            PlaceCandidate(
                name = o.getString("name"),
                regency = o.optString("admin2").ifBlank { null },
                province = o.optString("admin1").ifBlank { null }?.removePrefix("Propinsi ")?.removePrefix("Provinsi "),
                lat = o.getDouble("latitude"), lon = o.getDouble("longitude"),
            )
        }
    }

    /** Makes [c] the TV's place (until the TV finds its own location). */
    suspend fun choose(ctx: Context, c: PlaceCandidate): Place = withContext(Dispatchers.IO) {
        // A "Kota X" result is its own regency.
        val regencyName = c.regency ?: c.name
        val match = runCatching { findMyQuran(regencyName) }.getOrNull()
            ?: if (c.regency != null) runCatching { findMyQuran(c.name) }.getOrNull() else null
        val p = Place(c.name, c.lat, c.lon, match?.second ?: c.regency, match?.first, detected = false, manual = true)
        save(ctx, p)
        status.value = LocationStatus.Default
        p
    }

    private fun save(ctx: Context, p: Place) {
        prefs(ctx).edit()
            .putString("json", JSONObject().apply {
                put("name", p.name); put("lat", p.lat); put("lon", p.lon)
                put("regency", p.regency ?: ""); put("myQuranId", p.myQuranId ?: ""); put("detected", p.detected); put("manual", p.manual)
            }.toString())
            .apply()
        _place.value = p
    }

    private fun load(ctx: Context): Place? = prefs(ctx).getString("json", null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"),
                o.optString("regency").ifBlank { null }, o.optString("myQuranId").ifBlank { null }, o.optBoolean("detected"),
                o.optBoolean("manual"))
        }.getOrNull()
    }

    private fun httpGet(url: String, userAgent: String? = null): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            userAgent?.let { setRequestProperty("User-Agent", it) }
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Pure name matching for regencies, kept apart so it can be unit-tested. */
object RegencyName {
    data class Query(val name: String, val isCity: Boolean?)

    fun parse(raw: String): Query {
        var s = raw.trim()
        var city: Boolean? = null
        val lower = s.lowercase()
        when {
            lower.startsWith("kabupaten ") -> { s = s.substring(10); city = false }
            lower.startsWith("kab. ") -> { s = s.substring(5); city = false }
            lower.startsWith("kab ") -> { s = s.substring(4); city = false }
            lower.startsWith("kotamadya ") -> { s = s.substring(10); city = true }
            lower.startsWith("kota ") -> { s = s.substring(5); city = true }
            lower.endsWith(" regency") -> { s = s.dropLast(8); city = false }
            lower.endsWith(" city") -> { s = s.dropLast(5); city = true }
        }
        return Query(s.trim(), city)
    }

    /** Picks the myQuran entry ("KAB. X" / "KOTA X") that names exactly the same place. */
    fun pick(q: Query, options: List<Pair<String, String>>): Pair<String, String>? {
        val want = q.name.uppercase()
        val exact = options.filter { parse(it.second).name.uppercase() == want }
        return when {
            exact.isEmpty() -> null
            q.isCity == null -> exact.firstOrNull { parse(it.second).isCity == false } ?: exact.first()
            else -> exact.firstOrNull { parse(it.second).isCity == q.isCity } ?: exact.first()
        }
    }

    /** "KAB. LOMBOK TIMUR" → "Kab. Lombok Timur". */
    fun pretty(lokasi: String) = lokasi.lowercase().split(" ").joinToString(" ") { w ->
        w.replaceFirstChar { it.titlecase() }
    }
}
