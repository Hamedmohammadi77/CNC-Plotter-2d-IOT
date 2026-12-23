param(
    [switch]$SkipPhone,
    [switch]$SkipScreenshots,
    [switch]$SkipGradle
)

$ErrorActionPreference = 'Stop'
$utf8NoBom = [System.Text.UTF8Encoding]::new($false)
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $repo

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$proofDir = Join-Path $repo "test-artifacts-main\proof-$stamp"
$shotDir = Join-Path $proofDir 'screenshots'
$logDir = Join-Path $proofDir 'logs'
New-Item -ItemType Directory -Force -Path $proofDir, $shotDir, $logDir | Out-Null

$checks = New-Object System.Collections.Generic.List[object]
$screenshots = New-Object System.Collections.Generic.List[object]
$script:pass = 0
$script:fail = 0
$script:skip = 0

function Add-Check([string]$Group, [string]$Name, [string]$Status, [string]$Detail = '') {
    if ($Status -eq 'PASS') { $script:pass++ }
    elseif ($Status -eq 'FAIL') { $script:fail++ }
    else { $script:skip++ }
    $checks.Add([pscustomobject]@{ group = $Group; name = $Name; status = $Status; detail = $Detail })
    Write-Host "[$Status] [$Group] $Name $(if ($Detail) { "- $Detail" })"
}

function Add-Shot([string]$File, [string]$Label, [string]$Extra = '') {
    $full = Join-Path $shotDir $File
    if (Test-Path $full) {
        $bytes = (Get-Item -LiteralPath $full).Length
        $screenshots.Add([pscustomobject]@{ file = "screenshots/$File"; label = $Label; bytes = $bytes; note = $Extra })
        Add-Check 'Screenshots' $Label 'PASS' "screenshots/$File ($bytes bytes)"
    } else {
        Add-Check 'Screenshots' $Label 'FAIL' "Missing $File $Extra"
    }
}

function Stop-Ports([int[]]$Ports) {
    $conns = Get-NetTCPConnection -LocalPort $Ports -State Listen -ErrorAction SilentlyContinue
    if ($conns) {
        $conns | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 4 -and $_ -ne $PID } | ForEach-Object {
            & taskkill /PID $_ /T /F 2>$null | Out-Null
            Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue
        }
    }
    for ($w = 0; $w -lt 25; $w++) {
        $still = Get-NetTCPConnection -LocalPort $Ports -State Listen -ErrorAction SilentlyContinue
        if (-not $still) { break }
        Start-Sleep -Milliseconds 200
    }
}

function Wait-Http([string]$Url, [int]$Retries = 30) {
    for ($i = 0; $i -lt $Retries; $i++) {
        try {
            $r = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 2
            if ($r.StatusCode -ge 200 -and $r.StatusCode -lt 500) { return $true }
        } catch {}
        Start-Sleep -Milliseconds 400
    }
    return $false
}

function Find-Browser {
    $candidates = @(
        'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe',
        'C:\Program Files\Microsoft\Edge\Application\msedge.exe',
        'C:\Program Files\Google\Chrome\Application\chrome.exe',
        'C:\Program Files (x86)\Google\Chrome\Application\chrome.exe'
    )
    foreach ($p in $candidates) { if (Test-Path $p) { return $p } }
    foreach ($cmd in @('msedge', 'chrome', 'chromium')) {
        $c = Get-Command $cmd -ErrorAction SilentlyContinue
        if ($c) { return $c.Source }
    }
    return $null
}

# === 1. GIT & STATIC HYGIENE ===
$branch = (git branch --show-current 2>$null) -join ''
$head = (git log --oneline -1 2>$null) -join ''
$dirtyLines = @(git status --porcelain 2>$null)
Add-Check 'Git' 'Repo snapshot' 'PASS' "$branch @ $head ($($dirtyLines.Count) dirty/untracked entries)"

$staleV1 = @(git grep -n -E 'FROZEN v1\.1|frozen v1\.1|Canonical Contract Notice \(v1\.1\)|15 msg types' -- ':!test-artifacts-main/*' 2>$null)
Add-Check 'Static' 'No stale v1.1 contract notices' $(if ($staleV1.Count -eq 0) { 'PASS' } else { 'FAIL' }) "$($staleV1.Count) match(es)"
if ($staleV1.Count -gt 0) { $staleV1 | Set-Content (Join-Path $logDir 'stale_v1_hits.txt') }

$todoHits = @(git grep -n -E '\bTODO\(\)|\bNotImplementedError\b' -- android/app/src/main android/core-engine/src/main android/core-protocol/src/main android/core-transport/src/main esp32/firmware/src simulator/src 2>$null)
Add-Check 'Static' 'Zero TODO()/NotImplementedError in shipped code' $(if ($todoHits.Count -eq 0) { 'PASS' } else { 'FAIL' }) "$($todoHits.Count) hit(s)"

