param(
    [switch]$SkipPhone,
    [switch]$KeepArtifacts
)

$repo = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repo
$out = Join-Path $repo "test-artifacts-main"
$keepPattern = '^(verify-all\.ps1|.*\.(apk|zip))$'
if (Test-Path $out) { Get-ChildItem -LiteralPath $out -Force | Where-Object { $_.Name -notmatch $keepPattern } | Remove-Item -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out | Out-Null
$reportPath = Join-Path $out "report.txt"
$lines = New-Object System.Collections.Generic.List[string]
$script:pass = 0
$script:fail = 0

function Write-Log([string]$msg) { Write-Host $msg; $lines.Add($msg) }
function Record-Check([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) { $script:pass++; Write-Log "[PASS] $name $detail" }
    else { $script:fail++; Write-Log "[FAIL] $name $detail" }
}

function Invoke-HttpCheck([string]$name, [string]$method, [string]$url, [int]$expectCode, $hdrs = $null) {
    $code = 0
    $body = ""
    try {
        $resp = Invoke-WebRequest -UseBasicParsing -Method $method -Uri $url -Headers $hdrs -TimeoutSec 5
        $code = [int]$resp.StatusCode
        $body = $resp.Content
    } catch {
        if ($_.Exception.Response) {
            $resp = $_.Exception.Response
            $code = [int]$resp.StatusCode
            if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
                $body = $_.ErrorDetails.Message
            } elseif ($resp.PSObject.Methods.Name -contains "GetResponseStream") {
                try {
                    $sr = New-Object System.IO.StreamReader($resp.GetResponseStream())
                    $body = $sr.ReadToEnd()
                    $sr.Close()
                } catch { $body = $_.Exception.Message }
            } elseif ($null -ne $resp.Content) {
                try { $body = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult() } catch { $body = $_.Exception.Message }
            } else {
                $body = $_.Exception.Message
            }
        } else {
            $body = $_.Exception.Message
        }
    }
    Record-Check "HTTP $name" ($code -eq $expectCode) "-> $code (expected $expectCode) $body"
    return $body
}

Write-Log "=== 1. GIT STATE ==="
$branch = (git branch --show-current) -join ""
$head = (git log --oneline -1) -join ""
$dirty = (git status -sb) -join " | "
Record-Check "Git repo check" ($LASTEXITCODE -eq 0) "$branch @ $head | $dirty"

Write-Log "`n=== 2. API HEADER GOLDEN VECTORS ==="
$gpp = Get-Command g++ -ErrorAction SilentlyContinue
if ($gpp) {
    $cpp = Join-Path $out "test_api.cpp"
    $exe = Join-Path $out "test_api.exe"
    $cppLines = @(
        '#include <cassert>',
        '#include <cstdint>',
        '#include <cstdio>',
        '#include <plotter_protocol.h>',
        'int main() {',
        '    const uint8_t v1[] = {''1'',''2'',''3'',''4'',''5'',''6'',''7'',''8'',''9''};',
        '    assert(plotter_crc8(v1, sizeof(v1)) == 0xF4);',
        '    uint8_t buf[PLOTTER_MAX_FRAME_SIZE]{};',
        '    size_t n = plotter_encode_frame(PLOTTER_MAGIC_DOWNSTREAM, PLOTTER_MSG_CONFIG_GET, nullptr, 0, buf, sizeof(buf));',
        '    assert(n == 5 && buf[4] == 0x3C);',
        '    PlotterSystemPayload estop{PLOTTER_SYS_EMERGENCY_STOP, 0};',
        '    n = plotter_encode_frame(PLOTTER_MAGIC_DOWNSTREAM, PLOTTER_MSG_SYSTEM, &estop, sizeof(estop), buf, sizeof(buf));',
        '    assert(n == 7 && buf[6] == 0x84);',
        '    PlotterFrameView view{};',
        '    assert(plotter_validate_frame(buf, n, PLOTTER_MAGIC_DOWNSTREAM, &view) == PLOTTER_ERR_NONE);',
        '    PlotterSystemPayload decoded{};',
        '    assert(plotter_read_payload(&view, &decoded, sizeof(decoded)));',
        '    assert(decoded.action == PLOTTER_SYS_EMERGENCY_STOP && decoded.param == 0);',
        '    std::puts("OK");',
        '    return 0;',
        '}'
    )
    $cppBody = ($cppLines -join "`n") + "`n"
    [IO.File]::WriteAllText($cpp, $cppBody, [Text.Encoding]::ASCII)
    & g++ -std=c++17 -Wall -Wextra -Werror -I"$repo\api\include" $cpp -o $exe 2>&1 | Out-Null
    $gppOk = ($LASTEXITCODE -eq 0)
    if ($gppOk) { & $exe | Out-Null; $gppOk = ($LASTEXITCODE -eq 0) }
    Record-Check "API C++17 golden vectors" $gppOk
} else {
    Write-Log "[SKIP] g++ not installed"
}

