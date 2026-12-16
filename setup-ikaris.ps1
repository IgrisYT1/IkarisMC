param(
    [string]$LeafBranch = "ver/26.3",
    [switch]$CleanUpstream
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$UpstreamDir = Join-Path $Root "leaf-upstream"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

Write-Host "[1/6] Checking Java 25 and Git..."
$javaVer = cmd /c "java -version 2>&1" | Out-String
if ($javaVer -notmatch '25') {
    Write-Warning "Java 25 is required for Leaf 26.3. Current: $javaVer"
}

if ($CleanUpstream -and (Test-Path $UpstreamDir)) {
    Write-Host "[2/6] Removing old leaf-upstream..."
    Remove-Item -Recurse -Force $UpstreamDir
}

if (-not (Test-Path $UpstreamDir)) {
    Write-Host "[2/6] Cloning Winds-Studio/Leaf ($LeafBranch)..."
    git clone --branch $LeafBranch --depth 1 https://github.com/Winds-Studio/Leaf.git $UpstreamDir
    if ($LASTEXITCODE -ne 0) { throw "Failed to clone Leaf!" }
} else {
    Write-Host "[2/6] Using existing leaf-upstream..."
}

Push-Location $UpstreamDir
try {
    Write-Host "[3/6] Applying Leaf patches (first run downloads MC 26.3 assets)..."
    ./gradlew applyAllPatches --stacktrace --no-daemon --no-configuration-cache
    if ($LASTEXITCODE -ne 0) { throw "applyAllPatches failed!" }

    Write-Host "[4/6] Installing IkarisMC sources, API, logo, and hooks..."
    $IkarisSrc = Join-Path $Root "ikaris-server/src/main/java/com/ikaris"
    $TargetSrc = Join-Path $UpstreamDir "leaf-server/src/main/java/com/ikaris"
    if (Test-Path $TargetSrc) { Remove-Item -Recurse -Force $TargetSrc }
    Copy-Item -Recurse -Force $IkarisSrc $TargetSrc

    $IkarisApiSrc = Join-Path $Root "ikaris-api/src/main/java/com/ikaris"
    $TargetApiSrc = Join-Path $UpstreamDir "leaf-api/src/main/java/com/ikaris"
    if (Test-Path $IkarisApiSrc) {
        if (Test-Path $TargetApiSrc) { Remove-Item -Recurse -Force $TargetApiSrc }
        Copy-Item -Recurse -Force $IkarisApiSrc $TargetApiSrc
    }

    $LogoSrc = Join-Path $Root "ikaris-server/src/main/resources/logo.png"
    $ResDir = Join-Path $UpstreamDir "leaf-server/src/main/resources"
    $PaperLogo = Join-Path $UpstreamDir "paper-server/src/main/resources/logo.png"
    if (Test-Path $LogoSrc) {
        New-Item -ItemType Directory -Force -Path $ResDir | Out-Null
        if (Test-Path $PaperLogo) {
            Copy-Item -Force $LogoSrc $PaperLogo
            $DupLogo = Join-Path $ResDir "logo.png"
            if (Test-Path $DupLogo) { Remove-Item -Force $DupLogo }
        } else {
            Copy-Item -Force $LogoSrc (Join-Path $ResDir "logo.png")
        }
        Copy-Item -Force $LogoSrc (Join-Path $ResDir "ikaris-logo.png")
    }
    $FeaturesSrc = Join-Path $Root "ikaris-server/src/main/resources/IkarisMC-Features.md"
    if (Test-Path $FeaturesSrc) {
        New-Item -ItemType Directory -Force -Path $ResDir | Out-Null
        Copy-Item -Force $FeaturesSrc (Join-Path $ResDir "IkarisMC-Features.md")
    }

    $srcRoots = @("leaf-server/src/main/java", "paper-server/src/main/java", "leaf-server/src/minecraft/java") | Where-Object { Test-Path $_ }

    # Enable Leaf's plugin-safe AsyncPathfinding with CALLER_RUNS by default
    Get-ChildItem -Path $srcRoots -Recurse -Filter "AsyncPathfinding.java" | ForEach-Object {
        $ap = [System.IO.File]::ReadAllText($_.FullName)
        $ap = $ap -replace 'public static boolean enabled = false;', 'public static boolean enabled = true;'
        $ap = $ap -replace 'PathfindTaskRejectPolicy\.FLUSH_ALL', 'PathfindTaskRejectPolicy.CALLER_RUNS'
        [System.IO.File]::WriteAllText($_.FullName, $ap, $utf8NoBom)
        Write-Host "  -> Enabled AsyncPathfinding (CALLER_RUNS) by default."
    }

    # CraftServer.java: brand + register IkarisServerHooks
    Get-ChildItem -Path $srcRoots -Recurse -Filter "CraftServer.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        $t = $t -replace 'private final String serverName = "[^"]+";', 'private final String serverName = "IkarisMC";'
        if ($t -notmatch "IkarisServerHooks") {
            $t = $t -replace '(this\.pluginManager\.paperPluginManager\s*=\s*this\.paperPluginManager;)', "`$1`n        com.ikaris.core.IkarisServerHooks.onCraftServerInit(this);"
            if ($t -notmatch 'IkarisServerHooks') {
                $t = $t -replace '(this\.pluginManager\s*=\s*new\s+SimplePluginManager\([^;]+;)', "`$1`n        com.ikaris.core.IkarisServerHooks.onCraftServerInit(this);"
            }
        }
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Patched CraftServer.java ($($_.FullName))"
    }

    # DedicatedServerProperties.java: default spawn-protection to 0
    Get-ChildItem -Path $srcRoots -Recurse -Filter "DedicatedServerProperties.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        $tNew = [regex]::Replace($t, '("spawn-protection"\s*,\s*)16\b', '${1}0')
        if ($tNew -ne $t) {
            [System.IO.File]::WriteAllText($_.FullName, $tNew, $utf8NoBom)
            Write-Host "  -> Patched DedicatedServerProperties.java (spawn-protection default = 0)"
        }
    }

    # DedicatedServer.java: onServerStarted
    Get-ChildItem -Path $srcRoots -Recurse -Filter "DedicatedServer.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisServerHooks\.onServerStarted") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+boolean\s+initServer\s*\([^)]*\)[^{]*\{)', "`$1`n        com.ikaris.core.IkarisBrand.verifyIntegrity();", 1)
        }
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Patched DedicatedServer.java"
    }

    # MinecraftServer.java: onServerTick, onServerShutdown, server mod name
    Get-ChildItem -Path $srcRoots -Recurse -Filter "MinecraftServer.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisServerHooks\.onServerTick") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+void\s+tickServer\s*\([^)]*\)\s*\{)', "`$1`n        com.ikaris.core.IkarisServerHooks.onServerTick();", 1)
        }
        if ($t -notmatch "IkarisServerHooks\.onServerStarted") {
            $t = [regex]::Replace($t, '(this\.server\.getPluginManager\(\)\.callEvent\(new\s+org\.bukkit\.event\.server\.ServerLoadEvent)', "com.ikaris.core.IkarisServerHooks.onServerStarted();`n        `$1", 1)
        }
        if ($t -notmatch "IkarisServerHooks\.onServerShutdown") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+void\s+stopServer\s*\([^)]*\)\s*\{)', "`$1`n        com.ikaris.core.IkarisServerHooks.onServerShutdown();", 1)
        }
        $t = [regex]::Replace($t, '(public\s+String\s+getServerModName\s*\(\s*\)\s*\{[^}]*return\s+)"[^"]+";', "`$1`"IkarisMC`";", 1)
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Patched MinecraftServer.java"
    }

    # Mth.java: fast trig lookup table
    Get-ChildItem -Path $srcRoots -Recurse -Filter "Mth.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisNmsHooks") {
            $tNew = [regex]::Replace($t, '(public\s+static\s+float\s+sin\s*\(\s*(?:final\s+)?double\s+(\w+)\s*\)\s*\{)', "`$1`n        if (com.ikaris.core.config.IkarisConfig.fastMathTrig()) return com.ikaris.core.concurrent.IkarisNmsHooks.fastSin(`$2);", 1)
            $tNew = [regex]::Replace($tNew, '(public\s+static\s+float\s+cos\s*\(\s*(?:final\s+)?double\s+(\w+)\s*\)\s*\{)', "`$1`n        if (com.ikaris.core.config.IkarisConfig.fastMathTrig()) return com.ikaris.core.concurrent.IkarisNmsHooks.fastCos(`$2);", 1)
            $tNew = [regex]::Replace($tNew, '(public\s+static\s+float\s+sin\s*\(\s*(?:final\s+)?float\s+(\w+)\s*\)\s*\{)', "`$1`n        if (com.ikaris.core.config.IkarisConfig.fastMathTrig()) return com.ikaris.core.concurrent.IkarisNmsHooks.fastSin(`$2);", 1)
            $tNew = [regex]::Replace($tNew, '(public\s+static\s+float\s+cos\s*\(\s*(?:final\s+)?float\s+(\w+)\s*\)\s*\{)', "`$1`n        if (com.ikaris.core.config.IkarisConfig.fastMathTrig()) return com.ikaris.core.concurrent.IkarisNmsHooks.fastCos(`$2);", 1)
            if ($tNew -ne $t) {
                [System.IO.File]::WriteAllText($_.FullName, $tNew, $utf8NoBom)
                Write-Host "  -> Patched Mth.java with fast trig."
            }
        }
    }

    # GoalSelector.java: idle goal rate throttling
    Get-ChildItem -Path $srcRoots -Recurse -Filter "GoalSelector.java" | ForEach-Object {
        $g = [System.IO.File]::ReadAllText($_.FullName)
        if ($g -notmatch "goalSelectorRate") {
            $gNew = [regex]::Replace($g, 'this\.newGoalRate\b(?!\s*=)', 'com.ikaris.core.concurrent.IkarisNmsHooks.goalSelectorRate(this.newGoalRate)')
            if ($gNew -ne $g) {
                [System.IO.File]::WriteAllText($_.FullName, $gNew, $utf8NoBom)
                Write-Host "  -> Patched GoalSelector.java with idle goal throttling."
            }
        }
    }

    # MapPalette.java (paper-api): O(1) RGB555 LUT
    $apiRoots = @("paper-api/src/main/java", "leaf-api/src/main/java") | Where-Object { Test-Path $_ }
    if ($apiRoots.Count -gt 0) {
        Get-ChildItem -Path $apiRoots -Recurse -Filter "MapPalette.java" | ForEach-Object {
            $m = [System.IO.File]::ReadAllText($_.FullName)
            if ($m -notmatch "ikarisMapLut") {
                $lutField = 'private static volatile byte[] ikarisMapLut; private static byte ikarisMatchFast(int r, int g, int b) { byte[] lut = ikarisMapLut; if (lut == null) { synchronized (MapPalette.class) { if (ikarisMapLut == null) { byte[] tmp = new byte[32768]; for (int r5=0;r5<32;r5++){int rr=(r5<<3)|(r5>>>2);for(int g5=0;g5<32;g5++){int gg=(g5<<3)|(g5>>>2);for(int b5=0;b5<32;b5++){int bb=(b5<<3)|(b5>>>2);int best=4;double bestD=Double.MAX_VALUE;for(int i=4;i<colors.length;i++){double d=getDistance(new java.awt.Color(rr,gg,bb),colors[i]);if(d<bestD){bestD=d;best=i;}}tmp[(r5<<10)|(g5<<5)|b5]=(byte)(best<128?best:-129+(best-127));}}} ikarisMapLut = tmp; } lut = ikarisMapLut; } } int cr=Math.max(0,Math.min(255,r)); int cg=Math.max(0,Math.min(255,g)); int cb=Math.max(0,Math.min(255,b)); return lut[((cr&0xF8)<<7)|((cg&0xF8)<<2)|(cb>>>3)]; }'
                $mNew = [regex]::Replace($m, '(public\s+static\s+byte\s+matchColor\s*\(\s*int\s+(\w+)\s*,\s*int\s+(\w+)\s*,\s*int\s+(\w+)\s*\)\s*\{)', "`$1`n        if (Boolean.parseBoolean(System.getProperty(`"ikaris.simdMapRendering`", `"true`"))) return ikarisMatchFast(`$2, `$3, `$4);", 1)
                if ($mNew -ne $m) {
                    $mNew = [regex]::Replace($mNew, '(public\s+(?:final\s+)?class\s+MapPalette\s*\{)', "`$1`n    $lutField", 1)
                    [System.IO.File]::WriteAllText($_.FullName, $mNew, $utf8NoBom)
                    Write-Host "  -> Patched MapPalette.java with O(1) RGB555 LUT."
                }
            }
        }
    }

    # MinecraftServerGui.java: IkarisMC dark theme + branding
    Get-ChildItem -Path $srcRoots -Recurse -Filter "MinecraftServerGui.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        $t = $t -replace '"Leaf Minecraft server"', '"Ikaris Minecraft Server"'
        $t = $t -replace '"Purpur Minecraft server"', '"Ikaris Minecraft Server"'
        $t = $t -replace '"Minecraft server"', '"Ikaris Minecraft Server"'
        $t = $t -replace 'https://docs\.papermc\.io/paper/next-steps', 'https://github.com/IgrisYT1/IkarisMC'
        $t = $t -replace 'If you need help setting up your server you can visit:', 'IkarisMC | GitHub:'
        if ($t -notmatch "IkarisGuiTheme") {
            $t = [regex]::Replace($t, '(\w+)\.setVisible\(true\);', "`$1.setVisible(true); com.ikaris.core.gui.IkarisGuiTheme.apply(`$1);", 1)
        }
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Branded MinecraftServerGui.java as IkarisMC."
    }

    # Verify all 4 lifecycle hooks were injected
    $hookFiles = Get-ChildItem -Path $srcRoots -Recurse -Filter "*.java"
    if (-not ($hookFiles | Select-String -SimpleMatch -Pattern "IkarisServerHooks.onCraftServerInit(this)" -Quiet)) { throw "CraftServer hook injection failed!" }
    if (-not ($hookFiles | Select-String -SimpleMatch -Pattern "IkarisServerHooks.onServerStarted()" -Quiet)) { throw "MinecraftServer onServerStarted hook injection failed!" }
    if (-not ($hookFiles | Select-String -SimpleMatch -Pattern "IkarisServerHooks.onServerTick()" -Quiet)) { throw "MinecraftServer onServerTick hook injection failed!" }
    if (-not ($hookFiles | Select-String -SimpleMatch -Pattern "IkarisServerHooks.onServerShutdown()" -Quiet)) { throw "MinecraftServer onServerShutdown hook injection failed!" }

    Write-Host "[5/6] Compiling ikaris-server.jar..."
    ./gradlew createLeafclipJar --no-daemon --no-configuration-cache
    if ($LASTEXITCODE -ne 0) { throw "createLeafclipJar failed!" }

    Write-Host "[6/6] Copying JARs to ..\dist\..."
    New-Item -ItemType Directory -Force -Path "../dist" | Out-Null
    $serverLibDir = Join-Path $UpstreamDir "leaf-server/build/libs"
    $jar = Get-ChildItem -Path $serverLibDir -Filter "*leafclip*.jar" -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch "sources|javadoc" } |
        Sort-Object Length -Descending | Select-Object -First 1
    if (-not $jar) {
        throw "No Leafclip server JAR was produced in $serverLibDir. Check the Gradle output above."
    }
    Copy-Item -Force $jar.FullName "../dist/ikaris-server.jar"

    $apiLibDir = Join-Path $UpstreamDir "leaf-api/build/libs"
    $apiJar = Get-ChildItem -Path $apiLibDir -Filter "*.jar" -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch "sources|javadoc" } |
        Sort-Object Length -Descending | Select-Object -First 1
    if (-not $apiJar) {
        throw "No publishable Leaf API JAR was produced in $apiLibDir."
    }
    Copy-Item -Force $apiJar.FullName "../dist/ikaris-api-1.0.0.jar"

    $serverOutput = Join-Path $Root "dist/ikaris-server.jar"
    $apiOutput = Join-Path $Root "dist/ikaris-api-1.0.0.jar"
    if (-not (Test-Path $serverOutput) -or (Get-Item $serverOutput).Length -le 0) { throw "Server JAR output is missing or empty." }
    if (-not (Test-Path $apiOutput) -or (Get-Item $apiOutput).Length -le 0) { throw "API JAR output is missing or empty." }
    Write-Host "Done! Built ..\dist\ikaris-server.jar and ..\dist\ikaris-api-1.0.0.jar (Leaf 26.3 + IkarisMC)" -ForegroundColor Green
} finally {
    Pop-Location
}
