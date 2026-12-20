@echo off
setlocal
cd /d "%~dp0" || exit /b 1
where java >nul 2>&1 || (echo Java 25 is required. & exit /b 1)
set "RAM="
for /f "usebackq delims=" %%H in (`powershell.exe -NoProfile -NonInteractive -Command "$ErrorActionPreference='Stop'; if ($env:IKARIS_RAM) { if ($env:IKARIS_RAM -match '^[1-9][0-9]{0,6}[MG]$') { $env:IKARIS_RAM }; exit }; $m=[math]::Floor((Get-CimInstance Win32_OperatingSystem).TotalVisibleMemorySize/1024); if ($m -ge 768) { $size=[math]::Min(16384.0,[math]::Max(512.0,$m-[math]::Max(768.0,[math]::Floor($m/4)))); $size.ToString()+'M' }"`) do set "RAM=%%H"
if not defined RAM (
  echo Check available memory or set IKARIS_RAM to a whole size like 1536M or 3G.
  exit /b 2
)
set "JAR=ikaris-server.jar"
if not exist "%JAR%" set "JAR=..\dist\ikaris-server.jar"
if defined IKARIS_JAR set "JAR=%IKARIS_JAR%"
if not exist "%JAR%" (
  echo Missing server jar: "%JAR%"
  exit /b 1
)
set "GC=-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=130"
if "%NUMBER_OF_PROCESSORS%"=="1" set "GC=-XX:+UseSerialGC"
if "%NUMBER_OF_PROCESSORS%"=="2" set "GC=%GC% -XX:ParallelGCThreads=2 -XX:ConcGCThreads=1"
if "%IKARIS_RESTART%"=="1" if exist stop del stop
:start
java "-Xms%RAM%" "-Xmx%RAM%" %GC% -XX:+UseCompactObjectHeaders -XX:+DisableExplicitGC -XX:+PerfDisableSharedMem -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -jar "%JAR%" --nogui
if not "%IKARIS_RESTART%"=="1" exit /b %errorlevel%
if exist stop exit /b 0
echo [IkarisMC] Restarting in 10 seconds. Create a file named stop to cancel.
timeout /t 10 /nobreak >nul || exit /b 1
if exist stop exit /b 0
goto start
