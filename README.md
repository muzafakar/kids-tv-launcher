# Kids Home — a kid-friendly Android TV launcher

A clean, ad-free home screen for Android TV sticks (built and tested on a Mi TV Stick, Android 10), written in Kotlin with Jetpack Compose for TV.

## Features
- **Home screen:** clock and greeting, weather card (Open-Meteo), prayer-time strip (myQuran / Kemenag, Aladhan fallback), rotating bilingual quotes.
- **Pinned apps:** parents choose which apps show as big tiles; the apps row can be hidden.
- **Local videos:** videos in `/sdcard/Movies` appear as a thumbnail grid and play in VLC, with resume, watch progress, a "watched" badge and optional autoplay of the next video.
- **Screen time:** daily budget (default 2 h), 5-minute warning, friendly lock screen when time is up.
- **Prayer breaks:** at each prayer time watching stops for 30 minutes behind a friendly prayer screen, with a warning 5 minutes before.
- **Parent controls:** 4-digit PIN guards Settings, all apps, extra time, limits and layout options.
- **Screensaver:** full-screen shuffled quotes, a new one every 5 seconds.

## Configuration
Location, prayer area, limits and the video folder live in `app/src/main/java/com/zulfakar/kidshome/Config.kt`.

## Build and install
```bash
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

One-time permissions (the screen-time enforcer needs them):
```bash
adb shell appops set com.zulfakar.kidshome GET_USAGE_STATS allow
adb shell appops set com.zulfakar.kidshome SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +com.zulfakar.kidshome
```

To make it the only home screen, remove or disable the stock launcher, then press Home.
Forgot the PIN? `adb shell pm clear com.zulfakar.kidshome` resets the PIN and settings.

## Notes
- The release build is signed with the debug key, for sideloading only.
- Videos play in [VLC for Android](https://www.videolan.org/vlc/download-android.html).
