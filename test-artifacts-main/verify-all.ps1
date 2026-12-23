param(
    [switch]$SkipPhone,
    [switch]$KeepArtifacts
)

$repo = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repo
$out = Join-Path $repo "test-artifacts-main"
$keepPattern = '^((verify-all|full-e2e-proof)\.ps1|.*\.(apk|zip))$'
if (Test-Path $out) { Get-ChildItem -LiteralPath $out -Force | Where-Object { $_.Name -notmatch $keepPattern } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue }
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

function Invoke-HttpCheck([string]$name, [string]$method, [string]$url, [int]$expectCode, $hdrs = $null, $body = $null, [string]$contentType = $null) {
    $code = 0
    $respBody = ""
    try {
        $params = @{
            UseBasicParsing = $true
            Method          = $method
            Uri             = $url
            TimeoutSec      = 5
        }
        if ($hdrs) { $params.Headers = $hdrs }
        if ($null -ne $body) { $params.Body = $body }
        if ($contentType) { $params.ContentType = $contentType }
        $resp = Invoke-WebRequest @params
        $code = [int]$resp.StatusCode
        $respBody = $resp.Content
    } catch {
        if ($_.Exception.Response) {
            $resp = $_.Exception.Response
            $code = [int]$resp.StatusCode
            if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
                $respBody = $_.ErrorDetails.Message
            } elseif ($resp.PSObject.Methods.Name -contains "GetResponseStream") {
                try {
                    $sr = New-Object System.IO.StreamReader($resp.GetResponseStream())
                    $respBody = $sr.ReadToEnd()
                    $sr.Close()
                } catch { $respBody = $_.Exception.Message }
            } elseif ($null -ne $resp.Content) {
                try { $respBody = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult() } catch { $respBody = $_.Exception.Message }
            } else {
                $respBody = $_.Exception.Message
            }
        } else {
            $respBody = $_.Exception.Message
        }
    }
    Record-Check "HTTP $name" ($code -eq $expectCode) "-> $code (expected $expectCode) $respBody"
    return $respBody
}

