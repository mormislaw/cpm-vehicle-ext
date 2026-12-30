# AAOS vehicle-data fork of the Morphe Google Maps Automotive patches

A fork of the [Morphe Google Maps Automotive patch bundle](https://github.com/fangkampanat/google-maps-automotive-patches) (a ReVanced-style patcher for the Android Automotive build of Google Maps) that adds a **generic Android Automotive (AAOS) vehicle-data layer** alongside the original BYD-specific one.

The upstream bundle reads the car's speed, gear and EV battery from BYD's proprietary `android.hardware.bydauto.*` SDK. This fork adds a path that reads the same signals from the **standard `android.car` / `CarPropertyManager`** framework, so the battery, speed, gear-gated floating window and related features work on any AAOS head unit that exposes the standard vehicle properties — developed and verified on a Zeekr / ECARX head unit (Android 12L).

The patched app installs as `app.morphe.android.apps.maps.automotive`, label **Maps**, next to phone Google Maps.

> Upstream's own README: [docs/UPSTREAM-README.md](docs/UPSTREAM-README.md). Build: [docs/build-setup.md](docs/build-setup.md). Install on an AAOS/Zeekr head unit: [docs/install-aaos.md](docs/install-aaos.md).

## Files this fork adds or changes

| File | Purpose |
|---|---|
| `extensions/.../patches/ZeekrCar.java` | `android.car`/`CarPropertyManager` client (reflection, same pattern as upstream `CarSpeedProbe`): reconnecting Car; reads speed, gear, EV battery level/capacity, range, outside temperature, charge port/rate |
| `extensions/.../patches/ZeekrEnergyReader.java` | `implements BydBatterySource`: SOC % = `EV_BATTERY_LEVEL` / `INFO_EV_BATTERY_CAPACITY`, remaining kWh, odometer, speed; logs first raw reads to confirm Wh/km scaling |
| `extensions/.../patches/ZeekrGear.java` + change in `BydGear.java` | `GEAR_SELECTION` (standard `VehicleGear` bit flags P=4, R=2, N=1, D=8) mapped to the existing gear constants |
| `BydBatteryPatch.java` | activates on `isByd() \|\| isZeekr()`; on AAOS the reader is `ZeekrEnergyReader`, on by default |
| `AutomotiveMicroGPatch.kt` (`patchManifest`) | declares the five car permissions + `uses-library android.car` (`required="false"`) |
| `patches/.../MapsIdentityHeadersPatch.kt` + `MapsIdentityHeaderScanner.kt` | rewrites the `X-Android-Package` / `X-Android-Cert` request headers back to the genuine Google Maps package + cert, so Google's API accepts the app **without a Google sign-in** (ported from the phone `gmaps-patches`) |
| `extensions/.../patches/MapsSignatureSpoof.java` | supplies those genuine header values at runtime |
| `patches/.../MapsVoiceButtonPatch.kt` | repoints Maps' voice component (`gmc.o()`) from the Google "Assistant in the car" app to our `pl.supercars.assistant` / `.VoiceEntryActivity`, so the mic appears and tapping it opens our offline voice assistant |
| `pl.supercars.assistant` (separate app, `Asystent-AI/app/`) | the voice entry Maps' mic launches: offline Vosk (pl-PL) speech recognition → navigation search in Maps, or a car command via `pl.supercars.carhelper` |
| `patches/.../HideAccountButtonPatch.kt` + `extensions/.../MapsUi.java` | hides the Google account avatar in the search bar (and the switcher it opens); the account is chosen in Settings instead |
| `AppLanguage.java` | language chooser offers System / English / **Polish** instead of Thai |

## What each patch does

24 patches, all against Google Maps Android Automotive **26.11.300005.E**. This fork **removed the six BYD-only patches** from upstream v0.3.1 (BYD GPS interval, BYD location flicker fix, BYD motion sensors, BYD navigation volume, Tunnel arrow, HUD and instrument cluster) — they need BYD hardware and do nothing on an AAOS head unit. Legend for the last column:
**✅ generic** — works on AAOS as-is · **🔧 fork** — works through this fork's AAOS vehicle-data layer.

| Patch | What it does | On AAOS / Zeekr |
|---|---|---|
| **Google Maps Automotive for MicroG** | The core patch: runs AAOS Google Maps with Morphe MicroG; app named "Maps"; adds display size, language, driver side and day/night settings, a problem report and safe mode. Also spoofs the genuine Google Maps identity in the request headers, so maps and search load **without a Google sign-in**. | ✅ |
| **Battery icon** | Battery on arrival and at chargers shown as a horizontal battery with the % inside (green/yellow/red). When the car reports it, the map also shows the car's speed and battery in a corner. | 🔧 speed/battery on map via fork; icon ✅ |
| **Vehicle battery (EV)** | Feeds the traction battery into Maps' EV routing (battery on arrival, chargers, charging stops). **On AAOS this is where the fork plugs in** — the battery source is `ZeekrEnergyReader` (CarPropertyManager), on by default. Adds a **Units** Settings row (Auto / kilometres / miles): the Zeekr head unit reports `DISTANCE_DISPLAY_UNITS = MILE` even in a metric region, which made Maps show miles/mph — including Maps' **own speedometer**. The patch remaps the car's unit at the central reader that feeds the whole app, so distances **and the speedometer** follow the choice; Auto ignores the car and follows the region (km/h in Poland), the default. | 🔧 fork (SOC exact; arrival forecast = fallback model; Units row) |
| **Floating Maps window** | A small window (next turn, map, arrival time) during guidance when the camera, another app or Home covers Maps. Opens only in D; comes back 30 s after P/R/N. | 🔧 gear gate via `ZeekrGear`; window ✅ |
| **3D buildings** | Adds Maps' own 3D buildings to the map layers (Google hides them in this app). | ✅ |
| **Speed limits** | Shows the speed-limit sign even without guidance, wherever Google's map data has a limit. | ✅ |
| **Home and Work shortcuts** | Turns the 3rd/4th icons under the search box into Home and Work (route to the place saved in your Google account). | ✅ |
| **Vehicle icon** | A 3D car/SUV/truck on the map instead of the arrow (Google's models; BYD models need the upstream server). | ✅ (Google models) |
| **Navigation speech** | Uses the head unit's text-to-speech voice for directions when Google's online voice has none ready, so you hear street names. | ✅ |
| **Voice search button** | Shows the voice-search mic in the search bar (Google hides it with no "Assistant in the car" app) and repoints it to our `pl.supercars.assistant` app, which listens offline (Polish) and either searches Maps or controls the car. Needs that app installed. | 🔧 assistant app |
| **Send to car** | Phone Maps sends a trip to the head unit through MicroG; navigation can start by itself after 10 s. Adds a Send-to-car Settings row. | ✅ |
| **Google account switch** | Choose which MicroG account Maps uses; also switchable by a signed app or adb broadcast. | ✅ |
| **Hide account button** | Hides the Google account avatar in the search bar and the switcher it opens; change the account in Settings instead. | ✅ |
| **Hide the report launcher icon** | Keeps only one Maps icon on the home screen by hiding the "Report" launcher icon the problem report adds. The report screen stays reachable from the "Report a problem" row in Maps' Settings and from the crash notification. | ✅ |
| **Charging networks and station details** | Turns on network filtering, the networks a station takes and how to find the charger — where Google has the data. | ✅ |
| **Smooth arrow** | Stops the arrow jumping back; it aims at where the car is now, not a late fix. | ✅ |
| **Stuck position fix** | Keeps Maps from starting at the last-parked place when a good GPS fix exists. | ✅ |
| **Tunnel rhythm** | Without GPS (tunnels), places the arrow ~every second instead of every 1.5–2 s. | ✅ |
| **Position priority** | Raises the CPU priority of Maps' position/guidance threads so the arrow doesn't lag. | ✅ |
| **Even map motion** | Renders map frames at even intervals, so the map and floating window move with fewer jerks. | ✅ |
| **Traffic delay and trip bar** | Shows "(+N min)" for traffic and a trip-progress bar; off by default. | ✅ |
| **Search card starts collapsed** | Home-screen search card opens collapsed to the search box; off by default. | ✅ |
| **Zoom buttons** | Hides the +/− buttons and moves the arrival card to the edge for more map. | ✅ |
| **Location in the background** | On Android 10, keeps GPS working while another app covers Maps (with a notification). | ✅ (Android 10 focus; harmless on A12) |

> Removed from this fork (BYD-only, no effect on AAOS): BYD GPS interval, BYD location flicker fix, BYD motion sensors, BYD navigation volume, Tunnel arrow, HUD and instrument cluster.

## Car permissions (pm grant)

The standard car properties this fork reads are guarded by **runtime (`dangerous`) permissions**, so they can be granted from root/adb with `pm grant` — no privileged-app allowlist needed. The patched app only *declares* them (the manifest patch does that); they must be *granted* once after install:

| Permission | Guards | Used for |
|---|---|---|
| `android.car.permission.CAR_SPEED` | `PERF_VEHICLE_SPEED` | speed on the map |
| `android.car.permission.CAR_POWERTRAIN` | `GEAR_SELECTION`, `CURRENT_GEAR`, `IGNITION_STATE` | floating-window gear rule |
| `android.car.permission.CAR_ENERGY` | `EV_BATTERY_LEVEL`, `INFO_EV_BATTERY_CAPACITY`, `RANGE_REMAINING`, `FUEL_LEVEL` | battery SOC, range |
| `android.car.permission.CAR_ENERGY_PORTS` | `EV_CHARGE_PORT_CONNECTED/OPEN` | charging detection |
| `android.car.permission.CAR_EXTERIOR_ENVIRONMENT` | `ENV_OUTSIDE_TEMPERATURE` | outside temperature |

Helper (runs the grants and verifies the result): [`tools/grant-car-permissions.bat`](tools/grant-car-permissions.bat):

```bat
tools\grant-car-permissions.bat [adb-serial]
```

If a head unit marks any of these `signature|privileged` instead of `dangerous`, `pm grant` prints *"not a changeable permission type"* — that unit needs the priv-app route instead.

## Setup after install

These steps are the AAOS equivalent of upstream's setup (see [docs/UPSTREAM-README.md](docs/UPSTREAM-README.md) for the original BYD instructions). Full head-unit walkthrough: [docs/install-aaos.md](docs/install-aaos.md).

1. **Morphe MicroG** — install [Morphe MicroG 8.0.1](https://github.com/MorpheApp/MicroG-RE/releases/tag/8.0.1) (arm64). Open it; it provides the Google services Maps talks to.
2. **Grant the car permissions** — run [`tools\grant-car-permissions.bat`](tools/grant-car-permissions.bat) once (see the section above) so speed/battery/gear reads work. It also enables **Display over other apps** (`SYSTEM_ALERT_WINDOW`), which the Floating Maps window needs.
3. **Browsing without a Google account** — thanks to the identity-header patch, the map, search and navigation load with **no Google sign-in**. You only need to sign in to MicroG for the account-bound features below.
4. **Voice guidance** — install [Google TTS for MicroG](https://github.com/fangkampanat/google-tts-microg) and download the voices, or the patch falls back to the head unit's own TTS.
5. **Voice search** (optional) — if you keep the *Voice search button* patch, also install the **`pl.supercars.assistant`** app so the mic appears and works. The patch repoints Maps' voice component to it; it listens offline (Vosk, pl-PL) and searches Maps or controls the car. Build and install it (`Asystent-AI/app/`):

   ```bat
   Asystent-AI\app\build.bat
   Asystent-AI\app\install.bat
   ```

   `install.bat` also seeds the Vosk pl-PL model (shared with EVA-PL). The older "Maps Voice" companion (which carried the Google package name) is superseded by this repoint and no longer needed.

6. **One Maps icon** — with the *Hide the report launcher icon* patch, only the "Maps" icon is on the home screen. The problem report is still there, in Maps' **Settings → Report a problem** (and the crash notification opens it after a crash). Turn the patch off if you want the separate "Report" launcher icon back.

**Account-bound features** (need a Google account signed in to Morphe MicroG — Maps uses the same one):

- **Send to car** — in Morphe MicroG, turn **ON** *Cloud messaging* and keep *Device registration* on. Then, on your phone's Google Maps (signed in to the **same** Google account), "Send to car" pushes the trip to the head unit; navigation starts by itself after 10 s (the **Send to car** row in Maps' Settings turns the auto-start off). If the head unit sleeps Maps, keep Maps out of any "disable autostart" list so the push can wake it.
- **Home and Work shortcuts** and **Battery on the phone** (Maps sends this car's SOC/energy model to your account so phone Maps can show it) also use that account.
- **Account switch** — change which MicroG account Maps uses from Maps' Settings (also switchable by a signed app or adb broadcast).

## Build

Same toolchain as upstream (Morphe Desktop 2.2.0+ with JDK 21, or Gradle + the Android SDK; GitHub Packages token with `read:packages` — see [docs/build-setup.md](docs/build-setup.md)):

```powershell
.\gradlew.bat :patches:generatePatchesList
.\gradlew.bat buildAndroid
```

Or run [`tools\build.bat`](tools/build.bat), which sets JDK 21 (Android Studio's `jbr`) and the GitHub Packages credentials from your `gh` login for you (`tools\build.bat --release` also publishes the release). Build verified with JDK 21 + a `gh` token that has `read:packages`.

The bundle is `patches/build/libs/patches-<version>.mpp`. Apply it in Morphe Desktop to the original Google Maps (Android Automotive) **26.11.300005.E** (version code `1068917791`, minSdk 32, arm64). Only that exact APK can be patched.

### Getting the bundle into Morphe Desktop

Two ways:

- **From file** — load the `.mpp` you just built directly. No release needed. Simplest.
- **Remote** — Morphe Desktop reads this repo's **GitHub Releases** and downloads the `.mpp` asset. This works only after a release exists; otherwise Desktop shows **"no releases found"**. To publish one (after building the bundle):

  ```bash
  gh release create v0.3.1 patches/build/libs/patches-0.3.1.mpp --repo mormislaw/cpm-vehicle-ext --title v0.3.1 --notes "AAOS vehicle-data fork"
  ```

  The release tag must match the `.mpp` name/version in `patches-bundle.json` (`download_url`).

## What works, and what still needs on-car tuning

**Exact (standard properties):** battery SOC and vehicle speed on the map; floating-window gear gate; outside temperature; range; charge detection.

**Approximate (phase 2):** battery-on-arrival and charging-stop planning still use the upstream *fallback* energy model (the energy tables are BYD-specific). The starting SOC is correct; the consumption forecast is a stand-in until an AAOS energy model is added. `ZeekrEnergyReader` logs the first raw reads (`levelWh`, `capWh`, `odoKm`) so the Wh/km scaling can be confirmed:

```
adb shell "logcat -d | grep -E 'MorpheZeekrCar|MorpheZeekrBattery|MorpheBydBattery'"
```

## Credits and license

Upstream project and all original code: [fangkampanat/google-maps-automotive-patches](https://github.com/fangkampanat/google-maps-automotive-patches). This fork keeps the upstream `LICENSE` and `NOTICE`. "Google Maps" is a trademark of Google LLC; this is an independent, unofficial modification.
