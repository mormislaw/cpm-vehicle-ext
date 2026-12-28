# Google Maps Automotive na Zeekr 9X (fork Zeekr)

Ten fork adaptuje bundle patchy Morphe (zrobiony pod BYD DiLink) do **Zeekr 9X** (ECARX, Android 12L / API 32). Zamiast zastrzeżonego SDK BYD dane pojazdu (prędkość, bieg, bateria EV) czyta przez **standardowy Android Automotive `CarPropertyManager`**.

Patchowana apka instaluje się jako **`app.morphe.android.apps.maps.automotive`** (obok Map z telefonu, jeśli kiedyś je wgrasz), etykieta **„Maps"**.

## Co zmienia ten fork względem oryginału

| Zmiana | Plik | Po co |
|---|---|---|
| Warstwa danych Zeekr (`ZeekrCar`) | `extensions/.../patches/ZeekrCar.java` | Klient `android.car`/`CarPropertyManager` (refleksja), reconnect, odczyty prędkości/biegu/SOC/temp/ładowania |
| Źródło baterii Zeekr | `ZeekrEnergyReader.java` | `implements BydBatterySource`: SOC% = EV_BATTERY_LEVEL/INFO_EV_BATTERY_CAPACITY, odometr, prędkość |
| Źródło biegu Zeekr | `ZeekrGear.java` + fallback w `BydGear.java` | `GEAR_SELECTION` (bitflagi AAOS → stałe BydGear) dla okna pływającego |
| Bramka baterii | `BydBatteryPatch.java` | `isByd() || isZeekr()`; na Zeekrze reader = `ZeekrEnergyReader`, domyślnie włączone |
| Uprawnienia + biblioteka | `AutomotiveMicroGPatch.kt` (`patchManifest`) | deklaruje 5 car-permissions + `uses-library android.car` (required=false) |
| Polski zamiast tajskiego | `AppLanguage.java` | menu języka: System / English / **Polski** |

Wszystkie zmiany są bezpieczne także na BYD: uprawnienia car na head unicie bez usługi car nie zostają nadane, a biblioteka jest `required="false"`.

## Wymagania

- **Oryginalny APK** Google Maps (Android Automotive) **26.11.300005.E**, versionCode `1068917791`, minSdk 32, arm64 — masz go w `ORISOFT\com.google.android.apps.maps_26.11.300005.E-1068917791_minAPI32(arm64-v8a,x86_64)...apk`. Tylko ta wersja się patchuje.
- **Morphe Desktop** 2.2.0+ z **JDK 21** (do nałożenia bundla na APK — GUI, nie da się z automatu).
- **Morphe MicroG 8.0.1** (arm64) na aucie — Maps korzystają z konta Google przez MicroG.
- **Root/adb** na aucie — tylko do jednorazowego nadania uprawnień car (`zeekr/grant-car-permissions.bat`).

## Budowa bundla z tego forka

Dwie drogi:

**A. Morphe Desktop jako „Remote" (najprościej)** — jeśli opublikujesz ten fork na GitHubie, dodaj go w Desktopie jako źródło Remote (URL repo) i wyłącz pozostałe źródła dla Google Maps. Potem jak w oryginalnym README: Expert mode → upuść APK → Patch.

**B. Zbuduj `.mpp` lokalnie, wczytaj „From file"** — wymaga JDK 21, Android SDK i tokena GitHub Packages (`read:packages`) w `~/.gradle/gradle.properties` (`gpr.user`, `gpr.key`) — patrz `docs/build-setup.md`. Następnie:

```powershell
.\gradlew.bat :patches:generatePatchesList
.\gradlew.bat buildAndroid
```

Bundle: `patches/build/libs/patches-<wersja>.mpp`. W Morphe Desktop wczytaj go jako źródło „From file", upuść APK, Patch.

## Wybór patchy pod Zeekra (Expert mode)

Zostaw **generyczne** (działają): sign-in/MicroG, mapa, wyszukiwanie, nawigacja, głos + TTS head unitu, rozmiar ekranu, język, strona kierowcy, dzień/noc, 3D budynki, limity prędkości, Dom/Praca, okno pływające, Send to car, ikona pojazdu, płynna strzałka, utrzymanie pozycji.

**Warstwa danych Zeekr** jedzie z patchem **„BYD battery (EV)"** (na Zeekrze czyta CarPropertyManager) i z **„Floating Maps window"** (bieg z GEAR_SELECTION). Te **zostaw włączone**.

Patche czysto-BYD (BYD GPS interval, BYD motion sensors, BYD navigation volume, HUD/cluster) możesz zostawić — na Zeekrze **same się wyłączą** (brak SDK BYD) — albo odznaczyć, żeby nie dodawać martwego kodu. Nie przeszkadzają tak czy inaczej.

## Instalacja na aucie

1. Zainstaluj **Morphe MicroG 8.0.1**, zaloguj konto Google, włącz Cloud messaging (dla Send to car).
2. Zainstaluj spatchowany APK, uruchom **Maps**, nadaj wszystkie uprawnienia, o które prosi Android.
3. **Nadaj uprawnienia do danych auta** (jednorazowo, z PC przy podłączonym aucie):
   ```
   zeekr\grant-car-permissions.bat
   ```
   Skrypt robi `pm grant` dla CAR_SPEED / CAR_POWERTRAIN / CAR_ENERGY / CAR_ENERGY_PORTS / CAR_EXTERIOR_ENVIRONMENT (wszystkie `dangerous`, więc grant działa z roota) i weryfikuje `granted=true`.
4. Język: Ustawienia Map → **Language → Polski** (albo zostaw „System" — head unit i tak jest pl-PL, więc Maps będą po polsku; APK zawiera `values-pl`).

> Uwaga: jeśli masz wcześniej wgrane inne Morphe Maps (`app.morphe.android.apps.maps`, bez `.automotive`), ta wersja instaluje się **obok** jako osobny pakiet. Starą możesz odinstalować.

## Co działa, a co wymaga testu na aucie (faza 2)

**Dokładne i pewne (standardowe properties, zweryfikowane w VHAL Zeekra):**
- SOC baterii na mapie i prędkość auta (EV_BATTERY_LEVEL + INFO_EV_BATTERY_CAPACITY, PERF_VEHICLE_SPEED).
- Bramka biegu okna pływającego (GEAR_SELECTION: P=4, R=2, N=1, D=8).
- Temperatura zewnętrzna, zasięg, wykrywanie ładowania (port + charge rate).

**Przybliżone do zweryfikowania:**
- **Bateria „na mecie" / postoje do ładowania** używają *fallbackowego* modelu energii Morphe (tabele energetyczne są BYD-specyficzne). SOC startowy jest poprawny, ale prognoza zużycia to model zastępczy, dopóki nie dodamy modelu energii Zeekra (faza 2: zebrać przejazdy i dopasować zużycie kWh/100km).
- **Skalowanie Wh:** `ZeekrEnergyReader` loguje pierwsze 3 surowe odczyty — sprawdź w logach, czy `levelWh`/`capWh` są w Wh (SOC 0–100%). Jeśli OEM poda level jako procent albo w innej skali, skorygujemy wzór.

## Weryfikacja w logach

```
adb shell "logcat -d | grep -E 'MorpheZeekrCar|MorpheZeekrBattery|MorpheBydBattery'"
```

Szukaj: `ZeekrCar connected`, `Zeekr battery source init: ZeekrCar connected`, `raw levelWh=... capWh=... odoKm=... speedKmh=...`, `BYD battery on (Zeekr CarPropertyManager)`.
