<div align="center">
  <img src="docs/banner.svg" alt="Sahl Weather · سهل للطقس" width="100%"/><br/><br/>
  <a href="https://github.com/AliSherif1309/SahlWeather/releases/latest"><img src="https://img.shields.io/github/v/release/AliSherif1309/SahlWeather?label=Download%20APK&color=0B5D4B&style=for-the-badge" alt="Download APK"/></a>
  <img src="https://img.shields.io/badge/Language-Arabic%20%26%20English-E5BC54?style=for-the-badge" alt="Arabic & English"/>
  <img src="https://img.shields.io/badge/API-Open--Meteo%20Free-073D32?style=for-the-badge" alt="Open-Meteo Free"/>
  <img src="https://img.shields.io/badge/Dependencies-Zero%20Third--Party-1E8A70?style=for-the-badge" alt="Zero Dependencies"/>
</div>

## ✨ Highlights

| Feature | What it gives you |
|---|---|
| 🌤️ **Forecast & Metrics** | Current temperature, feels-like, humidity, wind speed & compass direction, UV index, visibility, sunrise/sunset, 24-hour hourly strip, and 7-day forecast with custom min/max range bars. |
| 🌬️ **Dust & Air Quality** | Dedicated Open-Meteo Air Quality card showing `PM10`, `PM2.5`, airborne `Dust` (`µg/m³`), and European/US AQI badges with Gulf dust advisories. |
| 📍 **Multi-City & Smart GPS** | Optional `ACCESS_COARSE_LOCATION` auto-detection with a 25 km city-name cache guard (never overwrites a valid city name with raw coordinates), EN/AR Open-Meteo Geocoding search, swipe between cities, and offline forecast caching. |
| ⚙️ **Units & Home Widget** | °C / °F, km/h / m/s, numeral style (`١٢٣` / `123`) toggle, light/dark themes, and a dark-emerald & gold Home Screen Widget. |
| 🌙 **Emerald & Gold Theme** | 100% pure platform Android Views (`HttpURLConnection` + `org.json`, zero third-party runtime dependencies), full Arabic RTL, bundled offline **Thmanyah Sans**, and crisp custom vector icons. |

## 📲 Install in Seconds

1. Tap **Download APK** above.
2. Open the downloaded `.apk` file on your Android phone to install.
3. Verify the APK SHA-256 checksum against `SHA256SUMS.txt` attached to every release.

## 🛠️ Build & Test

Requires JDK 17 and Android SDK 35:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
python3 tools/prepare_thmanyah.py --check-apk app/build/outputs/apk/debug/app-debug.apk
```

🌿 The Sahl Apps Family · عائلة تطبيقات سهل
