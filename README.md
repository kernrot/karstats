# KarStats (Android Automotive OS)

KarStats is a native Android Automotive OS (AAOS) telemetry, diagnostics, and sensor logging application built with Kotlin, Gradle 9, and Android SDK 36.

## Overview

The app reads live vehicle properties via `android.car` (`CarPropertyManager`), device hardware sensors via `SensorManager`, GPS telemetry via `LocationManager`, and live camera feeds via `Camera2`. All screens share a unified DayNight automotive interface with a 5-tab bottom navigation bar.

## Screens and Features

### 1. Car (Default View)
- **Live Speed**: Top hero cards showing live vehicle speed and GPS speed side by side (`km/h` or `mph`).
- **Live Power and Consumption**: Event-driven instantaneous power (`EV_BATTERY_INSTANTANEOUS_CHARGE_RATE` in kW), mode indicator (consumption, recuperation, charging), live power bar, and instantaneous consumption (`kWh/100 km` or `kWh/100 mi`).
- **Battery and Charging**: State of Charge (SoC %), energy content (`kWh`), remaining range, charge port connection status (`EV_CHARGE_PORT_CONNECTED`), and active charging session tracking (gained `kWh`, duration, SoC delta).
- **Current Trip (Live Session)**: Real-time integration of distance, drive time, average speed, average consumption, used energy, and recuperated energy, with a distraction-locked reset button while driving.
- **Vehicle Metadata**: Make, model, model year, ignition state, gear, fuel types, EV connector types, and display distance units.

### 2. Details
- Displays all readable vehicle properties, GPS metrics, and active hardware sensors grouped by category.
- **Update Interval Learning and Frequency Classification**:
  - Retains at least the last 10 updates or at least the last 10 seconds per sensor to compute exact update intervals and draw an inline sparkline graph.
  - Classifies sensors into discrete frequency tiers (`0.01 s`, `0.1 s`, `1 s`, `2 s`, `5 s`, `10 s`, `>10 s`), persists the highest reached classification and fastest observed interval, and periodically probes slower sensors for faster updates.
  - Highlights active sensors with a logarithmic green tint calibrated to the app-internal **`deca-second`** reference sensor (`10 s` = medium green).
  - Exponentially backs off unchanged sensors and automatically disables sensors that do not change within 10 hours.
- **Interactive Controls**:
  - Tap any sensor row to disable or re-enable updates (persisted across restarts).
  - Toggle sorting between **Gruppiert** (grouped by category) and **Schnellste** (fastest updates on top).

### 3. Log
- Select any subset of sensors (grouped into **Aktive Sensoren** and **Inaktive Sensoren** with their frequency tier tags) and choose a recording timespan from **1 min to 30 min**.
- Automatically selects the optimal sampling interval down to **10 ms (`0.01 s` / 100 Hz)** based on saved sensor intervals, using event-driven `CarPropertyEventCallback` caching and buffered CSV writes under `filesDir/logs/`.
- Displays a live multi-series time chart while recording and a combined diagram plus CSV preview when reviewing saved logs.

### 4. Camera
- Enumerates all available Camera2 devices (front, rear, and external/automotive cameras) with live switching, aspect-ratio/rotation handling, and runtime permission management.

### 5. Settings
- **Design**: Switch between **System**, **Hell** (Light), and **Dunkel** (Dark).
- **Content / DPI Scaling**: Adjust UI scaling from `50 %` to `200 %` (with `75 %`, `100 %`, `125 %`, `150 %` presets and live DPI readout).
- **Endpoint URL**: Configure the webhook URL for background telemetry uploads (leave empty to disable).
- **Status and Diagnostics**: Live summary of timestamp, vehicle state, charge, GPS, app version, UUID, plate, and background webhook upload status.

## Technical Stack

- **Module**: `:app` (`de.kernrot.carstats`)
- **Gradle**: `9.4.1`
- **Android Gradle Plugin**: `9.2.1` (built-in Kotlin)
- **Android SDK**: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 28`
- **Automotive Library**: `useLibrary 'android.car'`
- **Java Compatibility**: JDK 17 or higher required for Gradle 9 (bytecode target Java 11)

## Building and Testing

Ensure `ANDROID_HOME` or `local.properties` points to an Android SDK installation with **Android 16 (API 36)** installed, and `JAVA_HOME` points to JDK 17 or higher (for example, Android Studio's bundled JBR).

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

On Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

## Project Structure

- `app/src/main/java/de/kernrot/carstats/MainActivity.kt` — App entry point, 5-tab bottom bar, scaling and theme initialization
- `app/src/main/java/de/kernrot/carstats/AppPreferences.kt` — Persistent preferences (theme, DPI scale, endpoint URL, disabled sensors, fastest intervals, frequency classes)
- `app/src/main/java/de/kernrot/carstats/automotive/` — `CarWrapper`, `SensorWrapper`, `GpsWrapper`
- `app/src/main/java/de/kernrot/carstats/ui/car/` — Car overview, live speed, and trip/charging tracker
- `app/src/main/java/de/kernrot/carstats/ui/stats/` — Background webhook telemetry reporter and diagnostics ViewModel
- `app/src/main/java/de/kernrot/carstats/ui/details/` — Grouped sensor explorer, interval learning, and sparkline view
- `app/src/main/java/de/kernrot/carstats/ui/log/` — High-speed CSV sensor logger and multi-series time chart
- `app/src/main/java/de/kernrot/carstats/ui/camera/` — Camera2 multi-camera live preview
- `app/src/main/java/de/kernrot/carstats/ui/settings/` — Theme, DPI scaling, endpoint URL, and diagnostics status

## Developer

Developed by [kernrot](https://github.com/kernrot).

## License

This project is licensed under the **GNU Affero General Public License v3.0 (AGPL-3.0)**. See [LICENSE.md](LICENSE.md) for the full license text.
