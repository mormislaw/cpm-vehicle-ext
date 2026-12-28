@echo off
setlocal enabledelayedexpansion
rem ============================================================
rem  Zeekr fork: nadaj patchowanym Mapom uprawnienia do danych auta.
rem  Uruchom RAZ po instalacji apki (i ponownie, jesli po aktualizacji
rem  przestanie dzialac bateria/predkosc). Wymaga adb z rootem na aucie.
rem
rem  Uzycie:  grant-car-permissions.bat [serial]
rem           bez argumentu = jedyne podlaczone urzadzenie adb
rem ============================================================
set PKG=app.morphe.android.apps.maps.automotive
set SERIAL=%1
if "%SERIAL%"=="" (set ADB=adb) else (set ADB=adb -s %SERIAL%)

echo Cel: %PKG%
%ADB% shell pm list packages | findstr /i "%PKG%" >nul
if errorlevel 1 (
  echo [BLAD] Pakiet %PKG% nie jest zainstalowany. Najpierw zainstaluj spatchowany APK.
  exit /b 1
)

rem Uprawnienia car-hardware (wszystkie protectionLevel=dangerous -> grantowalne przez pm grant):
set PERMS=android.car.permission.CAR_SPEED android.car.permission.CAR_POWERTRAIN android.car.permission.CAR_ENERGY android.car.permission.CAR_ENERGY_PORTS android.car.permission.CAR_EXTERIOR_ENVIRONMENT

for %%P in (%PERMS%) do (
  echo pm grant %%P
  %ADB% shell pm grant %PKG% %%P
)

echo.
echo === Weryfikacja (szukaj "granted=true" przy car.permission) ===
%ADB% shell dumpsys package %PKG% | findstr /i "car.permission"
echo.
echo Gotowe. Jesli widzisz "not a changeable permission type", to znaczy, ze ROM
echo oznaczyl dane uprawnienie jako signature/privileged - zglos, wtedy potrzebna
echo jest sciezka priv-app (opisana w docs/zeekr-install.md).
endlocal