Write-Log "`n=== 3. SIMULATOR CHECKS ==="
Push-Location "$repo\simulator"
$vt = (& npm test 2>&1) -join "`n"
Record-Check "Simulator Vitest" ($LASTEXITCODE -eq 0) ""
Write-Log $vt
$tc = (& npm run typecheck 2>&1) -join "`n"
Record-Check "Simulator typecheck" ($LASTEXITCODE -eq 0) $tc
$null = (& npm run build:web 2>&1)
Record-Check "Simulator Vite build" ($LASTEXITCODE -eq 0) ""
Pop-Location

Write-Log "`n=== 4. SIMULATOR HTTP CONTRACT ==="
$conns = Get-NetTCPConnection -LocalPort 8080,8081,5173 -State Listen -ErrorAction SilentlyContinue
if ($conns) {
    $conns | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 4 -and $_ -ne $PID } | ForEach-Object {
        Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue
    }
    Start-Sleep -Milliseconds 800
}
Start-Process -FilePath "$repo\simulator\start.bat"
$simReady = $false
for ($i = 0; $i -lt 30; $i++) {
    try {
        $null = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:8080/api/info" -TimeoutSec 2
        $simReady = $true; break
    } catch { Start-Sleep -Milliseconds 500 }
}
Record-Check "Simulator HTTP :8080 ready" $simReady
if (-not $simReady) {
    [IO.File]::WriteAllLines($reportPath, $lines)
    exit 1
}

$authHdr = @{ "X-Plotter-Auth" = "A8F4B92C11E03D7A9C44B20F6E81A5C3" }
$infoBody = Invoke-HttpCheck "GET /api/info" "GET" "http://127.0.0.1:8080/api/info" 200
$infoObj = $null
try { $infoObj = $infoBody | ConvertFrom-Json } catch {}
if ($infoObj) {
    Record-Check "info protocol_version==1" ($infoObj.protocol_version -eq 1) "ip=$($infoObj.ip) auth=$($infoObj.auth_required)"
}
Invoke-HttpCheck "GET /api/files" "GET" "http://127.0.0.1:8080/api/files" 200 $authHdr | Out-Null
Invoke-HttpCheck "GET /api/goto?x=40 (400)" "GET" "http://127.0.0.1:8080/api/goto?x=40" 400 $authHdr | Out-Null
Invoke-HttpCheck "DELETE missing.plt (409)" "DELETE" "http://127.0.0.1:8080/api/files?name=nope.plt" 409 $authHdr | Out-Null
Invoke-HttpCheck "GET /api/goto?x=40&y=60" "GET" "http://127.0.0.1:8080/api/goto?x=40&y=60" 200 $authHdr | Out-Null