# === 2. API CONTRACT (C++17 + optional C99) ===
$gpp = Get-Command g++ -ErrorAction SilentlyContinue
if ($gpp) {
    $cpp = Join-Path $logDir 'test_api.cpp'
    $exe = Join-Path $logDir 'test_api.exe'
    $ciText = [System.IO.File]::ReadAllText((Join-Path $repo '.github\workflows\ci-api.yml'), $utf8NoBom) -replace "`r`n", "`n"
    $m = [regex]::Match($ciText, "(?s)cat << 'EOF' > /tmp/test_api\.cpp\n(.*?)\n\s+EOF")
    $ok = $false
    if ($m.Success) {
        $cppLines = ($m.Groups[1].Value -split "`n") | ForEach-Object { if ($_.StartsWith('          ')) { $_.Substring(10) } else { $_ } }
        [System.IO.File]::WriteAllText($cpp, ($cppLines -join "`n") + "`n", $utf8NoBom)
        $gOut = (& $gpp.Source -std=c++17 -Wall -Wextra -Werror -I"$repo\api\include" $cpp -o $exe 2>&1) -join "`n"
        if ($LASTEXITCODE -eq 0) {
            $rOut = (& $exe 2>&1) -join "`n"
            $ok = ($LASTEXITCODE -eq 0)
            $rOut | Set-Content (Join-Path $logDir 'api_cpp17.txt')
        } else {
            $gOut | Set-Content (Join-Path $logDir 'api_cpp17.txt')
        }
    }
    Add-Check 'API' 'C++17 golden vectors + HMAC-SHA256 + PLOTTER_MAX_WS_RX_BYTES' $(if ($ok) { 'PASS' } else { 'FAIL' })
} else {
    Add-Check 'API' 'C++17 golden vectors' 'SKIP' 'g++ not installed'
}

$gcc = Get-Command gcc -ErrorAction SilentlyContinue
if ($gcc) {
    $cFile = Join-Path $logDir 'test_c99.c'
    $cObj = Join-Path $logDir 'test_c99.o'
    [System.IO.File]::WriteAllText($cFile, "#include <plotter_protocol.h>`nint check_c99(void){return (int)PLOTTER_PROTOCOL_VERSION;}`n", $utf8NoBom)
    $cOut = (& $gcc.Source -std=c99 -Wall -Wextra -Werror -c -I"$repo\api\include" $cFile -o $cObj 2>&1) -join "`n"
    Add-Check 'API' 'C99 header compile check' $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })
    if ($cOut) { $cOut | Set-Content (Join-Path $logDir 'api_c99.txt') }
} else {
    Add-Check 'API' 'C99 header compile check' 'SKIP' 'gcc not installed'
}

# === 3. ESP32 FIRMWARE ===
$pioCmd = Get-Command pio -ErrorAction SilentlyContinue
$pio = if ($pioCmd) { $pioCmd.Source } elseif (Test-Path "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe") { "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe" } else { $null }
if ($pio) {
    foreach ($envName in @('esp32-s3-core', 'esp32-s3-full')) {
        $pOut = (& $pio run -d "$repo\esp32\firmware" -e $envName 2>&1) -join "`n"
        $pOut | Set-Content (Join-Path $logDir "pio_$envName.txt")
        Add-Check 'ESP32' "pio run -e $envName" $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })
    }
} else {
    Add-Check 'ESP32' 'PlatformIO firmware builds' 'SKIP' 'pio not installed (covered by GitHub CI ci-esp32.yml; hardware bench run manual)'
}

# === 4. SIMULATOR UNIT TESTS, TYPECHECK, BUILD ===
$vitestSummary = 'n/a'
Push-Location "$repo\simulator"
try {
    if (-not (Test-Path "$repo\simulator\node_modules")) {
        & npm install --no-audit --no-fund | Out-Null
    }
    $vtJson = Join-Path $logDir 'vitest.json'
    $vtOut = (& npx vitest run --reporter=json --outputFile="$vtJson" 2>&1) -join "`n"
    $vtOut | Set-Content (Join-Path $logDir 'vitest.txt')
    $vtOk = ($LASTEXITCODE -eq 0)
    if (Test-Path $vtJson) {
        $vj = [System.IO.File]::ReadAllText($vtJson, $utf8NoBom) | ConvertFrom-Json
        $vitestSummary = "$($vj.numPassedTests)/$($vj.numTotalTests) passed across $($vj.numPassedTestSuites)/$($vj.numTotalTestSuites) files"
    }
    Add-Check 'Simulator' 'Vitest unit tests' $(if ($vtOk) { 'PASS' } else { 'FAIL' }) $vitestSummary

    $tcOut = (& npm run typecheck 2>&1) -join "`n"
    $tcOut | Set-Content (Join-Path $logDir 'sim_typecheck.txt')
    Add-Check 'Simulator' 'TypeScript typecheck' $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })

    $wbOut = (& npm run build:web 2>&1) -join "`n"
    $wbOut | Set-Content (Join-Path $logDir 'sim_build_web.txt')
    Add-Check 'Simulator' 'Vite production build' $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })
} finally {
    Pop-Location
}

