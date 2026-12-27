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
$javaMajor = if ($javaVer -match 'version "(\d+)') { [int]$matches[1] } else { 0 }
if ($LASTEXITCODE -ne 0 -or $javaMajor -lt 25) {
    throw "Java 25 or newer is required for Leaf 26.3. Current: $javaVer"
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
    $oldName = $env:GIT_COMMITTER_NAME
    $oldEmail = $env:GIT_COMMITTER_EMAIL
    try {
        if (!$oldName) { $env:GIT_COMMITTER_NAME = 'IkarisMC Builder' }
        if (!$oldEmail) { $env:GIT_COMMITTER_EMAIL = 'builder@example.invalid' }
        ./gradlew applyAllPatches --stacktrace --no-daemon --no-configuration-cache
    } finally {
        $env:GIT_COMMITTER_NAME = $oldName
        $env:GIT_COMMITTER_EMAIL = $oldEmail
    }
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

    # Apply any real git .patch files from patches/; warn and fall back to guarded injectors on upstream hunk shifts
    $PatchDir = Join-Path $Root "patches"
    if (Test-Path $PatchDir) {
        Get-ChildItem -Path $PatchDir -Filter "*.patch" | Sort-Object Name | ForEach-Object {
            Write-Host "  -> Applying patch $($_.Name)..."
            git apply --check "$($_.FullName)"
            if ($LASTEXITCODE -eq 0) {
                git apply "$($_.FullName)"
                if ($LASTEXITCODE -ne 0) { throw "Patch apply failed for $($_.Name)" }
            } else {
                Write-Warning "Patch $($_.Name) did not apply cleanly against current Leaf $LeafBranch; falling back to guarded source injector."
            }
        }
    }

    $srcRoots = @("leaf-server/src/main/java", "paper-server/src/main/java", "leaf-server/src/minecraft/java") | Where-Object { Test-Path $_ }

    # AsyncPathfinding.java: enable default resiliently (independent of upstream line numbers/neighboring fields)
    Get-ChildItem -Path $srcRoots -Recurse -Filter "AsyncPathfinding.java" | ForEach-Object {
        $ap = [System.IO.File]::ReadAllText($_.FullName)
        $apNew = [regex]::Replace($ap, '(\bpublic\s+static\s+boolean\s+enabled\s*=\s*)false(\s*;)', '${1}true${2}', 1)
        if ($apNew -ne $ap) {
            [System.IO.File]::WriteAllText($_.FullName, $apNew, $utf8NoBom)
            Write-Host "  -> Patched AsyncPathfinding.java (enabled=true)."
        } elseif ($ap -match '\bpublic\s+static\s+boolean\s+enabled\s*=\s*true\s*;') {
            Write-Host "  -> AsyncPathfinding.java already enabled=true."
        } else {
            Write-Warning "AsyncPathfinding.java format changed; leaving upstream default."
        }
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

    # DedicatedServerProperties.java: default spawn-protection to 0 + IkarisMC default MOTD
    Get-ChildItem -Path $srcRoots -Recurse -Filter "DedicatedServerProperties.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        $tNew = [regex]::Replace($t, '("spawn-protection"\s*,\s*)16\b', '${1}0')
        $tNew = [regex]::Replace($tNew, '("motd"\s*,\s*)"A Minecraft Server"', '${1}com.ikaris.core.IkarisIdentity.DEFAULT_MOTD')
        if ($tNew -ne $t) {
            [System.IO.File]::WriteAllText($_.FullName, $tNew, $utf8NoBom)
            Write-Host "  -> Patched DedicatedServerProperties.java (spawn-protection=0, default MOTD=IkarisMC)"
        }
    }

    # SystemReport.java: add IkarisMC crash diagnostics block
    Get-ChildItem -Path $srcRoots -Recurse -Filter "SystemReport.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisIdentity::crashReportDetails") {
            $tNew = [regex]::Replace($t, '(public\s+SystemReport\s*\(\s*\)\s*\{)', "`$1`n        this.setDetail(`"IkarisMC`", com.ikaris.core.IkarisIdentity::crashReportDetails);", 1)
            if ($tNew -ne $t) {
                [System.IO.File]::WriteAllText($_.FullName, $tNew, $utf8NoBom)
                Write-Host "  -> Patched SystemReport.java with IkarisMC crash diagnostics."
            }
        }
    }

    # DedicatedServer.java: check integrity once during initialization.
    Get-ChildItem -Path $srcRoots -Recurse -Filter "DedicatedServer.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisBrand\.verifyIntegrity") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+boolean\s+initServer\s*\([^)]*\)[^{]*\{)', "`$1`n        com.ikaris.core.IkarisBrand.verifyIntegrity();", 1)
        }
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Patched DedicatedServer.java"
    }

    # MinecraftServer.java: onServerTick, onServerShutdown, server mod name
    Get-ChildItem -Path $srcRoots -Recurse -Filter "MinecraftServer.java" | ForEach-Object {
        $t = [System.IO.File]::ReadAllText($_.FullName)
        if ($t -notmatch "IkarisServerHooks\.onServerTick") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+void\s+tickServer\s*\([^)]*\)[^{]*\{)', "`$1`n        com.ikaris.core.IkarisServerHooks.onServerTick();", 1)
        }
        if ($t -notmatch "IkarisServerHooks\.onServerStarted") {
            $t = [regex]::Replace($t, '(this\.server\.getPluginManager\(\)\.callEvent\(new\s+org\.bukkit\.event\.server\.ServerLoadEvent)', "com.ikaris.core.IkarisServerHooks.onServerStarted();`n        `$1", 1)
        }
        if ($t -notmatch "IkarisServerHooks\.onServerShutdown") {
            $t = [regex]::Replace($t, '((?:public|protected)\s+void\s+stopServer\s*\([^)]*\)[^{]*\{)', "`$1`n        com.ikaris.core.IkarisServerHooks.onServerShutdown();", 1)
        }
        $t = [regex]::Replace($t, '(public\s+String\s+getServerModName\s*\(\s*\)\s*\{[^}]*return\s+)[^;]+;', "`$1com.ikaris.core.IkarisIdentity.f3Brand();", 1)
        [System.IO.File]::WriteAllText($_.FullName, $t, $utf8NoBom)
        Write-Host "  -> Patched MinecraftServer.java"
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

    # ServerLevel.java: fallback tickChunk0 (for patches/0005) + tickNonPassenger0 wrappers
    Get-ChildItem -Path $srcRoots -Recurse -Filter "ServerLevel.java" | ForEach-Object {
        $s = [System.IO.File]::ReadAllText($_.FullName)
        $changed = $false
        if ($s -notmatch "tickChunk0" -and $s -notmatch "IkarisChunkTimings\.active") {
            $cm = [regex]::Match($s, '([ \t]*)(public\s+void\s+tickChunk\s*\(\s*(?:final\s+)?LevelChunk\s+(\w+)\s*,\s*(?:final\s+)?int\s+(\w+)\s*\)\s*\{)')
            if ($cm.Success) {
                $ind = $cm.Groups[1].Value; $sig = $cm.Groups[2].Value; $ch = $cm.Groups[3].Value; $sp = $cm.Groups[4].Value
                $cwrap = "$ind$sig`n$ind    if (!com.ikaris.core.concurrent.IkarisChunkTimings.active()) {`n$ind        this.tickChunk0($ch, $sp);`n$ind        return;`n$ind    }`n$ind    final long ikarisChunkStart = System.nanoTime();`n$ind    try {`n$ind        this.tickChunk0($ch, $sp);`n$ind    } finally {`n$ind        final long ikarisChunkElapsed = System.nanoTime() - ikarisChunkStart;`n$ind        final ChunkPos ikarisChunkPos = $ch.getPos();`n$ind        final String ikarisWorldName = this.getWorld().getName();`n$ind        com.ikaris.core.concurrent.IkarisChunkTimings.recordNanos(ikarisWorldName, ikarisChunkPos.getMinBlockX() >> 4, ikarisChunkPos.getMinBlockZ() >> 4, ikarisChunkElapsed);`n$ind        com.ikaris.core.concurrent.IkarisNmsHooks.onWorldPhaseNanos(ikarisWorldName, com.ikaris.core.concurrent.IkarisEntityTimings.Phase.RANDOM_TICKS, ikarisChunkElapsed);`n$ind    }`n$ind}`n`n$ind" + "private void tickChunk0(final LevelChunk $ch, final int $sp) {"
                $s = $s.Substring(0, $cm.Index) + $cwrap + $s.Substring($cm.Index + $cm.Length)
                $changed = $true
                Write-Host "  -> Patched ServerLevel#tickChunk fallback with IkarisChunkTimings."
            }
        }
        if ($s -notmatch "tickNonPassenger0" -and $s -notmatch "onEntityTypeTickNanos") {
            $m = [regex]::Match($s, '([ \t]*)(public\s+void\s+tickNonPassenger\s*\(\s*(?:final\s+)?Entity\s+(\w+)\s*\)\s*\{)')
            if ($m.Success) {
                $ind = $m.Groups[1].Value; $sig = $m.Groups[2].Value; $ent = $m.Groups[3].Value
                $wrap = "$ind$sig`n$ind    if (!com.ikaris.core.concurrent.IkarisEntityTimings.active()) {`n$ind        this.tickNonPassenger0($ent);`n$ind        return;`n$ind    }`n$ind    final long ikarisEntStart = System.nanoTime();`n$ind    try {`n$ind        this.tickNonPassenger0($ent);`n$ind    } finally {`n$ind        com.ikaris.core.concurrent.IkarisNmsHooks.onEntityTypeTickNanos(this.getWorld().getName(), $ent.getBukkitEntity().getType().name(), System.nanoTime() - ikarisEntStart);`n$ind    }`n$ind}`n`n$ind" + "private void tickNonPassenger0(final Entity $ent) {"
                $s = $s.Substring(0, $m.Index) + $wrap + $s.Substring($m.Index + $m.Length)
                $changed = $true
                Write-Host "  -> Patched ServerLevel#tickNonPassenger with IkarisNmsHooks.onEntityTypeTickNanos."
            }
        }
        if ($changed) {
            [System.IO.File]::WriteAllText($_.FullName, $s, $utf8NoBom)
        }
    }

    # PlayerChunkSender.java: live anti-bufferbloat chunk-batch pacing (zero packet reordering)
    Get-ChildItem -Path $srcRoots -Recurse -Filter "PlayerChunkSender.java" | ForEach-Object {
        $p = [System.IO.File]::ReadAllText($_.FullName)
        if ($p -notmatch "onChunkBatchReceivedByClient0" -and $p -notmatch "IkarisChunkPacer\.paceBatchSize") {
            $m = [regex]::Match($p, '([ \t]*)(public\s+void\s+onChunkBatchReceivedByClient\s*\(\s*(?:final\s+)?float\s+(\w+)\s*\)\s*\{)')
            if ($m.Success) {
                $ind = $m.Groups[1].Value; $sig = $m.Groups[2].Value; $param = $m.Groups[3].Value
                $wrap = "$ind$sig`n$ind    this.onChunkBatchReceivedByClient0(com.ikaris.core.network.IkarisChunkPacer.paceBatchSize($param));`n$ind}`n`n$ind" + "private void onChunkBatchReceivedByClient0(final float $param) {"
                $p = $p.Substring(0, $m.Index) + $wrap + $p.Substring($m.Index + $m.Length)
                [System.IO.File]::WriteAllText($_.FullName, $p, $utf8NoBom)
                Write-Host "  -> Patched PlayerChunkSender#onChunkBatchReceivedByClient with IkarisChunkPacer.paceBatchSize."
            }
        }
    }

    # MapPalette.java (paper-api): O(1) RGB555 LUT
    $apiRoots = @("paper-api/src/main/java", "leaf-api/src/main/java") | Where-Object { Test-Path $_ }
    if ($apiRoots.Count -gt 0) {
        Get-ChildItem -Path $apiRoots -Recurse -Filter "MapPalette.java" | ForEach-Object {
            $m = [System.IO.File]::ReadAllText($_.FullName)
            if ($m -notmatch "ikarisMapLut") {
                $lutField = 'private static volatile byte[] ikarisMapLut; private static byte ikarisMatchFast(int r, int g, int b) { byte[] lut = ikarisMapLut; if (lut == null) { synchronized (MapPalette.class) { if (ikarisMapLut == null) { byte[] tmp = new byte[32768]; for (int r5=0;r5<32;r5++){int rr=(r5<<3)|(r5>>>2);for(int g5=0;g5<32;g5++){int gg=(g5<<3)|(g5>>>2);for(int b5=0;b5<32;b5++){int bb=(b5<<3)|(b5>>>2);java.awt.Color probe=new java.awt.Color(rr,gg,bb);int best=4;double bestD=Double.MAX_VALUE;for(int i=4;i<colors.length;i++){double d=getDistance(probe,colors[i]);if(d<bestD){bestD=d;best=i;}}tmp[(r5<<10)|(g5<<5)|b5]=(byte)best;}}} ikarisMapLut = tmp; } lut = ikarisMapLut; } } int cr=Math.max(0,Math.min(255,r)); int cg=Math.max(0,Math.min(255,g)); int cb=Math.max(0,Math.min(255,b)); return lut[((cr&0xF8)<<7)|((cg&0xF8)<<2)|(cb>>>3)]; }'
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
    Copy-Item -Force $apiJar.FullName "../dist/ikaris-api-1.2.7.jar"

    $serverOutput = Join-Path $Root "dist/ikaris-server.jar"
    $apiOutput = Join-Path $Root "dist/ikaris-api-1.2.7.jar"
    if (-not (Test-Path $serverOutput) -or (Get-Item $serverOutput).Length -le 0) { throw "Server JAR output is missing or empty." }
    if (-not (Test-Path $apiOutput) -or (Get-Item $apiOutput).Length -le 0) { throw "API JAR output is missing or empty." }
    Write-Host "Done! Built ..\dist\ikaris-server.jar and ..\dist\ikaris-api-1.2.7.jar (Leaf 26.3 + IkarisMC)" -ForegroundColor Green
} finally {
    Pop-Location
}
