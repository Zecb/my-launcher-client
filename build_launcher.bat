@echo off
setlocal EnableExtensions

set "PROJECT_DIR=%~dp0"
set "LAUNCHER_PROJECT=%PROJECT_DIR%launcher\VurstLauncher.csproj"
set "PUBLISH_DIR=%PROJECT_DIR%launcher\publish"

if not exist "%LAUNCHER_PROJECT%" (
    echo [ERROR] Launcher project was not found:
    echo %LAUNCHER_PROJECT%
    pause
    exit /b 1
)

echo Building Vurst Visual Launcher...
dotnet publish "%LAUNCHER_PROJECT%" -c Release -r win-x64 --self-contained false -p:PublishSingleFile=true -p:PublishReadyToRun=false -o "%PUBLISH_DIR%"
if errorlevel 1 (
    echo.
    echo [ERROR] Launcher build failed.
    pause
    exit /b 1
)

copy /y "%PUBLISH_DIR%\VurstLauncher.exe" "%PROJECT_DIR%VurstLauncher.exe" >nul
if errorlevel 1 (
    echo [ERROR] The launcher could not be copied to the client folder.
    pause
    exit /b 1
)

echo.
echo [OK] Launcher is ready:
echo %PROJECT_DIR%VurstLauncher.exe
pause
exit /b 0
