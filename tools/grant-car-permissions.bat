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

rem Car-hardware permissions. On this ROM only CAR_SPEED and CAR_ENERGY are runtime
rem (dangerous) permissions, so pm grant actually toggles those. The other three are
rem install-time permissions: they are auto-granted when the app is installed, so
rem pm grant prints "not a changeable permission type" for them. That is EXPECTED and
rem harmless - they are already granted (the verify step below shows granted=true).
rem stderr is sent to nul so that expected message does not look like a failure.
set PERMS=android.car.permission.CAR_SPEED android.car.permission.CAR_POWERTRAIN android.car.permission.CAR_ENERGY android.car.permission.CAR_ENERGY_PORTS android.car.permission.CAR_EXTERIOR_ENVIRONMENT

for %%P in (%PERMS%) do (
  echo pm grant %%P
  %ADB% shell pm grant %PKG% %%P 2>nul
)

rem "Display over other apps" (SYSTEM_ALERT_WINDOW), needed by the Floating Maps
rem window so it can show over the camera, Home or another app during guidance.
rem It is an appops permission, not a pm-grant one, so set it here.
echo appops set SYSTEM_ALERT_WINDOW allow
%ADB% shell appops set %PKG% SYSTEM_ALERT_WINDOW allow 2>nul

echo.
echo === Verify (every car permission should show granted=true for the driver user) ===
rem Filter on the device (grep), so the result is a few small lines that survive the
rem Windows adb pipe; the driver profile is user 0.
%ADB% shell "dumpsys package %PKG% | grep android.car.permission | grep granted"
echo.
echo Done. Each of the five car permissions should read granted=true above
echo (lines for a second user, e.g. a passenger profile, may read granted=false -
echo that is fine; the driver profile is user 0).
endlocal
