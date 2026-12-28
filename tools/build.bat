@echo off
setlocal
rem ============================================================
rem  Build the patch bundle (.mpp) locally.
rem  Needs: JDK 21, the Android SDK, and GitHub CLI (gh) logged in
rem  with a token that has the read:packages scope (for the Morphe
rem  patcher on GitHub Packages).
rem
rem  Usage:  tools\build.bat [--release]
rem          --release also publishes a GitHub release with the .mpp
rem ============================================================
cd /d "%~dp0.."

rem --- JDK 21 (override by setting JAVA21_HOME before running) ---
if not defined JAVA21_HOME set "JAVA21_HOME=C:\Program Files\Android\Android Studio\jbr"
if not exist "%JAVA21_HOME%\bin\java.exe" (
  echo [ERROR] JDK 21 not found at "%JAVA21_HOME%".
  echo         Set JAVA21_HOME to a JDK 21 ^(e.g. Android Studio's jbr^) and re-run.
  exit /b 1
)
set "JAVA_HOME=%JAVA21_HOME%"

rem --- GitHub Packages credentials from the gh login ---
where gh >nul 2>&1 || (echo [ERROR] GitHub CLI ^(gh^) not found on PATH. & exit /b 1)
for /f "delims=" %%T in ('gh auth token') do set "GITHUB_TOKEN=%%T"
if "%GITHUB_TOKEN%"=="" (echo [ERROR] gh is not logged in ^(gh auth login^). & exit /b 1)
for /f "delims=" %%U in ('gh api user --jq .login') do set "GITHUB_ACTOR=%%U"

echo Using JDK:   %JAVA_HOME%
echo Using actor: %GITHUB_ACTOR%
echo.

call gradlew.bat --no-daemon --console=plain :patches:generatePatchesList || exit /b 1
call gradlew.bat --no-daemon --console=plain buildAndroid || exit /b 1

echo.
for /f "tokens=2 delims== " %%V in ('findstr /b "version" gradle.properties') do set "VER=%%V"
set "MPP=patches\build\libs\patches-%VER%.mpp"
echo Built bundle: %MPP%
echo Load it in Morphe Desktop as a "From file" source, or publish a release for "Remote".

if /i "%~1"=="--release" (
  echo.
  echo Publishing GitHub release v%VER% ...
  gh release create "v%VER%" "%MPP%" --repo mormislaw/cpm-vehicle-ext --title "v%VER%" --notes "AAOS vehicle-data fork build %VER%." || exit /b 1
)
endlocal
