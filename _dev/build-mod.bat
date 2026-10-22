@echo off
setlocal

cd /d "%~dp0"

if defined JAVA_HOME set "PROJECT_JAVA_HOME=%JAVA_HOME%"
if not defined PROJECT_JAVA_HOME set "PROJECT_JAVA_HOME=%ProgramFiles%\Java\jdk-17"
if not exist "%PROJECT_JAVA_HOME%\bin\java.exe" (
    echo Java 17 не найден:
    echo %PROJECT_JAVA_HOME%\bin\java.exe
    pause
    exit /b 1
)

set "JAVA_HOME=%PROJECT_JAVA_HOME%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

echo Проверка Project Y и Prism Launcher instance...
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\verify-project.ps1"
if errorlevel 1 (
    echo.
    echo Проверка окружения не пройдена. Сборка остановлена.
    pause
    exit /b 1
)

for /f "usebackq delims=" %%I in (`powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\read-instance-path.ps1"`) do set "PRISM_INSTANCE=%%I"
if not defined PRISM_INSTANCE (
    echo Не удалось определить путь к Prism instance из .project\project.json.
    pause
    exit /b 1
)

rem A running client keeps the mod JAR open. Replacing that file breaks class and
rem resource lookups in the live session (NoClassDefFoundError, "Missing bundled
rem ... resource") and crashes the world server on exit. Building is safe, so only
rem the instance update is blocked; use _dev\gradlew.bat build when the game stays open.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\deploy-mod.ps1" -InstancePath "%PRISM_INSTANCE%" -CheckOnly
if errorlevel 1 (
    echo.
    echo Обновление instance отменено: игра Project Y запущена.
    echo Закройте игру и повторите _dev\build-mod.bat.
    echo Только компиляция без копирования: _dev\gradlew.bat build
    pause
    exit /b 1
)

call "%~dp0gradlew.bat" build --no-daemon
if errorlevel 1 (
    echo.
    echo Сборка мода завершилась с ошибкой.
    pause
    exit /b 1
)

rem Original MP4 playback uses the local FFmpeg decoder and an unchanged video cache.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\install-menu-video-runtime.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo Не удалось подготовить видео главного меню.
    pause
    exit /b 1
)

rem Retire old lighting addons and restore the native flashlight key after a successful build.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\configure-weapon-flashlight.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo Не удалось подготовить собственный оружейный фонарь Project Y.
    pause
    exit /b 1
)

set "PRISM_MODS=%PRISM_INSTANCE%\minecraft\mods"
if not exist "%PRISM_MODS%" mkdir "%PRISM_MODS%"
set "PRISM_CONFIG=%PRISM_INSTANCE%\minecraft\config"
if not exist "%PRISM_CONFIG%" mkdir "%PRISM_CONFIG%"
set "PRISM_RESOURCEPACKS=%PRISM_INSTANCE%\minecraft\resourcepacks"
if not exist "%PRISM_RESOURCEPACKS%" mkdir "%PRISM_RESOURCEPACKS%"
set "PRISM_TACZ=%PRISM_INSTANCE%\minecraft\tacz"
if not exist "%PRISM_TACZ%" mkdir "%PRISM_TACZ%"

rem Sync the portable atmosphere preset without changing shader selection or volume sliders.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\configure-atmosphere.ps1" -InstancePath "%PRISM_INSTANCE%" -SyncOnly
if errorlevel 1 (
    echo Не удалось скопировать настройки атмосферы.
    pause
    exit /b 1
)

rem Rebuild and copy the local lightweight shader without changing shader selection.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\install-zone-lite.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo Не удалось собрать или скопировать Project Y Zone Lite.
    pause
    exit /b 1
)

rem Guarded copy: refuses to replace a JAR that a running client still holds, then
rem verifies the deployed file against the built one by SHA-256.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\deploy-mod.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo.
    echo Мод собран, но не скопирован в Prism instance.
    echo Закройте игру и повторите _dev\build-mod.bat.
    pause
    exit /b 1
)
for %%F in ("%~dp0modpack\overrides\config\*.json") do copy /Y "%%~fF" "%PRISM_CONFIG%\" >nul
for %%F in ("%~dp0modpack\overrides\config\*.toml") do copy /Y "%%~fF" "%PRISM_CONFIG%\" >nul
for %%F in ("%~dp0modpack\overrides\resourcepacks\*.zip") do copy /Y "%%~fF" "%PRISM_RESOURCEPACKS%\" >nul
for %%F in ("%~dp0modpack\overrides\tacz\*.zip") do copy /Y "%%~fF" "%PRISM_TACZ%\" >nul

rem Hide the JourneyMap minimap; only status effects remain in the top-right HUD.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\configure-field-hud.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo Не удалось отключить миникарту JourneyMap.
    pause
    exit /b 1
)

rem Forge early window renders before mod coremods load, so it cannot be
rem retextured from the mod: force its built-in dark scheme instead.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\ensure-dark-early-window.ps1" -InstancePath "%PRISM_INSTANCE%"
if errorlevel 1 (
    echo.
    echo Не удалось переключить раннее окно Forge на темную схему, игра запустится с обычной.
)

rem Project Y early-loading agent: cinematic backdrop and smooth live text,
rem amber progress and actual Forge stage labels. Tolerates a running Prism
rem Launcher: the game then simply starts with the stock Forge window.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\ensure-early-agent.ps1" -InstancePath "%PRISM_INSTANCE%" -AgentJar "%~dp0build\early-agent\project-y-early-agent.jar"
if errorlevel 1 (
    echo.
    echo Ранний загрузчик Project Y не установлен ^(возможно, открыт Prism^), игра запустится со стандартным окном Forge.
)

echo.
echo Мод собран и скопирован в Prism Launcher.
echo Для запуска игры используйте ярлык «Project Y - TaCZ» в корне проекта.
pause
