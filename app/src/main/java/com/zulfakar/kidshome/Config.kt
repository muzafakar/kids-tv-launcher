package com.zulfakar.kidshome

/** Everything you might want to tweak lives here. */
object Config {
    // Starting place until the TV finds its own location (Settings → Location must be on and the
    // location permission granted). Weather and prayer times then follow the TV; the clock follows
    // the TV's own time zone setting.
    const val PLACE_NAME = "Aikmel"
    const val LATITUDE = -8.5678
    const val LONGITUDE = 116.5305
    // myQuran (Kemenag) city id for Kab. Lombok Timur (search: api.myquran.com/v2/sholat/kota/cari/<name>).
    const val MYQURAN_CITY_ID = "1805"

    const val WEATHER_REFRESH_MS = 30L * 60 * 1000
    const val WEATHER_RETRY_MS = 5L * 60 * 1000
    // Prayer break: watching pauses from each prayer time for this long (parent can skip it).
    const val PRAYER_BREAK_MIN = 30
    const val PRAYER_WARN_MIN = 5
    /** Test hook: moves today's Dzuhur to app start + N minutes. Keep null in real builds. */
    val TEST_PRAYER_OFFSET_MIN: Int? = null
    const val PRAYER_RETRY_MS = 30_000L
    const val FIRST_LOAD_RETRY_MS = 30_000L
    // Screen time
    const val DEFAULT_DAILY_LIMIT_MIN = 120
    const val MIN_LIMIT_MIN = 15
    const val MAX_LIMIT_MIN = 360
    const val LIMIT_STEP_MIN = 15
    const val WARN_AT_MIN = 5
    const val TICK_MS = 5_000L
    const val PARENT_SESSION_MS = 5L * 60 * 1000

    // Videos shown on the home screen (relative to /sdcard), played with VLC.
    const val VIDEO_FOLDER = "Movies"
    const val MAX_VIDEOS = 40
    /** Companion phone app: HTTP port and LAN service type. */
    const val COMPANION_PORT = 8765
    const val COMPANION_SERVICE_TYPE = "_kidshome._tcp"

    const val VIDEO_PLAYER_PKG = "org.videolan.vlc"

    const val SCREENSAVER_QUOTE_MS = 5_000L
    const val QUOTE_ROTATE_MS = 10L * 60 * 1000

    /** Tile colours for pinned apps that are not in [KID_APPS]. */
    val TILE_COLORS = listOf(0xFFA0E7E5, 0xFFB4F8C8, 0xFFFBE7C6, 0xFFC3B1E1, 0xFFFFAEBC, 0xFFFFD6A5)

    /** Default pinned apps (until a parent changes them) and their tile labels/colours. */
    val KID_APPS = listOf(
        KidApp("com.google.android.youtube.tvkids", "YouTube Kids", 0xFFFFD166),
        KidApp("com.google.android.youtube.tv", "YouTube", 0xFFFF8FA3),
    )
}

data class KidApp(val packageName: String, val label: String, val color: Long)