function Invoke-WsSuite {
    param([string]$WsUrl, [string]$Mode, [string]$SecretHex = "")
    $js = @"
import { createHmac } from 'node:crypto';
import WebSocket from 'ws';

const url = '$WsUrl';
const mode = '$Mode';
const secretHex = '$SecretHex';

function crc8(bytes) {
  let c = 0;
  for (let i = 0; i < bytes.length; i++) {
    c ^= bytes[i];
    for (let b = 0; b < 8; b++) c = (c & 0x80) ? (((c << 1) ^ 0x07) & 0xff) : ((c << 1) & 0xff);
  }
  return c;
}
function frame(msgType, payload = []) {
  const out = new Uint8Array(5 + payload.length);
  out[0] = 0x55; out[1] = 0xaa; out[2] = msgType; out[3] = payload.length;
  for (let i = 0; i < payload.length; i++) out[4 + i] = payload[i];
  out[out.length - 1] = crc8(out.subarray(0, out.length - 1));
  return Buffer.from(out);
}
function parseSecret(hex) {
  const b = Buffer.alloc(16);
  for (let i = 0; i < 16; i++) b[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  return b;
}

const ws = new WebSocket(url);
const timer = setTimeout(() => { console.error('timeout'); process.exit(2); }, 6000);
let step = 0;
const results = {};

ws.on('message', (data) => {
  const b = new Uint8Array(data);
  const t = b[2];
  if (mode === 'pair') {
    if (t === 0x86) ws.send(frame(0x0a, [2, 0, 0, 0]));
    else if (t === 0x88 && b[4] === 0x00 && b.length >= 29) {
      console.log(Buffer.from(b.subarray(12, 28)).toString('hex').toUpperCase());
      clearTimeout(timer); ws.close();
    } else if (t === 0x88) {
      process.exit(3);
    }
  } else if (mode === 'already_paired') {
    if (t === 0x86) ws.send(frame(0x0a, [2, 0, 0, 0]));
    else if (t === 0x88) {
      const zeroed = b.subarray(12, 28).every((v) => v === 0);
      console.log(JSON.stringify({ status: b[4], zeroed }));
      clearTimeout(timer); ws.close();
    }
  } else if (mode === 'auth_checks' || mode === 'reset_pairing') {
    if (t === 0x86 && step === 0) {
      const challenge = b.subarray(4, 12);
      const nonceBuf = Buffer.alloc(4); nonceBuf.writeUInt32LE(Math.floor(Math.random() * 0x7fffffff) + 1, 0);
      const mac = createHmac('sha256', parseSecret(secretHex)).update(Buffer.concat([Buffer.from(challenge), nonceBuf])).digest();
      const payload = Buffer.concat([nonceBuf, mac]);
      ws.send(frame(0x08, payload));
      step = 1;
    } else if (t === 0x85 && step === 1) {
      if (b[4] !== 0) { console.log(JSON.stringify({ authOk: false, status: b[4] })); clearTimeout(timer); ws.close(); return; }
      results.authOk = true;
      if (mode === 'reset_pairing') {
        ws.send(frame(0x04, [0x05, 0x00]));
        step = 10;
      } else {
        ws.send(frame(0x04, [0x0f, 0x02]));
        step = 2;
      }
    } else if (mode === 'auth_checks') {
      if (t === 0x87 && step === 2) {
        results.debugLen = b.length;
        ws.send(frame(0x04, [0x10, 0x00]));
        step = 3;
      } else if (t === 0x82 && b[8] === 0x04 && step === 3) {
        results.calBeginErr = b[9];
        ws.send(frame(0x04, [0x12, 0x00]));
        step = 4;
      } else if (t === 0x82 && b[8] === 0x04 && step === 4) {
        results.calStepErr = b[9];
        ws.send(frame(0x04, [0x11, 0x00]));
        step = 5;
      } else if (t === 0x82 && b[8] === 0x04 && step === 5) {
        results.calAbortErr = b[9];
        console.log(JSON.stringify(results));
        clearTimeout(timer); ws.close();
      }
    } else if (mode === 'reset_pairing') {
      if (t === 0x82 && b[8] === 0x04 && step === 10) {
        ws.send(frame(0x04, [0x0e, 0x00]));
        step = 11;
      } else if (t === 0x86 && step === 11) {
        results.unpairedMode = b[17];
        console.log(JSON.stringify(results));
        clearTimeout(timer); ws.close();
      }
    }
  }
});
ws.on('error', (err) => { console.error(err.message); process.exit(1); });
"@
    Push-Location "$repo\simulator"
    try {
        $res = (& node --input-type=module -e $js 2>$null | Select-Object -Last 1)
    } finally {
        Pop-Location
    }
    if ($res) { return $res.Trim() }
    return $null
}

Write-Log "=== 1. GIT STATE ==="
$branch = (git branch --show-current) -join ""
$head = (git log --oneline -1) -join ""
$dirty = (git status -sb) -join " | "
Record-Check "Git repo check" ($LASTEXITCODE -eq 0) "$branch @ $head | $dirty"

Write-Log "`n=== 2. API HEADER GOLDEN VECTORS (v2, extracted from ci-api.yml) ==="
$gpp = Get-Command g++ -ErrorAction SilentlyContinue
if ($gpp) {
    $cpp = Join-Path $out "test_api.cpp"
    $exe = Join-Path $out "test_api.exe"
    $ciText = [System.IO.File]::ReadAllText((Join-Path $repo ".github\workflows\ci-api.yml"), [System.Text.UTF8Encoding]::new($false)) -replace "`r`n", "`n"
    $m = [regex]::Match($ciText, "(?s)cat << 'EOF' > /tmp/test_api\.cpp\n(.*?)\n\s+EOF")
    $gppOk = $false
    if ($m.Success) {
        $cppLines = ($m.Groups[1].Value -split "`n") | ForEach-Object {
            if ($_.StartsWith("          ")) { $_.Substring(10) } else { $_ }
        }
        [System.IO.File]::WriteAllText($cpp, ($cppLines -join "`n") + "`n", [System.Text.UTF8Encoding]::new($false))
        & $gpp.Source -std=c++17 -Wall -Wextra -Werror -I"$repo\api\include" $cpp -o $exe 2>&1 | Out-Null
        $gppOk = ($LASTEXITCODE -eq 0)
        if ($gppOk) { & $exe | Out-Null; $gppOk = ($LASTEXITCODE -eq 0) }
    }
    Record-Check "API C++17 v2 golden vectors + HMAC-SHA256" $gppOk
} else {
    Write-Log "[SKIP] g++ not installed"
}

Write-Log "`n=== 3. ESP32 FIRMWARE (PlatformIO) ==="
$pioCmd = Get-Command pio -ErrorAction SilentlyContinue
$pio = if ($pioCmd) { $pioCmd.Source } elseif (Test-Path "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe") { "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe" } else { $null }
if ($pio) {
    & $pio run -d "$repo\esp32\firmware" -e esp32-s3-core | Out-Null
    Record-Check "ESP32 pio build (esp32-s3-core)" ($LASTEXITCODE -eq 0)
    & $pio run -d "$repo\esp32\firmware" -e esp32-s3-full | Out-Null
    Record-Check "ESP32 pio build (esp32-s3-full)" ($LASTEXITCODE -eq 0)
} else {
    Write-Log "[SKIP] PlatformIO (pio) not installed"
}

Write-Log "`n=== 4. SIMULATOR CHECKS ==="
Push-Location "$repo\simulator"
$vt = (& npm test 2>&1) -join "`n"
Record-Check "Simulator Vitest" ($LASTEXITCODE -eq 0) ""
Write-Log $vt
$tc = (& npm run typecheck 2>&1) -join "`n"
Record-Check "Simulator typecheck" ($LASTEXITCODE -eq 0) $tc
$null = (& npm run build:web 2>&1)
Record-Check "Simulator Vite build" ($LASTEXITCODE -eq 0) ""
Pop-Location

Write-Log "`n=== 5. SIMULATOR v2 HTTP & TOFU CONTRACT ==="
function Stop-SimPorts {
    $ports = @(8080, 8081, 5173)
    $conns = Get-NetTCPConnection -LocalPort $ports -State Listen -ErrorAction SilentlyContinue
    if ($conns) {
        $conns | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 4 -and $_ -ne $PID } | ForEach-Object {
            & taskkill /PID $_ /T /F 2>$null | Out-Null
            Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue
        }
    }
    for ($w = 0; $w -lt 25; $w++) {
        $still = Get-NetTCPConnection -LocalPort $ports -State Listen -ErrorAction SilentlyContinue
        if (-not $still) { break }
        Start-Sleep -Milliseconds 200
    }
}
Stop-SimPorts
$simProc = Start-Process -FilePath "cmd.exe" -ArgumentList "/c", "`"$repo\simulator\start.bat`"" -PassThru -WindowStyle Hidden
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

try {
    $preInfoBody = Invoke-HttpCheck "GET /api/info (pre-auth)" "GET" "http://127.0.0.1:8080/api/info" 200
    $preInfo = $preInfoBody | ConvertFrom-Json
    Record-Check "pre-auth info minimized" ($preInfo.protocol_version -eq 2 -and -not ($preInfo.PSObject.Properties.Name -contains 'free_heap') -and -not ($preInfo.PSObject.Properties.Name -contains 'fs_free_bytes')) "paired=$($preInfo.paired)"
    Invoke-HttpCheck "GET /api/files (unauth 401)" "GET" "http://127.0.0.1:8080/api/files" 401 | Out-Null

    $tofuSecret = Invoke-WsSuite -WsUrl "ws://127.0.0.1:8080/ws" -Mode "pair"
    Record-Check "WS TOFU Pairing v2" (-not [string]::IsNullOrWhiteSpace($tofuSecret) -and $tofuSecret.Length -eq 32)
    $authHdr = @{ "X-Plotter-Auth" = $tofuSecret }
    Start-Sleep -Milliseconds 150

    $hijackJson = Invoke-WsSuite -WsUrl "ws://127.0.0.1:8080/ws" -Mode "already_paired"
    $hijackOk = $false
    if ($hijackJson) {
        $hj = $hijackJson | ConvertFrom-Json
        $hijackOk = ($hj.status -eq 1 -and $hj.zeroed -eq $true)
    }
    Record-Check "WS non-owner ALREADY_PAIRED" $hijackOk "$hijackJson"
    Start-Sleep -Milliseconds 150

    $fullInfoBody = Invoke-HttpCheck "GET /api/info (auth full)" "GET" "http://127.0.0.1:8080/api/info" 200 $authHdr
    $fullInfo = $fullInfoBody | ConvertFrom-Json
    Record-Check "auth info full fields" (($fullInfo.PSObject.Properties.Name -contains 'free_heap') -and ($fullInfo.PSObject.Properties.Name -contains 'fs_free_bytes') -and $fullInfo.paired -eq $true)

    [byte[]]$smokePlt = 0x50,0x4C,0x54,0x31,0x02,0x00,0x00,0x00,0x01,0x00,0x00,0x00,0x00,0x00,0x00,0x00,0x55,0xAA,0x05,0x00,0x3C
    Invoke-HttpCheck "POST /api/files?name=smoke_v2.plt" "POST" "http://127.0.0.1:8080/api/files?name=smoke_v2.plt" 200 $authHdr $smokePlt "application/octet-stream" | Out-Null
    Invoke-HttpCheck "POST /api/files/meta?name=smoke_v2.plt" "POST" "http://127.0.0.1:8080/api/files/meta?name=smoke_v2.plt" 200 $authHdr '{"title":"Smoke","tags":["verify"],"engine_id":"diag_square","score":1.0}' "application/json" | Out-Null
    $filesBody = Invoke-HttpCheck "GET /api/files?meta=1" "GET" "http://127.0.0.1:8080/api/files?meta=1" 200 $authHdr
    Record-Check "meta sidecar round-trip" ($filesBody.Contains('"Smoke"'))
    Invoke-HttpCheck "DELETE smoke_v2.plt" "DELETE" "http://127.0.0.1:8080/api/files?name=smoke_v2.plt" 200 $authHdr | Out-Null

    $wsAuthJson = Invoke-WsSuite -WsUrl "ws://127.0.0.1:8080/ws" -Mode "auth_checks" -SecretHex $tofuSecret
    $wsAuthOk = $false
    if ($wsAuthJson) {
        $wa = $wsAuthJson | ConvertFrom-Json
        $wsAuthOk = ($wa.authOk -eq $true -and $wa.debugLen -eq 21 -and $wa.calBeginErr -eq 0 -and $wa.calStepErr -eq 0 -and $wa.calAbortErr -eq 0)
    }
    Record-Check "WS DEBUG_TELEM + CAL_* lifecycle" $wsAuthOk "$wsAuthJson"
    Start-Sleep -Milliseconds 150

    Invoke-HttpCheck "GET /api/goto?x=40 (400)" "GET" "http://127.0.0.1:8080/api/goto?x=40" 400 $authHdr | Out-Null
    Invoke-HttpCheck "DELETE missing.plt (409)" "DELETE" "http://127.0.0.1:8080/api/files?name=nope.plt" 409 $authHdr | Out-Null
    Invoke-HttpCheck "GET /api/goto?x=40&y=60" "GET" "http://127.0.0.1:8080/api/goto?x=40&y=60" 200 $authHdr | Out-Null

    $resetJson = Invoke-WsSuite -WsUrl "ws://127.0.0.1:8080/ws" -Mode "reset_pairing" -SecretHex $tofuSecret
    $resetOk = $false
    if ($resetJson) {
        $rj = $resetJson | ConvertFrom-Json
        $resetOk = ($rj.authOk -eq $true -and $rj.unpairedMode -eq 2)
    }
    Record-Check "WS RESET_PAIRING -> TOFU_UNPAIRED" $resetOk "$resetJson"
} finally {
    if ($simProc -and -not $simProc.HasExited) {
        & taskkill /PID $simProc.Id /T /F 2>$null | Out-Null
    }
    Stop-SimPorts
}

Write-Log "`n=== 6. ANDROID BUILD & TESTS ==="
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
$adb = if ($adbCmd) { $adbCmd.Source } else { "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }
$hasDevice = $false
if (-not $SkipPhone -and (Test-Path $adb)) {
    $devOut = & $adb devices
    $hasDevice = [bool]($devOut | Select-String "\tdevice$")
}
Push-Location "$repo\android"
$gradleTasks = @("testDebugUnitTest", "assembleDebug", "assembleRelease")
if ($hasDevice) { $gradleTasks += "installDebug" }
& .\gradlew.bat @gradleTasks
$gradleOk = ($LASTEXITCODE -eq 0)
Pop-Location
Record-Check "Android Gradle ($($gradleTasks -join ', '))" $gradleOk

Write-Log "`n=== SUMMARY ==="
Write-Log "Passed: $script:pass | Failed: $script:fail"
[IO.File]::WriteAllLines($reportPath, $lines)
if (-not $KeepArtifacts -and $script:fail -eq 0) {
    Get-ChildItem -LiteralPath $out -Force | Where-Object { $_.Name -notmatch $keepPattern } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
    Write-Host "Cleaned temporary run artifacts under $out (kept verify-all.ps1 and release *.apk/*.zip)."
} else {
    Write-Host "Artifacts saved under $out (gitignored)."
}
exit $(if ($script:fail -eq 0) { 0 } else { 1 })
