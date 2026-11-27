# Parallel Development Guide (`android/` & `esp32/`)

This project is split so **Android** and **ESP32-S3** teams build simultaneously with zero merge conflicts.

## 1. Directory Ownership & Frozen Boundary

| Directory | Owner | Parallel Rule |
| :--- | :--- | :--- |
| `api/` | Shared (**FROZEN v1.1**) | **Do not modify without both sides agreeing.** If one side breaks, fix that side, not `api/`. |
| `esp32/` | Firmware / Hardware (Hamed) | `firmware/` (v2 PlatformIO) + `sketch_oct30a/` (v1 fallback) + `esp32/docs/` |
| `android/` | Mobile App (Amir-Hossein) | Kotlin / Compose app + `android/docs/` |
| `docs/` | Shared | System invariants & team workflow |

## 2. Git Workflow (Conflict-Free)

0. One-time local Git setup (blocks accidental pushes to `main` or frozen `api/`):
   ```powershell
   git config --local core.hooksPath .githooks
   git config --local pull.rebase true
   git config --local fetch.prune true
   git config --local push.autoSetupRemote true
   ```
1. Always branch from updated `main`:
   * Firmware: `git checkout -b esp32/<short-topic>`
   * Android:  `git checkout -b android/<short-topic>`
2. Keep each branch strictly inside its own root (`esp32/` or `android/`).
3. Sync before pushing:
   ```powershell
   git fetch origin
   git rebase origin/main
   git push -u origin <branch>
   ```
4. Merge clean commits into `main` via PR (or fast-forward merge).

## 3. Shared Integration Contract (`api/PROTOCOL_SPEC.md`)

Both sides implement **exact v1.1 binary parity**:
* **Endpoint:** `ws://<ip>:8080/ws` + health check `GET http://<ip>:8080/api/info`.
* **Default SoftAP IP:** `192.168.4.1:8080` (works 100% offline; auto-fallback if STA unavailable).
* **Golden CRC-8 Vectors (must pass unit tests on both sides):**
  * `"123456789"` -> `0xF4`
  * `MSG_CONFIG_GET`: `55 AA 05 00 3C`
  * `MSG_SYSTEM(EMERGENCY_STOP)`: `55 AA 04 02 05 00 84`
* **Backlash:** Owned exclusively by ESP32 (`backlash_mode = 1`). Android sends pure `0.01 mm` coords.
* **Motor Direction / Z-Sign:** Never hardcode flips; adjust `axis_invert_mask` (`INVERT_X/Y/Z`, `SWAP_XY`) via `MSG_CONFIG_SET`.

## 4. Independent Verification Checklists

### ESP32 Side (No Android Needed Yet)
1. Build both profiles: `pio run -e esp32-s3-core` and `pio run -e esp32-s3-full`.
2. Flash & open Serial (`115200`): confirm boot banner prints `SSID`, `WS`, `INFO`, `BOOT`, `QR`.
3. Connect PC/phone to SoftAP -> open `http://192.168.4.1:8080/api/info` -> verify JSON response.
4. Confirm coils drop LOW within `500 ms` of idle.

### Android Side (Before & After Hardware Hookup)
1. Pass all 3 CRC-8 golden vectors + round-trip codec unit tests for all 15 message types.
2. Bind OkHttp `SocketFactory` to the Wi-Fi `Network` (required for SoftAP & active TUN VPNs).
3. Verify handshake sequence against ESP32: Connect -> `MSG_CONFIG_REPORT` (`boot_id`) -> `MSG_PING`/`MSG_PONG` -> `MSG_JOG` -> `BEGIN_JOB` + `MSG_MOTION` -> `END_JOB`.