# === 5. LIVE SIMULATOR DEEP PROTOCOL, SECURITY & CDP SCREENSHOTS ===
Stop-Ports @(8080, 8081, 5173)
$simProc = Start-Process -FilePath 'cmd.exe' -ArgumentList '/c', "`"$repo\simulator\start.bat`"" -PassThru -WindowStyle Hidden
try {
    $apiUp = Wait-Http 'http://127.0.0.1:8080/api/info' 35
    $webUp = Wait-Http 'http://127.0.0.1:5173/' 35
    Add-Check 'LiveSim' 'Backend :8080 ready' $(if ($apiUp) { 'PASS' } else { 'FAIL' })
    Add-Check 'LiveSim' 'Web UI :5173 ready' $(if ($webUp) { 'PASS' } else { 'FAIL' })

    if ($apiUp) {
        $probeFile = Join-Path $logDir 'live_probes.mjs'
        $probeOutFile = Join-Path $logDir 'live_probes.json'
        $probeErrFile = Join-Path $logDir 'live_probes_stderr.txt'
        $probeJs = @'
import { createHmac } from 'node:crypto';
import WebSocket from 'ws';

const BASE = 'http://127.0.0.1:8080';
const WS_URL = 'ws://127.0.0.1:8080/ws';
const MON_URL = 'ws://127.0.0.1:8081';

const results = [];
const rec = (name, ok, detail = '') => results.push({ name, ok: Boolean(ok), detail: String(detail) });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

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
function openWs(url, opts) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url, opts);
    const q = [];
    let waiter = null;
    ws.on('message', (d) => {
      const buf = new Uint8Array(d);
      if (waiter) { const fn = waiter; waiter = null; fn(buf); }
      else q.push(buf);
    });
    const nextMsg = (timeoutMs = 3000) => new Promise((res, rej) => {
      if (q.length > 0) return res(q.shift());
      const t = setTimeout(() => { waiter = null; rej(new Error('ws_timeout')); }, timeoutMs);
      waiter = (m) => { clearTimeout(t); res(m); };
    });
    const waitClose = (timeoutMs = 3000) => new Promise((res) => {
      if (ws.readyState === WebSocket.CLOSED) return res({ code: 1000 });
      const t = setTimeout(() => res({ code: -1 }), timeoutMs);
      ws.once('close', (code) => { clearTimeout(t); res({ code }); });
    });
    ws.once('open', () => resolve({ ws, nextMsg, waitClose }));
    ws.once('unexpected-response', (_req, res) => resolve({ rejected: true, status: res.statusCode }));
    ws.once('error', (err) => reject(err));
  });
}

try {
  const rInfo = await fetch(`${BASE}/api/info`);
  const preInfo = await rInfo.json();
  rec('Pre-auth /api/info minimized', rInfo.status === 200 && preInfo.protocol_version === 2 && !('free_heap' in preInfo) && !('fs_free_bytes' in preInfo), JSON.stringify(preInfo));
  const rFiles401 = await fetch(`${BASE}/api/files`);
  rec('Unauth /api/files -> 401', rFiles401.status === 401, `status=${rFiles401.status}`);

  const evilMon = await openWs(MON_URL, { headers: { Origin: 'https://evil.example' } });
  rec('CSWSH :8081 blocks evil Origin (403)', evilMon.rejected === true && evilMon.status === 403, `status=${evilMon.status}`);
  const goodMon = await openWs(MON_URL, { headers: { Origin: 'http://localhost:5173' } });
  const monMsg = JSON.parse(Buffer.from(await goodMon.nextMsg()).toString('utf8'));
  rec('CSWSH :8081 allows localhost:5173', monMsg.type === 'snapshot', `type=${monMsg.type}`);
  goodMon.ws.close();

  const cA = await openWs(WS_URL);
  const chA = await cA.nextMsg();
  rec('TOFU challenge received', chA[2] === 0x86 && chA[17] === 2, `mode=${chA[17]}`);
  const cB = await openWs(WS_URL);
  const bAck = await cB.nextMsg();
  const bClose = await cB.waitClose();
  rec('Mid-handshake eviction blocked (4001)', bAck[2] === 0x82 && bAck[9] === 11 && bClose.code === 4001, `err=${bAck[9]} close=${bClose.code}`);

  cA.ws.send(frame(0x0a, [2, 0, 0, 0]));
  const pairRes = await cA.nextMsg();
  const secretHex = Buffer.from(pairRes.subarray(12, 28)).toString('hex').toUpperCase();
  rec('TOFU pairing succeeds (128-bit secret)', pairRes[2] === 0x88 && pairRes[4] === 0 && secretHex.length === 32);
  cA.ws.close();
  await sleep(150);

  const cH = await openWs(WS_URL);
  await cH.nextMsg();
  cH.ws.send(frame(0x0a, [2, 0, 0, 0]));
  const hRes = await cH.nextMsg();
  const hZeroed = hRes.subarray(12, 28).every((v) => v === 0);
  rec('Non-owner PAIR_REQUEST -> ALREADY_PAIRED + zeroed', hRes[2] === 0x88 && hRes[4] === 1 && hZeroed, `status=${hRes[4]} zeroed=${hZeroed}`);
  cH.ws.close();
  await sleep(150);

  const fixedNonce = Buffer.alloc(4); fixedNonce.writeUInt32LE(99999, 0);
  const c1 = await openWs(WS_URL);
  const ch1 = await c1.nextMsg();
  const mac1 = createHmac('sha256', parseSecret(secretHex)).update(Buffer.concat([Buffer.from(ch1.subarray(4, 12)), fixedNonce])).digest();
  c1.ws.send(frame(0x08, Buffer.concat([fixedNonce, mac1])));
  const ar1 = await c1.nextMsg();
  rec('HMAC auth OK (nonce=99999)', ar1[2] === 0x85 && ar1[4] === 0, `status=${ar1[4]}`);
  c1.ws.close();
  await sleep(150);

  const c2 = await openWs(WS_URL);
  const ch2 = await c2.nextMsg();
  const mac2 = createHmac('sha256', parseSecret(secretHex)).update(Buffer.concat([Buffer.from(ch2.subarray(4, 12)), fixedNonce])).digest();
  c2.ws.send(frame(0x08, Buffer.concat([fixedNonce, mac2])));
  const ar2 = await c2.nextMsg();
  rec('Replay attack blocked (REPLAYED_NONCE=3)', ar2[2] === 0x85 && ar2[4] === 3, `status=${ar2[4]}`);
  c2.ws.close();
  await sleep(150);

  const hdrs = { 'X-Plotter-Auth': secretHex };
  const fInfo = await (await fetch(`${BASE}/api/info`, { headers: hdrs })).json();
  rec('Auth /api/info returns full fields', fInfo.paired === true && 'free_heap' in fInfo && 'fs_free_bytes' in fInfo);

  const smokePlt = Buffer.from([0x50,0x4C,0x54,0x31,0x02,0x00,0x00,0x00,0x01,0x00,0x00,0x00,0x00,0x00,0x00,0x00,0x55,0xAA,0x05,0x00,0x3C]);
  const rUp = await fetch(`${BASE}/api/files?name=proof_v2.plt`, { method: 'POST', headers: { ...hdrs, 'Content-Type': 'application/octet-stream' }, body: smokePlt });
  rec('Upload valid v2 .plt -> 200', rUp.status === 200, `status=${rUp.status}`);
  const badMetas = ['{foo}', '{a:1}', '{"a":1,}'];
  let badOk = true;
  for (const bm of badMetas) {
    const rb = await fetch(`${BASE}/api/files/meta?name=proof_v2.plt`, { method: 'POST', headers: { ...hdrs, 'Content-Type': 'application/json' }, body: bm });
    if (rb.status !== 400) badOk = false;
  }
  rec('Malformed .meta JSON rejected (400)', badOk, badMetas.join(' '));
  const rGoodMeta = await fetch(`${BASE}/api/files/meta?name=proof_v2.plt`, { method: 'POST', headers: { ...hdrs, 'Content-Type': 'application/json' }, body: '{"title":"Proof","tags":["e2e"],"engine_id":"diag_square","score":1.0}' });
  const listRes = await (await fetch(`${BASE}/api/files?meta=1`, { headers: hdrs })).json();
  rec('Valid .meta round-trip', rGoodMeta.status === 200 && listRes.some((f) => f.name === 'proof_v2.plt' && f.meta?.title === 'Proof'));
  await fetch(`${BASE}/api/files?name=proof_v2.plt`, { method: 'DELETE', headers: hdrs });

  const c3 = await openWs(WS_URL);
  const ch3 = await c3.nextMsg();
  const n3 = Buffer.alloc(4); n3.writeUInt32LE(100100, 0);
  const mac3 = createHmac('sha256', parseSecret(secretHex)).update(Buffer.concat([Buffer.from(ch3.subarray(4, 12)), n3])).digest();
  c3.ws.send(frame(0x08, Buffer.concat([n3, mac3])));
  await c3.nextMsg();
  const waitType = async (wantType) => {
    for (let i = 0; i < 12; i++) {
      const m = await c3.nextMsg();
      if (m[2] === wantType) return m;
    }
    throw new Error(`missing_msg_${wantType}`);
  };
  await waitType(0x83);
  c3.ws.send(frame(0x04, [0x0f, 0x02]));
  const dbg = await waitType(0x87);
  rec('WS DEBUG_TELEM (21B)', dbg.length === 21, `len=${dbg.length}`);

  c3.ws.send(frame(0x04, [0x10, 0x00]));
  const calBeg = await waitType(0x82);
  c3.ws.send(frame(0x04, [0x12, 0x00]));
  const calStp = await waitType(0x82);
  c3.ws.send(frame(0x04, [0x11, 0x00]));
  const calAbt = await waitType(0x82);
  rec('WS CAL_BEGIN/STEP/ABORT OK', calBeg[9] === 0 && calStp[9] === 0 && calAbt[9] === 0);

  c3.ws.send(frame(0x04, [0x0b, 0x01]));
  await waitType(0x82);
  const badMotion = [1,0,0,0, 99, 0, 0,0, 0,0, 0,0, 0xbc,0x02];
  c3.ws.send(frame(0x01, badMotion));
  const bmAck = await waitType(0x82);
  rec('Unknown motion.cmd=99 rejected (INVALID_FRAME=4)', bmAck[8] === 0x01 && bmAck[9] === 4, `err=${bmAck[9]}`);
  c3.ws.send(frame(0x04, [0x05, 0x00]));
  await waitType(0x82);
  c3.ws.send(frame(0x04, [0x06, 0x00]));
  await waitType(0x82);

  for (let i = 0; i < 5; i++) {
    await fetch(`${BASE}/api/files`, { headers: { 'X-Plotter-Auth': 'DEADBEEF000000000000000000000000' } });
  }
  const rBlocked = await fetch(`${BASE}/api/files`, { headers: hdrs });
  await sleep(1250);
  const rRecovered = await fetch(`${BASE}/api/files`, { headers: hdrs });
  rec('HTTP 5x bad secret rate-limit + recovery', rBlocked.status === 401 && rRecovered.status === 200, `during=${rBlocked.status} after=${rRecovered.status}`);

  c3.ws.send(frame(0x04, [0x0e, 0x00]));
  const rstCh = await waitType(0x86);
  rec('WS RESET_PAIRING -> TOFU_UNPAIRED', rstCh[17] === 2, `mode=${rstCh[17]}`);
  c3.ws.close();
} catch (err) {
  rec('Probe harness exception', false, String(err));
}
console.log(JSON.stringify(results));
'@
        [System.IO.File]::WriteAllText($probeFile, $probeJs, $utf8NoBom)
        Push-Location "$repo\simulator"
        try {
            $probeRaw = (& node $probeFile 2> $probeErrFile | Select-Object -Last 1)
            $probeRaw | Set-Content $probeOutFile
            $probeArr = $probeRaw | ConvertFrom-Json
            foreach ($p in $probeArr) {
                Add-Check 'LiveProbes' $p.name $(if ($p.ok) { 'PASS' } else { 'FAIL' }) $p.detail
            }
        } finally {
            Pop-Location
        }
    }

    # === 6. HEADLESS BROWSER SCREENSHOTS (Edge/Chrome CDP, zero npm install) ===
    if (-not $SkipScreenshots -and $webUp) {
        $browser = Find-Browser
        if ($browser) {
            $cdpProfile = Join-Path $logDir 'cdp_profile'
            New-Item -ItemType Directory -Force -Path $cdpProfile | Out-Null
            $browserProc = Start-Process -FilePath $browser -PassThru -WindowStyle Hidden -ArgumentList @(
                '--headless=new',
                '--no-first-run',
                '--no-default-browser-check',
                '--disable-gpu-sandbox',
                '--enable-webgl',
                '--ignore-gpu-blocklist',
                '--use-gl=angle',
                '--use-angle=swiftshader',
                '--enable-unsafe-swiftshader',
                '--remote-debugging-port=9222',
                '--window-size=1440,960',
                "--user-data-dir=`"$cdpProfile`"",
                'about:blank'
            )
            try {
                $cdpReady = Wait-Http 'http://127.0.0.1:9222/json/list' 30
                if (-not $cdpReady) { throw 'CDP port 9222 did not open' }
                $cdpScript = Join-Path $logDir 'capture_cdp.mjs'
                $cdpResultPath = Join-Path $logDir 'cdp_result.json'
                $cdpErrPath = Join-Path $logDir 'cdp_stderr.txt'
                $shotDirEsc = $shotDir.Replace('\', '/')
                $cdpJs = @"
import { writeFileSync } from 'node:fs';
import WebSocket from 'ws';

const shotDir = '$shotDirEsc';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const targets = await (await fetch('http://127.0.0.1:9222/json/list')).json();
const page = targets.find((t) => t.type === 'page') || targets[0];
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.once('open', res); ws.once('error', rej); });

