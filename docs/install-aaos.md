# Installing on an AAOS head unit (developed on Zeekr 9X)

This fork adapts the Morphe Google Maps Automotive bundle (built for BYD DiLink) to a generic **Android Automotive (AAOS)** head unit — developed and verified on a **Zeekr 9X** (ECARX, Android 12L / API 32). Instead of BYD's proprietary SDK, the vehicle data (speed, gear, EV battery) is read through the standard Android Automotive `CarPropertyManager`.

The patched app installs as **`app.morphe.android.apps.maps.automotive`** (next to phone Google Maps, if you ever install that), label **Maps**.

## What this fork changes vs. upstream

| Change | File | Why |
|---|---|---|
| AAOS vehicle-data layer (`ZeekrCar`) | `extensions/.../patches/ZeekrCar.java` | `android.car`/`CarPropertyManager` client (reflection), reconnect, reads for speed/gear/SOC/temperature/charging |
| AAOS battery source | `ZeekrEnergyReader.java` | `implements BydBatterySource`: SOC % = EV_BATTERY_LEVEL/INFO_EV_BATTERY_CAPACITY, odometer, speed |
| AAOS gear source | `ZeekrGear.java` + fallback in `BydGear.java` | `GEAR_SELECTION` (standard VehicleGear bit flags → existing gear constants) for the floating window |
| Battery gate | `BydBatteryPatch.java` | `isByd() \|\| isZeekr()`; on AAOS the reader is `ZeekrEnergyReader`, on by default |
| Permissions + library | `AutomotiveMicroGPatch.kt` (`patchManifest`) | declares the five car permissions + `uses-library android.car` (required=false) |
| App language | `AppLanguage.java` | language chooser offers System / English / **Polish** instead of Thai |

All changes are safe on a BYD head unit too: a unit without the car service never gets the car permissions granted, and the library is `required="false"`.

## Requirements

- The original **Google Maps (Android Automotive) 26.11.300005.E** APK, version code `1068917791`, minSdk 32, arm64. Only this exact build is patchable.
- **Morphe Desktop** 2.2.0+ with **JDK 21** (to apply the bundle to the APK — a GUI).
- **Morphe MicroG 8.0.1** (arm64) on the head unit — Maps uses a Google account through MicroG.
- **Root/adb** on the head unit — only for the one-time car-permission grant (`tools/grant-car-permissions.bat`).

## Build the bundle

Two ways:

**A. Morphe Desktop as a "Remote" source (simplest)** — add this repository as a Remote source in Morphe Desktop and turn off the other sources for Google Maps, then (as in the upstream README): Expert mode → drop the APK → Patch.

**B. Build the `.mpp` locally, load it "From file"** — needs JDK 21, the Android SDK and a GitHub Packages token (`read:packages`) in `~/.gradle/gradle.properties` (`gpr.user`, `gpr.key`); see [build-setup.md](build-setup.md). Then:

```powershell
.\gradlew.bat :patches:generatePatchesList
.\gradlew.bat buildAndroid
```

Bundle: `patches/build/libs/patches-<version>.mpp`. Load it in Morphe Desktop as a "From file" source, drop the APK, Patch.

## Patch selection (Expert mode)

Keep the **generic** patches (they work): sign-in/MicroG, map, search, navigation, voice + head-unit TTS, display size, language, driver side, day/night, 3D buildings, speed limits, Home/Work, floating window, Send to car, vehicle icon, smooth arrow, location keeper.

The **AAOS vehicle-data layer** rides along with **"Vehicle battery (EV)"** (on AAOS it reads `CarPropertyManager`) and with **"Floating Maps window"** (gear from `GEAR_SELECTION`). **Keep these enabled.**

The six BYD-only patches (BYD GPS interval, BYD location flicker fix, BYD motion sensors, BYD navigation volume, Tunnel arrow, HUD/cluster) have been **removed from this fork** — they need BYD hardware and do nothing on an AAOS head unit, so they no longer appear in the patch list.

## Install on the head unit

1. Install **Morphe MicroG 8.0.1**, sign in to a Google account, enable Cloud messaging (for Send to car).
2. Install the patched APK, open **Maps**, grant every Android permission it asks for.
3. **Grant the car-data permissions** (once, from a PC with the unit connected):
   ```
   tools\grant-car-permissions.bat
   ```
   It runs `pm grant` for CAR_SPEED / CAR_POWERTRAIN / CAR_ENERGY / CAR_ENERGY_PORTS / CAR_EXTERIOR_ENVIRONMENT (all `dangerous`, so the grant works from root) and verifies `granted=true`.
4. Language: Maps Settings → **Language → Polish** (or leave "System" — if the head unit locale is Polish, Maps are Polish already; the APK ships `values-pl`).

> If an older Morphe Maps (`app.morphe.android.apps.maps`, without `.automotive`) is already installed, this build installs **alongside** it as a separate package. You can uninstall the old one.

## What works, and what needs on-car tuning (phase 2)

**Exact and reliable (standard properties, verified in the Zeekr VHAL):**
- Battery SOC on the map and vehicle speed (EV_BATTERY_LEVEL + INFO_EV_BATTERY_CAPACITY, PERF_VEHICLE_SPEED).
- Floating-window gear gate (GEAR_SELECTION: P=4, R=2, N=1, D=8).
- Outside temperature, range, charge detection (port + charge rate).

**Approximate, to verify on the car:**
- **Battery-on-arrival / charging-stop planning** use the *fallback* Morphe energy model (the energy tables are BYD-specific). The starting SOC is correct, but the consumption forecast is a stand-in until an AAOS energy model is added (phase 2: collect trips, fit kWh/100 km).
- **Wh scaling:** `ZeekrEnergyReader` logs the first 3 raw reads — check the logs that `levelWh`/`capWh` are in Wh (SOC 0–100 %). If an OEM reports the level as a percent or on another scale, the formula needs adjusting.

## Verify from logs

```
adb shell "logcat -d | grep -E 'MorpheZeekrCar|MorpheZeekrBattery|MorpheBydBattery'"
```

Look for: `ZeekrCar connected`, `Zeekr battery source init: ZeekrCar connected`, `raw levelWh=... capWh=... odoKm=... speedKmh=...`, `BYD battery on (Zeekr CarPropertyManager)`.
