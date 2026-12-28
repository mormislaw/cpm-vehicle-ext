@echo off
setlocal enabledelayedexpansion
rem ============================================================
rem  Grant the patched Maps the standard car-data permissions.
rem  Run ONCE after installing the app (and again if an update ever
rem  stops the battery/speed from working). Requires adb with root.
rem
rem  Usage:  grant-car-permissions.bat [serial]
rem          no argument = the only connected adb device
rem ============================================================
set PKG=app.morphe.android.apps.maps.automotive
set SERIAL=%1
if "%SERIAL%"=="" (set ADB=adb) else (set ADB=adb -s %SERIAL%)

echo Target: %PKG%
rem Detect via "pm path": it prints "package:<apk>" if installed, nothing if not.
rem (Do NOT use "pm list packages | findstr": on Windows adb often drops the large
rem  package-list output through the pipe, so findstr finds nothing and this would
rem  wrongly report the app as missing even when it is installed.)
%ADB% shell pm path %PKG% 2>nul | findstr /i "package:" >nul
if errorlevel 1 (
  echo [ERROR] Package %PKG% is not installed. Install the patched APK first.
  exit /b 1
)

rem Car-hardware permissions (all protectionLevel=dangerous -> grantable with pm grant):
set PERMS=android.car.permission.CAR_SPEED android.car.permission.CAR_POWERTRAIN android.car.permission.CAR_ENERGY android.car.permission.CAR_ENERGY_PORTS android.car.permission.CAR_EXTERIOR_ENVIRONMENT

for %%P in (%PERMS%) do (
  echo pm grant %%P
  %ADB% shell pm grant %PKG% %%P
)

echo.
echo === Verify (look for "granted=true" next to car.permission) ===
%ADB% shell dumpsys package %PKG% | findstr /i "car.permission"
echo.
echo Done. If you see "not a changeable permission type", the ROM marks that
echo permission as signature/privileged - then the priv-app route is needed
echo (see docs/install-aaos.md).
endlocal