let seq = 1;
const pending = new Map();
const consoleErrors = [];
const pageErrors = [];
const netErrors = [];

ws.on('message', (raw) => {
  const msg = JSON.parse(String(raw));
  if (msg.id && pending.has(msg.id)) {
    const { res, rej } = pending.get(msg.id);
    pending.delete(msg.id);
    if (msg.error) rej(new Error(msg.error.message));
    else res(msg.result);
    return;
  }
  if (msg.method === 'Runtime.consoleAPICalled' && msg.params?.type === 'error') {
    consoleErrors.push(msg.params.args.map((a) => a.value ?? a.description ?? '').join(' '));
  } else if (msg.method === 'Runtime.exceptionThrown') {
    pageErrors.push(msg.params?.exceptionDetails?.text || 'exception');
  } else if (msg.method === 'Network.loadingFailed') {
    netErrors.push(msg.params?.errorText || 'loadingFailed');
  }
});

const send = (method, params = {}) => new Promise((res, rej) => {
  const id = seq++;
  pending.set(id, { res, rej });
  ws.send(JSON.stringify({ id, method, params }));
});

const evalJs = async (expression) => {
  const r = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
  return r?.result?.value;
};

const clickBtn = async (text) => {
  const expr = "(() => { const b = [...document.querySelectorAll('button')].find(el => (el.textContent || '').trim() === " + JSON.stringify(text) + "); if (!b) return false; b.click(); return true; })()";
  return await evalJs(expr);
};

