@echo off
setlocal EnableExtensions

set "PROJECT_DIR=%~dp0"
set "GRADLE_CMD=C:\Gradle\gradle-8.14.3\bin\gradle.bat"

call :find_java_21
if errorlevel 1 (
    call :download_java_21
    if errorlevel 1 (
        echo.
        echo [ERROR] Java 21 could not be downloaded.
        echo Check your internet connection and try again.
        pause
        exit /b 1
    )
)

if not exist "%GRADLE_CMD%" (
    echo [ERROR] Gradle 8.14.3 was not found:
    echo %GRADLE_CMD%
    pause
    exit /b 1
)

if not exist "%PROJECT_DIR%build\classes\java\main" (
    echo [ERROR] Compiled client classes were not found.
    echo Run build_client.bat first.
    pause
    exit /b 1
)

for %%J in ("%JAVA_EXE%") do set "JAVA_BIN=%%~dpJ"
for %%H in ("%JAVA_BIN%..") do set "JAVA_HOME=%%~fH"
set "PATH=%JAVA_HOME%\bin;%PATH%"
cd /d "%PROJECT_DIR%"

echo Using Java: %JAVA_EXE%
echo Starting the already built Minecraft client...
call "%GRADLE_CMD%" runClient --console=plain -x compileJava -x processResources -x classes
if errorlevel 1 (
    echo.
    echo [ERROR] Minecraft client failed to start.
    pause
    exit /b 1
)

exit /b 0

:find_java_21
set "JAVA_EXE="

call :try_java "%PROJECT_DIR%.java\jdk-21\bin\java.exe"
if not errorlevel 1 exit /b 0

if defined JAVA_HOME (
    call :try_java "%JAVA_HOME%\bin\java.exe"
    if not errorlevel 1 exit /b 0
)

for /d %%D in ("%ProgramFiles%\Java\jdk-21*") do (
    call :try_java "%%~fD\bin\java.exe"
    if not errorlevel 1 exit /b 0
)

for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-21*") do (
    call :try_java "%%~fD\bin\java.exe"
    if not errorlevel 1 exit /b 0
)

for /d %%D in ("%ProgramFiles%\Microsoft\jdk-21*") do (
    call :try_java "%%~fD\bin\java.exe"
    if not errorlevel 1 exit /b 0
)

rem PATH may contain Oracle's javapath proxy, so only use it after real JDK homes.
for /f "delims=" %%J in ('where.exe java 2^>nul') do (
    call :try_java "%%J"
    if not errorlevel 1 exit /b 0
)

exit /b 1

:try_java
set "JAVA_CANDIDATE=%~1"
if not exist "%JAVA_CANDIDATE%" exit /b 1
"%JAVA_CANDIDATE%" -XshowSettings:properties -version 2>&1 | "%SystemRoot%\System32\findstr.exe" /C:"java.version = 21" >nul
if errorlevel 1 exit /b 1
set "JAVA_EXE=%JAVA_CANDIDATE%"
exit /b 0

:download_java_21
set "JAVA_ARCH=x64"
if /I "%PROCESSOR_ARCHITECTURE%"=="ARM64" set "JAVA_ARCH=aarch64"
set "JAVA_CACHE=%PROJECT_DIR%.java"
set "JAVA_LOCAL_HOME=%PROJECT_DIR%.java\jdk-21"
set "JAVA_URL=https://api.adoptium.net/v3/binary/latest/21/ga/windows/%JAVA_ARCH%/jdk/hotspot/normal/eclipse"

echo Java 21 was not found.
echo Downloading Eclipse Temurin Java 21 for %JAVA_ARCH%...
powershell.exe -NoProfile -ExecutionPolicy Bypass -Command ^
    "$ErrorActionPreference = 'Stop';" ^
    "$cache = [IO.Path]::GetFullPath('%JAVA_CACHE%');" ^
    "$target = [IO.Path]::GetFullPath('%JAVA_LOCAL_HOME%');" ^
    "$zip = Join-Path $cache 'jdk21.zip';" ^
    "$extract = Join-Path $cache 'extract';" ^
    "New-Item -ItemType Directory -Force -Path $cache | Out-Null;" ^
    "if (Test-Path -LiteralPath $extract) { Remove-Item -LiteralPath $extract -Recurse -Force };" ^
    "Invoke-WebRequest -Uri '%JAVA_URL%' -OutFile $zip -UseBasicParsing;" ^
    "Expand-Archive -LiteralPath $zip -DestinationPath $extract -Force;" ^
    "$java = Get-ChildItem -LiteralPath $extract -Recurse -File -Filter java.exe | Where-Object { $_.Directory.Name -eq 'bin' } | Select-Object -First 1;" ^
    "if (-not $java) { throw 'java.exe was not found in the downloaded archive' };" ^
    "$home = $java.Directory.Parent.FullName;" ^
    "if (Test-Path -LiteralPath $target) { Remove-Item -LiteralPath $target -Recurse -Force };" ^
    "Move-Item -LiteralPath $home -Destination $target;" ^
    "Remove-Item -LiteralPath $extract -Recurse -Force;" ^
    "Remove-Item -LiteralPath $zip -Force;"
if errorlevel 1 exit /b 1

call :try_java "%JAVA_LOCAL_HOME%\bin\java.exe"
exit /b %errorlevel%
