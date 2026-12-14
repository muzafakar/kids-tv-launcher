# Kids Home — a kid-friendly Android TV launcher

A clean, ad-free home screen for Android TV sticks (built and tested on a Mi TV Stick, Android 10), written in Kotlin with Jetpack Compose for TV.

## Download

[![Build APK](https://github.com/muzafakar/kids-tv-launcher/actions/workflows/build.yml/badge.svg)](https://github.com/muzafakar/kids-tv-launcher/actions/workflows/build.yml)

**[⬇️ Download the latest Kids Home APK](https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home.apk)** (for the TV) · **[📱 Kids Home Companion](https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home-companion.apk)** (for the parent's Android phone; [32-bit phones](https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home-companion-armeabi-v7a.apk)) · [all releases](https://github.com/muzafakar/kids-tv-launcher/releases)

### Install on an Android TV (no computer needed)
1. On the TV, install **Downloader** (by AFTVnews) from the Play Store.
2. Open Downloader and type this address, then press Go:
   `https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home.apk`
3. When asked, allow Downloader to install unknown apps, then press **Install**.
4. Press **Home** on the remote and pick **Kids Home** if the TV asks which home screen to use.
5. Open 🔒 **Orang tua** to create your parent PIN.

To update later, repeat steps 2–3: the new version installs over the old one and keeps your PIN and settings.

> **Good to know:** weather, prayer times, quotes, the video grid and the screensaver work right after installing.
> The **screen-time limit and prayer breaks** need the *usage access* permission, which Android TV has no settings screen for, and on most TVs the stock launcher has to be removed before Kids Home can be the home screen. Both need a computer once: see [Device setup](#device-setup-mi-tv-stick-android-10).

## Screenshots

![Home screen: clock, weather, prayer times, video grid with watch progress, and a quote](docs/screenshots/home.png)

| Prayer break | Parent controls | Quote screensaver |
|---|---|---|
| ![Prayer break lock screen](docs/screenshots/prayer-break.png) | ![Parent controls](docs/screenshots/parent.png) | ![Quote screensaver](docs/screenshots/screensaver.png) |

<sub>Video thumbnails are blurred in the screenshot.</sub>

## Companion app (HP orang tua)
Manage the kids' watching time and videos on the TV from an Android phone on the **same home Wi-Fi**. No cloud, no account: the phone talks straight to the TV.

<p align="right">
<img src="docs/screenshots/companion-time.png" alt="Companion app: today's watching time and controls" width="260">
<img src="docs/screenshots/companion.png" alt="Companion app: storage, uploads and the TV's video list" width="260">
<img src="docs/screenshots/companion-download.png" alt="Companion app: downloading a Creative Commons video from a link" width="260">
<img src="docs/screenshots/companion-remote.png" alt="Companion app: the phone as a TV remote" width="260">
</p>

**⏳ Waktu tab** (watching time, live while the app is open):
- See time used and left today, the daily limit and any extra time, plus the running prayer break or the next prayer.
- **Add extra time** today: tap +15 / +30 / +60 to build up the amount, then press **Tambahkan** to send it. It unlocks the TV if time was up.
- **Change the daily limit** (15 minutes to 6 hours): adjust with − / +, then press **Simpan**.
- **Izinkan nonton sekarang:** skip the prayer break that is running now.
- **Hentikan sekarang:** end watching right away (the TV reacts within a second); it stays stopped until you add time or until midnight.

**🎬 Video tab:**
- **Add videos:** pick one or more videos on the phone; they upload to the TV's `Movies` folder in the background with a progress notification. Videos that won't fit are refused up front (the TV keeps 300 MB free).
- **See storage left** on the TV.
- **Rename**, **delete** and **reset watch progress** of any video.
- **Play on TV:** starts the video in VLC on the TV (not during a prayer break or when the day's time is used up).
- The TV's video grid updates by itself after every change.

**⬇ Unduh tab** (download videos on the phone, powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp), like [ytdlnis](https://github.com/deniscerri/ytdlnis)):
- Paste a link (YouTube and [many other sites](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md)) and press **Cari**, or in the YouTube app or a browser tap **Share → Kids Home Companion**.
- A confirm sheet shows the thumbnail, title and length. Pick **360p / 480p / 720p** (with estimated sizes; 480p is plenty for a 720p TV) and switch **Kirim ke TV otomatis** on or off. It remembers your last choice and warns when the TV may not have room.
- Downloads run in the background with a notification (and a cancel button). Files are MP4 (H.264 + AAC), which the TV stick plays smoothly.
- Every download is **kept on the phone** (in the app's own folder, removed if you uninstall the app), so you can **send it to the TV later**, play it on the phone, or delete it.
- Sites change often, so the app updates yt-dlp by itself about once a week; ⋮ → **Perbarui mesin unduh** does it now, and a failed download offers "Perbarui mesin & coba lagi".

**🎮 Remote tab** (use the phone as the TV remote):
- Round **D-pad** with **OK**, plus **Kembali** (Back), **Home** and **Bisu** (mute). Hold an arrow to keep moving.
- **⏪ ⏯ ⏩** for VLC, YouTube and other players.
- **Volume − / +**. On an HDMI stick the volume goes to the TV set, so no level is shown.
- **⌨ Ketik di TV:** when a search box is selected on the TV, type on the phone's keyboard instead of the on-screen one.
- Every button gives a short vibration when pressed.
- It uses Android TV's built-in remote service (the same one the Google TV phone app uses), so it reacts like a real remote and doesn't need Kids Home or adb. First use: press **Tampilkan kode di TV**, then type the 6-character code the TV shows. The TV's certificate is remembered, so the phone only talks to that TV.
- Time limits and prayer breaks still apply: apps opened with the remote get closed when watching isn't allowed.

> Only download videos you're allowed to keep (your own, or ones whose licence or owner allows it, e.g. Creative Commons). Downloading may be against a site's terms of service. DRM-protected videos can't be downloaded.

**Pairing**
1. Install [`kids-home-companion.apk`](https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home-companion.apk) on the phone (Android 8 or newer, 64-bit ARM: almost every phone from the last several years). For older 32-bit phones use [`kids-home-companion-armeabi-v7a.apk`](https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home-companion-armeabi-v7a.apk). The app is about 55 MB because it carries the download engine (Python, yt-dlp, ffmpeg).
2. On the TV open 🔒 **Orang tua** → 📱 **HP orang tua**. A 6-digit code appears.
3. Open the app on the phone, pick the TV from the list (or type its IP address), and enter the code.

The TV page lists paired phones and has **Putuskan semua HP** to unpair them all. On the phone, ⋮ → *Ganti / putuskan TV* unpairs just that phone (and forgets the remote pairing).

> The connection is plain HTTP on your home network, protected by the pairing token but not encrypted. Fine at home; don't pair over public Wi-Fi.
<br clear="right">

## Features
- **Home screen:** clock and greeting, weather card (Open-Meteo), prayer-time strip (myQuran / Kemenag, Aladhan fallback), rotating bilingual quotes.
- **Location:** weather and prayer times follow where the TV is. Kids Home asks for location permission and uses Android's Wi-Fi location (checked at most every 6 hours). Prayer times use the official Kemenag schedule of the matching regency, or Aladhan's Kemenag method at the exact spot if there's no match. If the TV can't find itself (common on sticks: Google may not know your Wi-Fi), pick the place in 🔒 Orang tua → **📍 Pilih lokasi**: type a village or town and choose it from the list. The clock and prayer times follow the TV's own time zone.
- **Pinned apps:** parents choose which apps show as big tiles; the apps row can be hidden.
- **Local videos:** videos in `/sdcard/Movies` appear as a thumbnail grid and play in VLC, with resume, watch progress, a "watched" badge and optional autoplay of the next video.
- **Screen time:** daily budget (default 2 h), 5-minute warning, friendly lock screen when time is up.
- **Prayer breaks:** at each prayer time watching stops for 30 minutes behind a friendly prayer screen, with a warning 5 minutes before.
- **Parent controls:** 4-digit PIN guards Settings, all apps, extra time, limits and layout options.
- **Screensaver:** full-screen shuffled quotes, a new one every 5 seconds.
- **Companion app:** see and control watching time, and add, delete, rename and play the TV's videos, from a parent's phone (see above).

## Configuration
Limits, the video folder and the fallback location (used until the TV finds or is given one) live in `app/src/main/java/com/zulfakar/kidshome/Config.kt`.

## Device setup (Mi TV Stick, Android 10)

These steps were used on a Xiaomi Mi TV Stick (MiTV-AESP0). Package names can differ on other models: list what is installed first with `adb shell pm list packages`.

System apps are removed with `pm uninstall -k --user 0`. This hides the app for the main user without touching the system partition, so no root is needed and every step can be undone (see [Undo](#undo)). A factory reset also brings everything back.

### 1. Connect over adb
On the TV: Settings → Device Preferences → About → press OK on **Build** 7 times, then turn on **USB debugging** / **Network debugging** in Developer options.

```bash
adb connect <tv-ip>:5555
```

On macOS 15+, if `adb connect` fails with "No route to host", allow your terminal under System Settings → Privacy & Security → **Local Network**, then run `adb kill-server` and connect again.

### 2. Remove streaming apps you don't want
```bash
for p in com.netflix.ninja com.amazon.amazonvideo.livingroom com.google.android.videos \
         com.google.android.music com.google.android.youtube.tvmusic \
         com.google.android.play.games com.mitv.videoplayer; do
  adb shell pm uninstall -k --user 0 $p
done
```
Keep `com.google.android.youtube.tv` if you want YouTube. Apps you installed yourself are removed with a plain `adb uninstall <package>`.

### 3. Remove Xiaomi ads, PatchWall feeds and telemetry
```bash
for p in com.mitv.tvhome.michannel com.mitv.tvhome.mitvplus com.miui.tv.analytics \
         com.xiaomi.statistic com.xm.webcontent com.mitv.download.service \
         com.xiaomo.tv.milegal com.xiaomi.android.tvsetup.partnercustomizer \
         android.autoinstalls.config.xioami.mibox3; do
  adb shell pm uninstall -k --user 0 $p
done
```
The last two packages push partner apps (Netflix, Prime Video…) and reinstall them after updates.

### 4. Remove Google extras and unused Android apps
```bash
for p in com.google.android.feedback com.google.android.tv.bugreportsender \
         com.google.android.backdrop com.android.printspooler; do
  adb shell pm uninstall -k --user 0 $p
done
adb shell pm disable-user --user 0 com.android.camera2
adb shell pm disable-user --user 0 com.android.gallery3d
```
Camera and Gallery came back after a reboot when uninstalled, so they are disabled instead. `backdrop` is the photo screensaver; the Kids Home quote screensaver replaces it.

**Keep these:** Play Store (`com.android.vending`, to install YouTube Kids), Google services, voice search (`com.google.android.katniss`), Chromecast, the Mi Bluetooth/remote service, Xiaomi system services and the system updater. Removing them can break the remote, casting or updates.

### 5. Install Kids Home
Download the APK and install it:
```bash
curl -L -o kids-home.apk https://github.com/muzafakar/kids-tv-launcher/releases/latest/download/kids-home.apk
adb install -r kids-home.apk
```
Or build it yourself:
```bash
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

One-time permissions (the screen-time enforcer and the video grid need them):
```bash
adb shell appops set com.zulfakar.kidshome GET_USAGE_STATS allow
adb shell appops set com.zulfakar.kidshome SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +com.zulfakar.kidshome
adb shell pm grant com.zulfakar.kidshome android.permission.READ_EXTERNAL_STORAGE
adb shell pm grant com.zulfakar.kidshome android.permission.WRITE_EXTERNAL_STORAGE
adb shell pm grant com.zulfakar.kidshome android.permission.ACCESS_COARSE_LOCATION
```
(The write permission lets the companion app add and delete videos; Kids Home also asks for it on first start.)

### 6. Remove the stock launcher
Do this **only after** Kids Home is installed, so the TV always has a home screen. Android won't let a third-party launcher replace the system one, so the stock launchers have to go:
```bash
for p in com.google.android.tvlauncher com.google.android.tvrecommendations com.mitv.tvhome.atv; do
  adb shell pm uninstall -k --user 0 $p
done
adb shell cmd package set-home-activity com.zulfakar.kidshome/.MainActivity
adb shell input keyevent HOME
```
Check that Kids Home is now the home screen:
```bash
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```
Reboot once (`adb reboot`) and confirm Kids Home comes back on its own.

### 7. Recommended apps
- [VLC for Android](https://www.videolan.org/vlc/download-android.html) — plays the local videos (`armeabi-v7a` build for the Mi TV Stick).
- [Material Files](https://github.com/zhanghai/MaterialFiles) — ad-free file manager; also acts as the system file picker, which Android TV lacks.
- YouTube Kids from the Play Store.

Put kids' videos in `/sdcard/Movies`:
```bash
adb push my-video.mp4 /sdcard/Movies/
```

### Undo
Bring back any removed system app, e.g. the stock launcher:
```bash
adb shell cmd package install-existing com.google.android.tvlauncher
```
Re-enable a disabled app:
```bash
adb shell pm enable com.android.camera2
```
Forgot the parent PIN? This resets the PIN and settings:
```bash
adb shell pm clear com.zulfakar.kidshome
```

## Releases
GitHub Actions ([`.github/workflows/build.yml`](.github/workflows/build.yml)) runs the unit tests and builds the APK on every push and pull request; the APK is attached to each run as an artifact.
To publish a new version for download, push a version tag:
```bash
git tag v1.1.0 && git push origin v1.1.0
```
The workflow then creates a GitHub Release with `kids-home.apk` (TV), `kids-home-companion.apk` (phone, 64-bit ARM) and `kids-home-companion-armeabi-v7a.apk` (phone, 32-bit ARM).

Release APKs are signed with the project's release key, stored as encrypted repository secrets (`KIDSHOME_KEYSTORE_BASE64`, `KIDSHOME_KEYSTORE_PASSWORD`, `KIDSHOME_KEY_ALIAS`, `KIDSHOME_KEY_PASSWORD`). Local builds use the same key if `~/.android/kidshome-release/keystore.properties` exists, otherwise the debug key. `versionCode` is the git commit count and `versionName` comes from the latest tag.

## Notes
- Videos play in [VLC for Android](https://www.videolan.org/vlc/download-android.html).

## License
Kids Home is free software under the [GNU General Public License v3.0](LICENSE).

The companion app's download feature uses [yt-dlp](https://github.com/yt-dlp/yt-dlp) (Unlicense), [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (GPL-3.0) with Python and [FFmpeg](https://ffmpeg.org), and was inspired by [ytdlnis](https://github.com/deniscerri/ytdlnis) (GPL-3.0). The remote follows the Android TV Remote protocol as documented by [androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache-2.0).
