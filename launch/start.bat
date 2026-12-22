@echo off
setlocal
cd /d "%~dp0" || exit /b 1
where java >nul 2>&1 || (echo Java 25 is required. & exit /b 1)
set "JAVA_MAJOR="
for /f "usebackq delims=" %%V in (`powershell.exe -NoProfile -NonInteractive -Command "$v=(cmd /c 'java -version 2>&1' | Out-String); if ($v -match 'version \"(\d+)') { [int]$matches[1] }"`) do set "JAVA_MAJOR=%%V"
if not defined JAVA_MAJOR (echo Could not detect Java version. Java 25 or newer is required. & exit /b 1)
if %JAVA_MAJOR% LSS 25 (echo [IkarisMC] Java 25 or newer is required ^(found: %JAVA_MAJOR%^). & exit /b 1)
set "RAM="
set "HEAP_MB="
for /f "usebackq tokens=1,2 delims= " %%H in (`powershell.exe -NoProfile -NonInteractive -Command "$ErrorActionPreference='Stop'; if ($env:IKARIS_RAM) { if ($env:IKARIS_RAM -match '^([1-9][0-9]{0,6})([MmGg])$') { $n=[int]$matches[1]; $mb=if($matches[2] -match '[Gg]'){$n*1024}else{$n}; Write-Output ($env:IKARIS_RAM+' '+$mb) }; exit }; $m=[math]::Floor((Get-CimInstance Win32_OperatingSystem).TotalVisibleMemorySize/1024); if ($m -ge 768) { $mb=[int][math]::Min(16384.0,[math]::Max(512.0,$m-[math]::Max(768.0,[math]::Floor($m/4)))); Write-Output ($mb.ToString()+'M '+$mb) }"`) do (set "RAM=%%H" & set "HEAP_MB=%%I")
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
if "%NUMBER_OF_PROCESSORS%"=="1" (
  set "GC=-XX:+UseSerialGC"
) else (
  set "GC=-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=130 -XX:+UnlockExperimentalVMOptions -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:MaxTenuringThreshold=1"
  if %HEAP_MB% GEQ 12288 (
    set "GC=%GC% -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 -XX:G1HeapRegionSize=16M -XX:G1ReservePercent=15 -XX:InitiatingHeapOccupancyPercent=20"
  ) else (
    set "GC=%GC% -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:InitiatingHeapOccupancyPercent=15"
  )
  if %NUMBER_OF_PROCESSORS% LEQ 2 (
    set "GC=%GC% -XX:ParallelGCThreads=2 -XX:ConcGCThreads=1"
  ) else if %NUMBER_OF_PROCESSORS% LEQ 4 (
    set "GC=%GC% -XX:ParallelGCThreads=3 -XX:ConcGCThreads=1"
  )
  if %HEAP_MB% GEQ 6144 set "GC=%GC% -XX:+AlwaysPreTouch"
)
echo [IkarisMC] Java=%JAVA_MAJOR% CPUs=%NUMBER_OF_PROCESSORS% heap=%RAM% jar=%JAR%
if "%IKARIS_RESTART%"=="1" if exist stop del stop
:start
java "-Xms%RAM%" "-Xmx%RAM%" %GC% -XX:+AutoCreateSharedArchive -XX:SharedArchiveFile=ikaris.jsa -XX:+UseCompactObjectHeaders -XX:+DisableExplicitGC -XX:+PerfDisableSharedMem -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -jar "%JAR%" --nogui
if not "%IKARIS_RESTART%"=="1" exit /b %errorlevel%
if exist stop exit /b 0
echo [IkarisMC] Restarting in 10 seconds. Create a file named stop to cancel.
timeout /t 10 /nobreak >nul || exit /b 1
if exist stop exit /b 0
goto start