const shot = async (filename) => {
  const r = await send('Page.captureScreenshot', { format: 'png' });
  writeFileSync(shotDir + '/' + filename, Buffer.from(r.data, 'base64'));
  return filename;
};

await send('Page.enable');
await send('Runtime.enable');
await send('Network.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 960, deviceScaleFactor: 1, mobile: false });
await send('Page.navigate', { url: 'http://localhost:5173' });

for (let i = 0; i < 40; i++) {
  const ok = await evalJs("Boolean(document.querySelector('.topbar'))");
  if (ok) break;
  await sleep(300);
}
await sleep(2200);
await shot('sim_01_twin_3d_dark.png');

await clickBtn('CAL QRs');
await sleep(1600);
await shot('sim_02_twin_cal_qr.png');

await clickBtn('2D');
await clickBtn('Light C1');
await sleep(600);
await shot('sim_03_twin_2d_light.png');

await clickBtn('Dark C1');
await clickBtn('2. Pipeline Story');
await sleep(400);
for (let i = 0; i < 7; i++) await clickBtn('Step +1');
await sleep(500);
await shot('sim_04_pipeline_house.png');

await clickBtn('3. Security Lab');
await sleep(500);
await shot('sim_05_security_lab.png');

await clickBtn('4. IR Lab');
await sleep(600);
await shot('sim_06_ir_lab.png');

await clickBtn('5. Circuits Lab');
await sleep(300);
await clickBtn('Thevenin');
await clickBtn('STEP');
await sleep(500);
await shot('sim_07_circuits_thevenin.png');

ws.close();
console.log(JSON.stringify({ consoleErrors, pageErrors, netErrors, browserOk: true }));
"@
                [System.IO.File]::WriteAllText($cdpScript, $cdpJs, $utf8NoBom)
                Push-Location "$repo\simulator"
                try {
                    $cdpRaw = (& node $cdpScript 2> $cdpErrPath | Select-Object -Last 1)
                    $cdpRaw | Set-Content $cdpResultPath
                    $cr = $cdpRaw | ConvertFrom-Json
                    Add-Check 'Browser' 'Zero JS console/page errors' $(if ($cr.consoleErrors.Count -eq 0 -and $cr.pageErrors.Count -eq 0) { 'PASS' } else { 'FAIL' }) "console=$($cr.consoleErrors.Count) exceptions=$($cr.pageErrors.Count) netFailed=$($cr.netErrors.Count)"
                } finally {
                    Pop-Location
                }
                Add-Shot 'sim_01_twin_3d_dark.png' 'Sim Page 1: 3D Twin (Dark C1)'
                Add-Shot 'sim_02_twin_cal_qr.png' 'Sim Page 1: CAL QRs Preset'
                Add-Shot 'sim_03_twin_2d_light.png' 'Sim Page 1: 2D Bed (Light C1)'
                Add-Shot 'sim_04_pipeline_house.png' 'Sim Page 2: Pipeline Story (8-pkt House)'
                Add-Shot 'sim_05_security_lab.png' 'Sim Page 3: Security Lab'
                Add-Shot 'sim_06_ir_lab.png' 'Sim Page 4: IR Lab'
                Add-Shot 'sim_07_circuits_thevenin.png' 'Sim Page 5: Circuits Lab (Thevenin STEP)'
            } catch {
                Add-Check 'Screenshots' 'Headless CDP capture' 'FAIL' $_.Exception.Message
            } finally {
                if ($browserProc -and -not $browserProc.HasExited) {
                    & taskkill /PID $browserProc.Id /T /F 2>$null | Out-Null
                }
                Stop-Ports @(9222)
            }
        } else {
            Add-Check 'Screenshots' 'Headless browser discovery' 'SKIP' 'Neither Edge nor Chrome found'
        }
    } else {
        Add-Check 'Screenshots' 'Simulator web UI screenshots' 'SKIP' $(if ($SkipScreenshots) { '-SkipScreenshots' } else { ':5173 not ready' })
    }
} finally {
    if ($simProc -and -not $simProc.HasExited) {
        & taskkill /PID $simProc.Id /T /F 2>$null | Out-Null
    }
    Stop-Ports @(8080, 8081, 5173)
}