Write-Log "`n=== 5. ANDROID BUILD & TESTS ==="
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
$adb = if ($adbCmd) { $adbCmd.Source } else { "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }
$hasDevice = $false
if (-not $SkipPhone -and (Test-Path $adb)) {
    $devOut = & $adb devices
    $hasDevice = [bool]($devOut | Select-String "\tdevice$")
}
Push-Location "$repo\android"
$gradleTasks = @("testDebugUnitTest", "assembleDebug")
if ($hasDevice) { $gradleTasks += "installDebug" }
& .\gradlew.bat @gradleTasks
$gradleOk = ($LASTEXITCODE -eq 0)
Pop-Location
Record-Check "Android Gradle ($($gradleTasks -join ', '))" $gradleOk

if ($hasDevice -and $gradleOk) {
    Write-Log "`n=== 6. PHONE WALKTHROUGH ==="
    $pkg = "com.plotter.app"
    Add-Type -AssemblyName System.Windows.Forms,System.Drawing
    Start-Process "http://localhost:5173"
    & $adb shell input keyevent 224 | Out-Null
    & $adb shell am force-stop $pkg | Out-Null
    & $adb shell am start -W -n "$pkg/.MainActivity" | Out-Null
    Start-Sleep -Milliseconds 2000

    function Save-PhoneShot([string]$name) {
        & $adb shell screencap -p /sdcard/_pt.png | Out-Null
        & $adb pull /sdcard/_pt.png (Join-Path $out "$name.png") | Out-Null
        & $adb shell rm /sdcard/_pt.png | Out-Null
        Write-Log "[SHOT] $name.png"
    }
    function Save-DesktopShot([string]$name) {
        $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
        $bmp = New-Object System.Drawing.Bitmap($b.Width, $b.Height)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        $g.CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
        $bmp.Save((Join-Path $out "$name.png"), [System.Drawing.Imaging.ImageFormat]::Png)
        $g.Dispose(); $bmp.Dispose()
        Write-Log "[SHOT] $name.png"
    }
    function Tap-Point([int]$x, [int]$y, [string]$label, [int]$waitMs = 900) {
        & $adb shell input tap $x $y
        Start-Sleep -Milliseconds $waitMs
        Write-Log "[TAP] $label ($x,$y)"
    }

    $ans = Read-Host "Connect phone to simulator (green dot), press Enter (or 's' to skip)"
    if ($ans -ne "s") {
        & $adb logcat -c
        & $adb shell dumpsys gfxinfo $pkg reset | Out-Null
        Save-PhoneShot "01_home"
        Tap-Point 150 2200 "Studio"
        Save-PhoneShot "02_studio"
        Tap-Point 350 2200 "Live"
        Save-PhoneShot "03_live"
        Tap-Point 740 2200 "Library"
        Save-PhoneShot "04_library"
        Tap-Point 930 2200 "Device"
        Save-PhoneShot "05_device"
        Tap-Point 74 184 "Drawer"
        Save-PhoneShot "06_drawer"
        Tap-Point 300 880 "Calibration"
        Save-PhoneShot "07_calibration"
        Save-DesktopShot "08_sim_desktop"
        $appPid = (& $adb shell pidof $pkg) -join ""
        if ($appPid -match '^\d+$') {
            $errs = & $adb logcat -d --pid=$appPid *:E
            $errCount = if ($errs) { @($errs).Count } else { 0 }
            Record-Check "Android logcat PID errors == 0" ($errCount -eq 0) "count=$errCount"
        }
        (& $adb shell dumpsys gfxinfo $pkg | Select-String -Pattern "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile") | ForEach-Object { Write-Log "[GFX] $_" }
        (& $adb shell dumpsys meminfo $pkg | Select-String -Pattern "TOTAL PSS") | ForEach-Object { Write-Log "[MEM] $_" }
    }
}

Write-Log "`n=== SUMMARY ==="
Write-Log "Passed: $script:pass | Failed: $script:fail"
[IO.File]::WriteAllLines($reportPath, $lines)
if (-not $KeepArtifacts -and $script:fail -eq 0) {
    Get-ChildItem -LiteralPath $out -Force | Where-Object { $_.Name -notmatch $keepPattern } | Remove-Item -Recurse -Force
    Write-Host "Cleaned temporary run artifacts under $out (kept verify-all.ps1 and release *.apk/*.zip)."
} else {
    Write-Host "Artifacts saved under $out (gitignored)."
}
exit $(if ($script:fail -eq 0) { 0 } else { 1 })