# Security Threat Model & Future Roadmap (`PROTOCOL v2`)

## 1. Active `PROTOCOL v2` Threat Model
| Asset / Control | Implementation | Threat Mitigated |
|---|---|---|
| **Wi-Fi SoftAP** | Mandatory WPA2-PSK (`PLOTTER_SOFTAP_PASSWORD >= 8 chars`, open AP blocked by `static_assert`) | Unauthorized open wireless association on lab AP |
| **Pairing (TOFU)** | Automatic Trust-On-First-Use: unpaired ESP32 generates random 128-bit `ownerSecret[16]` -> NVS (`plt_pair`) & Android Keystore (`AES-256-GCM`) | Eliminates hardcoded shared keys & manual username/password UX |
| **Hijack Prevention** | Paired ESP32 rejects subsequent `MSG_PAIR_REQUEST` (`PAIR_ALREADY_PAIRED`, zeroed secret); owner resets via `RESET_PAIRING` or Serial `PAIR_RESET` | Rogue device claiming ownership of an already-paired plotter |
| **Mutual Auth** | `HMAC-SHA256(ownerSecret, challenge_le[8] || nonce_le[4])` verified in constant time with inline `10 s` challenge timeout | Forged commands and stale handshake capture |
| **Replay Window** | `64`-entry sliding nonce ring persisted across reconnects | Replay of valid `AUTH_HANDSHAKE` frames across sessions |
| **Brute-Force Guard** | Exponential backoff (`2^k` s) after `5` failed auth attempts (`RATE_LIMITED`) | Online challenge-response guessing |
| **Safety Override** | `EMERGENCY_STOP` permitted unauthenticated; `CLEAR_ERROR`, motion, and config require paired owner | Safety lockout if an emergency occurs when unauthenticated |
| **Data Minimization & Hygiene** | Pre-auth `GET /api/info` exposes only `{name, protocol_version, auth_required, paired}`; `CONFIG_GET` requires auth; wire loggers redact secrets as `[REDACTED]`; no unconditional secret print on Serial | Passive info leakage and log exfiltration |
| **Android Hardening** | Encrypted `KeyStore` secret, DataStore `CorruptionException` recovery, `network_security_config.xml` restricting cleartext to local lab hosts, R8 release shrinking | Plaintext preference theft and unintended cleartext egress |
| **Simulator Server** | CORS restricted to localhost origins on `:8080`; `Origin` enforced on Monitor WS `:8081` (`CSWSH` toggle for Security Lab demo) | Cross-Site WebSocket Hijacking (`CSWSH`) from malicious browser tabs |

## 2. Parked Future Security Upgrades (Out of Scope for Current HW)
- **`Ascon-AEAD128` Transport Encryption:** Encrypt and authenticate every binary `ws://` payload to defeat passive LAN eavesdropping without TLS/PKI overhead.
- **`SPAKE2+` / `Noise_XX` Key Exchange:** Password-authenticated ephemeral key exchange for zero-knowledge multi-user provisioning.
- **Hardware Root of Trust (`ESP32-S3`):** Enable **Secure Boot V2**, **eFuse Flash Encryption (`XTS-AES`)**, and `RSA_DS` peripheral.
- **`Ed25519` `.plt` Signing:** Cryptographically sign offline `.plt` jobs before LittleFS upload so only trusted jobs execute offline.