# === 7. ANDROID BUILD, JUNIT XML COUNTS & OPTIONAL ADB DEVICE SCREENSHOTS ===
if (-not $SkipGradle) {
    Push-Location "$repo\android"
    try {
        $gOut = (& .\gradlew.bat testDebugUnitTest assembleDebug assembleRelease 2>&1) -join "`n"
        $gOut | Set-Content (Join-Path $logDir 'android_gradle.txt')
        Add-Check 'Android' 'Gradle testDebugUnitTest + assembleDebug + assembleRelease' $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })
        $ktWarn = @([regex]::Matches($gOut, '(?m)^w: ') | ForEach-Object { $_.Value })
        Add-Check 'Android' 'Zero Kotlin compiler warnings' $(if ($ktWarn.Count -eq 0) { 'PASS' } else { 'FAIL' }) "$($ktWarn.Count) warning(s)"
    } finally {
        Pop-Location
    }
} else {
    Add-Check 'Android' 'Gradle build/tests' 'SKIP' '-SkipGradle'
}

$junitRows = New-Object System.Collections.Generic.List[string]
foreach ($mod in @('core-protocol', 'core-engine', 'core-transport', 'app')) {
    $xmlFiles = @(Get-ChildItem -Path (Join-Path $repo "android\$mod\build\test-results") -Filter 'TEST-*.xml' -Recurse -ErrorAction SilentlyContinue)
    $t = 0; $f = 0; $e = 0; $s = 0
    foreach ($xf in $xmlFiles) {
        [xml]$xd = Get-Content -LiteralPath $xf.FullName -Raw
        $t += [int]$xd.testsuite.tests
        $f += [int]$xd.testsuite.failures
        $e += [int]$xd.testsuite.errors
        $s += [int]$xd.testsuite.skipped
    }
    $junitRows.Add("- :${mod}: $t tests ($f failed, $e errors, $s skipped)")
}

