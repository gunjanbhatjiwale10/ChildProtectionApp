<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Gate B Workstation & Physical Two-Phone Acceptance Evidence Log Template.
-->
# FamilyGuard™ v3.1 — Gate B Workstation & Physical Two-Phone Evidence Log

**Release Line:** `FamilyGuard™ v3.1` (`com.familyguard.app`, `versionName = "3.1.0"`, `versionCode = 7`)  
**Gate:** Gate B — Android Integration, Signing Continuity & Physical Device Validation  
**Current Gate B Status:** **BLOCKED / NOT RUN** *(Requires Android SDK/Gradle workstation + 2 physical Android devices; container has no Gradle, Android SDK, or physical ADB devices)*  
**Evidence Standard:** Sprint Plan Section 5 (`PASS / FAIL / NOT RUN / BLOCKED / SIMULATION ONLY` — never mark `PASS` without exact command/procedure, environment, exit code/result, timestamp, and retained artifact path).

---

## 1. Test Environment Metadata (Fill Before Executing Gate B)

| Field | Captured Value |
| :--- | :--- |
| **Operator Name / Role** | `TBD` |
| **Execution Date (UTC)** | `TBD` |
| **Workstation OS & Kernel** | `TBD` |
| **Java / Gradle / Android SDK Versions** | `TBD` |
| **Phone A (Parent Mode) Model & Android Version** | `TBD` |
| **Phone B (Child Mode) Model & Android Version** | `TBD` |
| **Built Unified APK SHA-256** | `TBD (from scripts/certify-android-release.sh)` |
| **Verified Signing Cert SHA-256 (`apksigner`)** | `TBD (must equal 52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7)` |
| **Gate B Automation Log Path** | `TBD (artifacts/gate-b-logs/gate-b-cert-<UTC>.log)` |

---

## 2. Gate B Traceable Evidence Table (`R-01`, `R-04`, `R-05`, `R-06`, `R-08`, `R-09`, `R-10`)

| Req ID | Test ID | Priority | Procedure / Command | Environment | Result | Exit Code / Timestamp | Artifact / Evidence Path | Regression Area & Notes |
| :---: | :--- | :---: | :--- | :--- | :---: | :--- | :--- | :--- |
| **R-10** | `GB-BUILD-001` | **P0** | `./scripts/certify-android-release.sh` (`:core-model:testDebugUnitTest`, `:app:verifyNoMocksInRelease`, `:app:assembleRelease`) | Android SDK/Gradle Workstation | **BLOCKED** | `N/A` | `artifacts/gate-b-logs/...` | Unified `:app` + `:core-model` build & all 10 Kotlin test suites |
| **R-10** | `GB-SIGN-002` | **P0** | `unzip -tq`, `zipalign -c -v 4`, `apksigner verify --verbose --print-certs` + strict compare vs v3.0 continuity cert (`52a4917c...`) | Android SDK/Gradle Workstation | **BLOCKED** | `N/A` | `public/downloads/apk-manifest.json` | Resolves `DEF-001` (stale `d345062c...` manifest quarantine) |
| **R-10** | `GB-UPG-003` | **P0** | In-place `adb install -r` of v3.1 APK (`versionCode=7`) over installed v3.0 APK (`versionCode=6`) without uninstalling | Physical Phone (Android 10+) | **NOT RUN** | `N/A` | `TBD` | Verifies signing continuity & grandfathered v3.0 family access |
| **R-01** | `GB-ONB-004` | **P0** | Independent Parent Mode sign-up, email verification, Console-seeded `FG31-` invite claim, initial child creation (Web Console offline) | Phone A (Parent Mode) + Live `steam-tine-083d0` | **NOT RUN** | `N/A` | `TBD` | Independent mobile Parent onboarding (`R-01`, `R-15`) |
| **R-04** | `GB-PIN-005` | **P0** | Offline `FGUNLOCK1:` ECDSA P-256 unlock token (`PAUSE_VPN`) on Airplane-Mode Phone B; verify replay & wrong-action denial + PIN change | Phone A + Offline Phone B | **NOT RUN** | `N/A` | `TBD` | Guardian PIN isolation & offline Child override (`R-04`) |
| **R-05** | `GB-CHD-006` | **P0** | Multi-child add/edit/archive online & offline (`Pending Cloud Sync`), reconnect reconciliation, Parent restart roster hydration | Phone A (Parent Mode) | **NOT RUN** | `N/A` | `TBD` | `DurableOutboxQueue` convergence without duplicate children (`R-05`) |
| **R-06** | `GB-PAIR-007` | **P0** | `FGCHILD31:` QR issue → Cancel test → Reissue → Scan on Phone B → Verify no numeric cloud fallback → Revoke device | Phone A + Phone B | **NOT RUN** | `N/A` | `TBD` | High-entropy QR pairing & immediate revocation cutoff (`R-06`) |
| **R-08** | `GB-ENF-008` | **P0** | 6-state OS permission matrix, app usage limit / `LockOverlayActivity` (with Emergency Call), Instant Lock/Unlock, Local VPN DNS filter (zero MitM), monotonic policy rollback, reboot recovery (`BootCompletedReceiver`) | Phone A + Phone B | **NOT RUN** | `N/A` | `TBD` | v3.0 core enforcement & boot recovery regression (`R-08`) |
| **R-09** | `GB-LAN-009` | **P0** | Internet-offline two-phone sync over `_familyguard._tcp.` port `8765` (AES-256-GCM), tamper/replay rejection, last-known-valid enforcement, reconnect recovery | Phone A + Phone B (Same Wi-Fi/Hotspot, No Internet) | **NOT RUN** | `N/A` | `TBD` | Offline & encrypted local LAN v3.0 regression (`R-09`) |

---

## 3. Gate B Promotion Sign-Off

Gate B may be promoted from **BLOCKED / NOT RUN** to **GO** **only** when:
1. Every row `GB-BUILD-001` through `GB-LAN-009` is recorded as **PASS** with captured command/procedure, environment, exit code/timestamp, and artifact path.
2. `DEF-001` in `/docs/DEFECT_REGISTER_v3.1.md` is closed with verified `apksigner` SHA-256 continuity match and `public/downloads/apk-manifest.json` reports `"verificationStatus": "VERIFIED"`.
3. Zero P0 or Critical/High regressions remain open.
