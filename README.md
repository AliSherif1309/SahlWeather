<div align="center">

<img src="docs/banner.svg" alt="Sahl Weather · سهل للطقس" width="100%"/>

<br/><br/>

[![Latest Release](https://img.shields.io/github/v/release/AliSherif1309/SahlWeather?label=Latest%20Release&color=0B5D4B&style=for-the-badge)](https://github.com/AliSherif1309/SahlWeather/releases/latest)
![License](https://img.shields.io/badge/License-Open%20Source-1E8A70?style=for-the-badge)
![Android API](https://img.shields.io/badge/Android-API%2026%E2%80%9335-073D32?style=for-the-badge)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-D4AF37?style=for-the-badge&labelColor=073D32)
![Zero Ads](https://img.shields.io/badge/Privacy-Zero%20Ads-0B5D4B?style=for-the-badge)

</div>

---

**Sahl Weather (`سهل للطقس`)** is a calm, ad-free, offline-cached Android weather, Gulf dust, and air quality app (`com.sahl.weather`) powered by the free **Open-Meteo** API and built with pure platform Android Views and zero third-party runtime dependencies.

> **سهل للطقس:** تطبيق طقس وجودة هواء وغبار الخليج بدون إعلانات، يعتمد على **Open-Meteo** مع تخزين محلي للعمل دون اتصال، واجهة عربية وإنجليزية كاملة (RTL/LTR) بهوية الزمرد الداكن والذهب وخط ثمانية المدمج.

---

## ✨ Highlights · أبرز المميزات

| Feature | What it gives you |
|---|---|
| 🌤️ **Forecast & Metrics** | Current temperature, feels-like, humidity, wind speed & compass direction, UV index, visibility, sunrise/sunset, 24-hour hourly strip, and 7-day forecast with custom min/max range bars. |
| 🌬️ **Dust & Air Quality** | Dedicated Open-Meteo Air Quality card showing `PM10`, `PM2.5`, airborne `Dust` (`µg/m³`), and European/US AQI badges with Gulf dust advisories. |
| 📍 **Multi-City & Smart GPS** | Optional `ACCESS_COARSE_LOCATION` auto-detection with a 25 km city-name cache guard (never overwrites a valid city name with raw coordinates), EN/AR Open-Meteo Geocoding search, swipe between cities, and offline forecast caching. |
| ⚙️ **Units & Home Widget** | `°C` / `°F`, `km/h` / `m/s`, numeral style (`١٢٣` / `123`) toggle, light/dark themes, and a dark-emerald & gold Home Screen Widget. |
| 🌙 **Pure Platform Craft** | 100% pure platform Android Views (`HttpURLConnection` + `org.json`, zero third-party runtime dependencies), full Arabic RTL, bundled offline **Thmanyah Sans**, and crisp custom vector icons. |

---

## 📲 Install & Update

### 1. SahlHub (Recommended)
Install and keep **Sahl Weather** automatically verified and updated via **[Sahl Hub](https://github.com/AliSherif1309/SahlHub/releases/latest)**.

### 2. GitHub Releases
1. Tap **[Latest Release](https://github.com/AliSherif1309/SahlWeather/releases/latest)** above and download `SahlWeather-v*.apk`.
2. Verify the APK SHA-256 checksum against `SHA256SUMS.txt` attached to the release.
3. Open the downloaded `.apk` on your Android device (Android 8.0+ / API 26+) to install.

### 3. Obtainium
Track signed releases automatically in **[Obtainium](https://github.com/ImranR98/Obtainium)**:
- **App Source URL:** `https://github.com/AliSherif1309/SahlWeather`
- **APK Asset Pattern:** `SahlWeather-v.*\.apk`

### Signing Key Transparency
- **Package ID:** `com.sahl.weather`
- **Release Signer:** `CN=Sahl Apps`
- **SHA-256 Fingerprint:** `29:74:9F:66:4C:0B:22:34:98:14:F7:10:F6:D8:56:FB:3D:85:7B:15:B9:E8:A2:17:CB:FA:4B:74:E6:6C:79:BE`

---

## 🛠️ Build & Test

Requires JDK 17 and Android SDK 35 (`minSdk = 26`, `targetSdk = 35`):

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
python3 tools/prepare_thmanyah.py --check-apk app/build/outputs/apk/debug/app-debug.apk
```

---

## 🌿 The Sahl Apps Family · عائلة تطبيقات سهل

A calm, ad-free, bilingual (**Arabic & English**) suite of everyday Android apps crafted in **Dark Emerald & Gold**:

| App | Purpose |
|---|---|
| [Sahl Hub](https://github.com/AliSherif1309/SahlHub) | Verified catalog & updater for the Sahl suite |
| [Sahl Adhan](https://github.com/AliSherif1309/SahlAdhan) | Offline prayer times, adhan alerts & widgets |
| [Sahl Qibla](https://github.com/AliSherif1309/SahlQibla) | Qibla compass & orientation |
| [Sahl Clock](https://github.com/AliSherif1309/SahlClock) | Alarms, Fajr prayer-linked alarms, world clock, timer & stopwatch |
| [Sahl Calendar](https://github.com/AliSherif1309/SahlCalendar) | Dual Gregorian & Hijri (Umm al-Qura) calendar |
| [Sahl Weather](https://github.com/AliSherif1309/SahlWeather) | Weather, Gulf dust & air quality via Open-Meteo |
| [Sahl Calc](https://github.com/AliSherif1309/SahlCalc) | Zero-permission scientific calculator & unit converter |
| [Sahl Recorder](https://github.com/AliSherif1309/SahlRecorder) | Offline AAC/M4A voice recorder with waveform & bookmarks |
| [Sahl Tasks](https://github.com/AliSherif1309/SahlTasks) | Offline task, habit & focus manager |
| [Sahl Notes](https://github.com/AliSherif1309/SahlNotes) | Offline-first dark-emerald notes & checklists |
| [Sahl Bookmarks](https://github.com/AliSherif1309/SahlBookmarks) | Lightweight Share-to-Save inbox |

Also in the family: [Sahl Theme](https://github.com/AliSherif1309/SahlHome) · [Sahl Phone](https://github.com/AliSherif1309/SahlPhone) · [Sahl Contacts](https://github.com/AliSherif1309/SahlContacts) · [Sahl Messages](https://github.com/AliSherif1309/SahlMessages) · [Sahl Voice](https://github.com/AliSherif1309/SahlVoice) · [Sahl Camera](https://github.com/AliSherif1309/SahlCamera) · [Sahl Gallery](https://github.com/AliSherif1309/SahlGallery) · [Sahl Files](https://github.com/AliSherif1309/SahlFiles) · [Sahl PDF](https://github.com/AliSherif1309/SahlPDF) · [Sahl Maps](https://github.com/AliSherif1309/SahlMaps) · [Sahl Tools](https://github.com/AliSherif1309/SahlTools) · [Sahl Sync](https://github.com/AliSherif1309/SahlSync) · [Sahl Kids](https://github.com/AliSherif1309/SahlKids) · [Sahl TV](https://github.com/AliSherif1309/SahlTV-Launcher)

---

## 📄 License

Part of the **Sahl Apps** open-source suite by Aly Sherif. See repository history for licensing details.