$apkInfo = New-Object System.Collections.Generic.List[string]
foreach ($relApk in @('android/app/build/outputs/apk/debug/app-debug.apk', 'android/app/build/outputs/apk/release/app-release-unsigned.apk', 'android/app/build/outputs/apk/release/app-release.apk')) {
    $ap = Join-Path $repo $relApk
    if (Test-Path $ap) {
        $kb = [math]::Round((Get-Item -LiteralPath $ap).Length / 1024, 1)
        $apkInfo.Add("- ${relApk}: $kb KB")
    }
}

$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
$adb = if ($adbCmd) { $adbCmd.Source } elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") { "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" } else { $null }
$hasDev = $false
if (-not $SkipPhone -and $adb -and (Test-Path $adb)) {
    $devOut = & $adb devices
    $hasDev = [bool]($devOut | Select-String "`tdevice$")
}
if ($hasDev) {
    Push-Location "$repo\android"
    try { & .\gradlew.bat installDebug | Out-Null } finally { Pop-Location }
    Add-Check 'AndroidDevice' 'installDebug' $(if ($LASTEXITCODE -eq 0) { 'PASS' } else { 'FAIL' })
    & $adb logcat -c
    & $adb shell am start -W -n com.plotter.app/.MainActivity | Out-Null
    Start-Sleep -Milliseconds 2200

    function Save-PhoneShot([string]$File, [string]$Label) {
        $remote = '/sdcard/_plotter_proof.png'
        $dest = Join-Path $shotDir $File
        & $adb shell screencap -p $remote | Out-Null
        & $adb pull $remote $dest | Out-Null
        & $adb shell rm $remote | Out-Null
        Add-Shot $File $Label
    }
    function Tap-UiNode([string]$Label) {
        $xmlRemote = '/sdcard/_plotter_ui.xml'
        $xmlLocal = Join-Path $logDir "ui_$Label.xml"
        & $adb shell uiautomator dump $xmlRemote | Out-Null
        & $adb pull $xmlRemote $xmlLocal | Out-Null
        & $adb shell rm $xmlRemote | Out-Null
        if (-not (Test-Path $xmlLocal)) { return $false }
        [xml]$doc = Get-Content -LiteralPath $xmlLocal -Raw
        $node = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $Label -or $_.'content-desc' -eq $Label } | Select-Object -First 1
        if (-not $node) { return $false }
        $bm = [regex]::Match($node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        if (-not $bm.Success) { return $false }
        $cx = [int](([int]$bm.Groups[1].Value + [int]$bm.Groups[3].Value) / 2)
        $cy = [int](([int]$bm.Groups[2].Value + [int]$bm.Groups[4].Value) / 2)
        & $adb shell input tap $cx $cy | Out-Null
        Start-Sleep -Milliseconds 1200
        return $true
    }

    Save-PhoneShot 'android_01_home.png' 'Android: Home'
    foreach ($tab in @('Studio', 'Live', 'Library', 'Device')) {
        if (Tap-UiNode $tab) { Save-PhoneShot "android_tab_$($tab.ToLower()).png" "Android: $tab" }
    }
    $logcat = (& $adb logcat -d -t 500 2>&1) -join "`n"
    $logcat | Set-Content (Join-Path $logDir 'android_logcat.txt')
    $fatal = $logcat -match 'FATAL EXCEPTION|ANR in com\.plotter\.app'
    Add-Check 'AndroidDevice' 'Zero FATAL/ANR in logcat' $(if (-not $fatal) { 'PASS' } else { 'FAIL' })
} else {
    Add-Check 'AndroidDevice' 'Live phone/emulator UI screenshots & logcat' 'SKIP' $(if ($SkipPhone) { '-SkipPhone' } else { 'No adb device/emulator online' })
}

