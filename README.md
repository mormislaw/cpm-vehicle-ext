# AAOS vehicle-data fork of the Morphe Google Maps Automotive patches

A fork of the [Morphe Google Maps Automotive patch bundle](https://github.com/fangkampanat/google-maps-automotive-patches) (ReVanced-style patcher for the Android Automotive build of Google Maps) that adds a **generic Android Automotive (AAOS) vehicle-data layer** alongside the original BYD-specific one.

The upstream bundle reads the car's speed, gear and EV battery from BYD's proprietary `android.hardware.bydauto.*` SDK. This fork adds a path that reads the same signals from the **standard `android.car` / `CarPropertyManager`** framework, so the battery-on-map, speed, gear-gated floating window and related features work on any AAOS head unit that exposes the standard vehicle properties (developed and verified against a Zeekr / ECARX head unit on Android 12L).

The patched app installs as `app.morphe.android.apps.maps.automotive`, label **Maps**, next to phone Google Maps.

> The upstream project's own README is preserved at [docs/UPSTREAM-README.md](docs/UPSTREAM-README.md). Full build instructions: [docs/build-setup.md](docs/build-setup.md). Step-by-step install for an AAOS/Zeekr head unit: [docs/install-aaos.md](docs/install-aaos.md).

## What this fork changes

| Change | File | Purpose |
|---|---|---|
| AAOS vehicle-data layer | `extensions/.../patches/ZeekrCar.java` | `android.car`/`CarPropertyManager` client (reflection, same pattern as upstream `CarSpeedProbe`): reconnecting Car, reads for speed, gear, EV battery level/capacity, range, outside temperature, charge port/rate |
| AAOS battery source | `ZeekrEnergyReader.java` | `implements BydBatterySource`: SOC % = `EV_BATTERY_LEVEL` / `INFO_EV_BATTERY_CAPACITY`, remaining kWh, odometer, speed; logs the first few raw reads so the Wh/km scaling can be confirmed on the car |
| AAOS gear source | `ZeekrGear.java` + fallback in `BydGear.java` | `GEAR_SELECTION` (standard `VehicleGear` bit flags P=4, R=2, N=1, D=8) mapped to the existing gear constants, so the floating-window gear rule is unchanged |
| Battery gate | `BydBatteryPatch.java` | activates on `isByd() \|\| isZeekr()`; on an AAOS head unit the reader is `ZeekrEnergyReader` and the feature is on by default |
| Manifest permissions + library | `AutomotiveMicroGPatch.kt` (`patchManifest`) | declares the five car permissions and `uses-library android.car` (`required="false"`) |
| App language | `AppLanguage.java` | language chooser offers **System / English / Polish** instead of Thai |

All changes are safe on a BYD head unit too: a unit without the car service never gets the car permissions granted, and the library is `required="false"`.

## The car permissions (pm grant)

The standard car properties this fork reads are guarded by **runtime (`dangerous`) permissions**, so they can be granted from root/adb with `pm grant` — no privileged-app allowlist needed. The patched app only *declares* them (done by the manifest patch); they must be *granted* once after install:

```bat
pm grant app.morphe.android.apps.maps.automotive android.car.permission.CAR_SPEED
pm grant app.morphe.android.apps.maps.automotive android.car.permission.CAR_POWERTRAIN
pm grant app.morphe.android.apps.maps.automotive android.car.permission.CAR_ENERGY
pm grant app.morphe.android.apps.maps.automotive android.car.permission.CAR_ENERGY_PORTS
pm grant app.morphe.android.apps.maps.automotive android.car.permission.CAR_EXTERIOR_ENVIRONMENT
```

A helper that does this and verifies the result is in [`tools/grant-car-permissions.bat`](tools/grant-car-permissions.bat):

```bat
tools\grant-car-permissions.bat [adb-serial]
```

| Permission | Guards | Used for |
|---|---|---|
| `CAR_SPEED` | `PERF_VEHICLE_SPEED` | speed on the map |
| `CAR_POWERTRAIN` | `GEAR_SELECTION`, `CURRENT_GEAR`, `IGNITION_STATE` | floating-window gear rule |
| `CAR_ENERGY` | `EV_BATTERY_LEVEL`, `INFO_EV_BATTERY_CAPACITY`, `RANGE_REMAINING`, `FUEL_LEVEL` | battery SOC, range |
| `CAR_ENERGY_PORTS` | `EV_CHARGE_PORT_CONNECTED/OPEN` | charging detection |
| `CAR_EXTERIOR_ENVIRONMENT` | `ENV_OUTSIDE_TEMPERATURE` | outside temperature |

If a head unit marks any of these `signature|privileged` instead of `dangerous`, `pm grant` prints *"not a changeable permission type"* — that unit needs the priv-app route instead (see the install guide).

## Build

Same toolchain as upstream (Morphe Desktop 2.2.0+ with JDK 21, or Gradle + the Android SDK; GitHub Packages token with `read:packages` — see [docs/build-setup.md](docs/build-setup.md)):

```powershell
.\gradlew.bat :patches:generatePatchesList
.\gradlew.bat buildAndroid
```

The bundle is `patches/build/libs/patches-<version>.mpp`. Apply it to the original Google Maps (Android Automotive) **26.11.300005.E** (version code `1068917791`, minSdk 32, arm64) in Morphe Desktop. Only that exact APK can be patched.

## What works, and what still needs on-car tuning

**Exact (standard properties):** battery SOC and vehicle speed on the map; floating-window gear gate; outside temperature; range; charge detection.

**Approximate (phase 2):** battery-on-arrival and charging-stop planning still use the upstream *fallback* energy model (the detailed energy tables are BYD-specific). The starting SOC is correct; the consumption forecast is a stand-in until an AAOS energy model is added. `ZeekrEnergyReader` logs the first raw reads (`levelWh`, `capWh`, `odoKm`) so the Wh/km scaling can be confirmed on the car:

```
adb shell "logcat -d | grep -E 'MorpheZeekrCar|MorpheZeekrBattery|MorpheBydBattery'"
```

## Credits and license

Upstream project and all original code: [fangkampanat/google-maps-automotive-patches](https://github.com/fangkampanat/google-maps-automotive-patches). This fork keeps the upstream `LICENSE` and `NOTICE`. "Google Maps" is a trademark of Google LLC; this is an independent, unofficial modification.
