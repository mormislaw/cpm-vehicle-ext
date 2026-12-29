@echo off
REM Build the "Maps Voice" companion shim (package com.google.android.googlequicksearchbox).
REM Needs the Android SDK (build-tools + a platform jar) and a debug keystore.
REM Override the versions/paths below with environment variables if yours differ.

setlocal
if "%ANDROID_HOME%"=="" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if "%BUILD_TOOLS%"=="" set "BUILD_TOOLS=37.0.0"
if "%PLATFORM%"=="" set "PLATFORM=android-32"
if "%KEYSTORE%"=="" set "KEYSTORE=%USERPROFILE%\.android\debug.keystore"

set "BT=%ANDROID_HOME%\build-tools\%BUILD_TOOLS%"
set "AJAR=%ANDROID_HOME%\platforms\%PLATFORM%\android.jar"
set "OUT=%~dp0build"
cd /d "%~dp0"

if exist "%OUT%" rmdir /s /q "%OUT%"
mkdir "%OUT%\classes" "%OUT%\dex"

echo == aapt2 link ==
"%BT%\aapt2.exe" link -o "%OUT%\base.apk" -I "%AJAR%" --manifest AndroidManifest.xml --min-sdk-version 32 --target-sdk-version 32 || goto :fail

echo == javac ==
javac -source 8 -target 8 -classpath "%AJAR%" -d "%OUT%\classes" src\com\google\android\googlequicksearchbox\VoiceShim.java || goto :fail

echo == d8 ==
call "%BT%\d8.bat" --release --min-api 32 --lib "%AJAR%" --output "%OUT%\dex" "%OUT%\classes\com\google\android\googlequicksearchbox\VoiceShim.class" || goto :fail

echo == package ==
copy /y "%OUT%\base.apk" "%OUT%\app-unsigned.apk" >nul
pushd "%OUT%\dex"
jar uf "..\app-unsigned.apk" classes.dex || (popd & goto :fail)
popd
"%BT%\zipalign.exe" -f 4 "%OUT%\app-unsigned.apk" "%OUT%\app-aligned.apk" || goto :fail

echo == sign ==
call "%BT%\apksigner.bat" sign --ks "%KEYSTORE%" --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android --out "%OUT%\mapsvoice.apk" "%OUT%\app-aligned.apk" || goto :fail

echo.
echo Built: %OUT%\mapsvoice.apk
echo Install: adb install -r -g "%OUT%\mapsvoice.apk"
goto :eof

:fail
echo BUILD FAILED
exit /b 1