# === 8. WRITE AI-READY SUMMARY.md & proof-manifest.json ===
$summaryLines = New-Object System.Collections.Generic.List[string]
$summaryLines.Add("# CNC-Plotter-2d-IOT E2E Proof Summary ($stamp)")
$summaryLines.Add('')
$summaryLines.Add("- **Result:** Passed = $script:pass | Failed = $script:fail | Skipped = $script:skip")
$summaryLines.Add("- **Git:** $branch @ $head ($($dirtyLines.Count) dirty/untracked files)")
$summaryLines.Add("- **Proof Dir:** $proofDir")
$summaryLines.Add('')
$summaryLines.Add('## Checks')
$summaryLines.Add('| Group | Check | Status | Detail |')
$summaryLines.Add('|---|---|---|---|')
foreach ($c in $checks) {
    $safeDetail = ($c.detail -replace '\|', '/').Replace("`n", ' ').Replace("`r", '')
    if ($safeDetail.Length -gt 140) { $safeDetail = $safeDetail.Substring(0, 140) + '...' }
    $summaryLines.Add("| $($c.group) | $($c.name) | **$($c.status)** | $safeDetail |")
}
$summaryLines.Add('')
$summaryLines.Add('## Android JUnit Breakdown')
foreach ($jr in $junitRows) { $summaryLines.Add($jr) }
$summaryLines.Add('')
$summaryLines.Add('## Built APKs')
foreach ($ai in $apkInfo) { $summaryLines.Add($ai) }
$summaryLines.Add('')
$summaryLines.Add('## Screenshots Captured')
if ($screenshots.Count -eq 0) {
    $summaryLines.Add('- None captured')
} else {
    foreach ($sc in $screenshots) { $summaryLines.Add("- ``$($sc.file)`` - $($sc.label) ($($sc.bytes) B)") }
}
$summaryLines.Add('')
$summaryLines.Add('## Manual / External Items Not Covered Here')
$summaryLines.Add('- Real physical ESP32-S3-N16R8 flash & motor/rail/pen bench run (`pio run -t upload`).')
$summaryLines.Add('- Physical phone CameraX + ZXing-C++ `res.position` rotation test in portrait/landscape.')
$summaryLines.Add('- Signed release APK install & launch smoke test on physical phone.')

$summaryPath = Join-Path $proofDir 'SUMMARY.md'
[System.IO.File]::WriteAllLines($summaryPath, $summaryLines, $utf8NoBom)

$manifest = [ordered]@{
    timestamp   = $stamp
    branch      = $branch
    head        = $head
    dirtyCount  = $dirtyLines.Count
    passed      = $script:pass
    failed      = $script:fail
    skipped     = $script:skip
    checks      = $checks
    screenshots = $screenshots
    junit       = $junitRows
    apks        = $apkInfo
}
[System.IO.File]::WriteAllText((Join-Path $proofDir 'proof-manifest.json'), ($manifest | ConvertTo-Json -Depth 6), $utf8NoBom)

Write-Host ''
Get-Content -LiteralPath $summaryPath
Write-Host ''
Write-Host "AI Summary saved to: $summaryPath"
exit $(if ($script:fail -eq 0) { 0 } else { 1 })
