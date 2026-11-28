<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Controlled Build Verification, Gate B & Three-Family Physical Evidence Log.
-->
# FamilyGuard™ v3.1 — Gate B & Three-Family Physical Evidence Log

**Release Line:** `FamilyGuard™ v3.1` (`com.familyguard.app`, `versionName = "3.1.0"`, `versionCode = 7`)  
**Gate:** Controlled Build Verification (`G0`–`G7`) & Gate B — Android Integration, Signing Continuity & Physical Two-Phone / Three-Family Validation  
**Current Status:** **G0 Audit PASS · G1–G2 & G6 BLOCKED · G3–G5 NOT RUN · G7 BLOCKED** *(Container lacks JDK, Gradle, Android SDK, and physical ADB devices; run `.github/workflows/android-gate-b-certification.yml` in `verify_only` mode first without modifying `public/downloads/apk-manifest.json`)*  
**Evidence Standard:** `PASS / FAIL / NOT RUN / BLOCKED / SIMULATION ONLY` — never mark `PASS` without exact command/procedure, environment, exit code/result, timestamp, and retained artifact path.

---

## 0. Recorded Phase 0 (`G0 — Audit`) Verified Repository & Environment Facts (2026-11-28 UTC)

| Audit Area | Verified Repository / Container Fact | Status |
| :--- | :--- | :---: |
| **Active Gradle Modules** | `android/settings.gradle.kts` includes ONLY `:core-model` and `:app` (`FAIL_ON_PROJECT_REPOS`). Legacy `:app-parent` and `:app-child` are excluded and untouched. | **PASS** |
| **Application Identity** | `android/app/build.gradle.kts`: `namespace/applicationId = "com.familyguard.app"`, `versionName = "3.1.0"`, `versionCode = 7`, `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`, AGP `8.7.2`, Kotlin `2.0.21`, Java `17`. | **PASS** |
| **Role Launcher & Isolation** | `MainActivity.kt` routes `AppRole.UNSELECTED` → `RoleSelectionScreen`, `PARENT` → `ParentAppRoot`, `CHILD` → `ChildAppRoot` via `AppRoleStore` (`fg_v30_role_lock`). `AndroidManifest.xml` enforces `allowBackup="false"` and registers all Child enforcement services/receivers. | **PASS** |
| **Unit Test Source Sets** | **10 Kotlin unit test suites** confirmed under `android/core-model/src/test/java/com/familyguard/core/offline/` (`V21Security`, `V30P0`, `V30P1P2`, `V31`, `Phase4`–`Phase9`). | **PASS** |
| **Gradle Wrapper Status** | `android/gradle/wrapper/gradle-wrapper.properties` targets `gradle-8.9-bin.zip`, **but `gradlew`, `gradlew.bat`, and `gradle-wrapper.jar` are absent**. CI provisions Gradle `8.9` explicitly without fabricating wrapper binaries. | **PASS (Noted)** |
| **Container Toolchain** | `Linux 4.19.0-gvisor x86_64`, Node `v22.23.5`, Firebase CLI `15.36.0`, **NO `java`, NO `gradle`, NO `ANDROID_HOME`**, `NO_GIT_REPO`. Native Android execution must run in GitHub Actions (`ubuntu-latest`). | **BLOCKED (Sandbox)** |
| **Public Portal Quarantine** | `public/downloads/apk-manifest.json` remains `QUARANTINED_UNVERIFIED` (`artifacts: []`). Mode A (`verify_only`) never touches `public/downloads/`. | **PASS** |

---

## 1. Exit-Gate Matrix (`G0`–`G7`)

| Gate | Acceptance Criteria | Current Status | Promotion Rule |
| :---: | :--- | :---: | :--- |
| **G0 — Audit** | Active modules, app identity, role routing, wrapper status & toolchain constraints documented | **PASS** | Verified read-only before code changes |
| **G1 — Toolchain** | Clean reproducible JDK 17 / Gradle 8.9 / Android SDK 35 CI runner (`ubuntu-latest`) | **BLOCKED** | Capture `java -version`, `gradle --version`, `sdkmanager --list_installed`, runner image |
| **G2 — Debug Build** | `:core-model:testDebugUnitTest`, `:app:verifyNoMocksInRelease`, `:app:assembleDebug` pass (`verify_only`) | **BLOCKED** | Retain raw logs, JUnit XML counts, `aapt2` metadata & debug APK SHA-256 artifact |
| **G3 — APK Install** | Same debug APK installs (`adb install -r`) and launches in Parent & Child roles (`PHY-01`–`PHY-02`) | **NOT RUN** | Zero critical startup/role-routing failures |
| **G4 — Family Isolation** | Three separate guardian accounts/families (A, B, C) operate independently; cross-family denied (`PHY-03`–`PHY-06`) | **NOT RUN** | All required tests PASS with retained evidence |
| **G5 — Regression** | Pairing, offline enforcement/LAN sync, revocation, reboot recovery & emergency access (`PHY-07`–`PHY-09`, `GB-ONB-004`–`GB-LAN-009`) | **NOT RUN** | Zero open P0/Critical/High regressions |
| **G6 — Signing Continuity** | Original v3.0 cert (`52a4917c...`) inspected & matched; Mode B `release_signed` passes alignment/integrity/continuity | **BLOCKED (`DEF-001`)** | Hard-stop on any mismatch; `d345062c...` rejected |
| **G7 — Public Release Decision** | All physical-device tests satisfactory & evidence reviewed | **BLOCKED** | Separate explicit user approval required before public distribution |

---

## 2. Test Environment Metadata (Fill During Execution)

| Field | Captured Value |
| :--- | :--- |
| **Operator Name / Role** | `TBD` |
| **Execution Date (UTC)** | `TBD` |
| **CI Runner OS / Image & Git Commit** | `TBD` |
| **Java / Gradle / Android SDK Versions** | `TBD` |
| **Phone A (Parent Mode) Model & Android OS/API** | `TBD` |
| **Phone B (Child Mode) Model & Android OS/API** | `TBD` |
| **Mode A Debug APK SHA-256 (`verify_only` artifact)** | `TBD (artifacts/debug-build/familyguard-v3.1-unified-debug.apk)` |
| **Three-Family Guardian Accounts (A / B / C)** | `TBD (3 separate guardian UIDs — never 1 UID for 3 families)` |
| **Mode B Verified Release APK SHA-256 (`release_signed`)** | `TBD (BLOCKED until G6 continuity match)` |
| **Verified Signing Cert SHA-256 (`apksigner`)** | `TBD (must equal 52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7)` |

---

## 3. Gate B Core Regression Evidence Table (`GB-BUILD-001`–`GB-LAN-009`)

| Req ID | Test ID | Priority | Procedure / Command | Environment | Result | Exit Code / Timestamp | Artifact / Evidence Path | Regression Area & Notes |
| :---: | :--- | :---: | :--- | :--- | :---: | :--- | :--- | :--- |
| **R-10** | `GB-BUILD-001` | **P0** | Mode A (`verify_only`): `./scripts/verify-android-debug.sh` (`:core-model:testDebugUnitTest`, `:app:verifyNoMocksInRelease`, `:app:assembleDebug`) | GitHub Actions `ubuntu-latest` | **BLOCKED** | `N/A` | `artifacts/debug-build/...` | Closes `DEF-008`; does NOT modify `public/downloads/` |
| **R-10** | `GB-SIGN-002` | **P0** | Mode B (`release_signed`): `./scripts/certify-android-release.sh` (`unzip -tq`, `zipalign -c -v 4`, `apksigner` hard-stop match vs `52a4917c...`) | GitHub Actions `release_signed` | **BLOCKED** | `N/A` | `public/downloads/apk-manifest.json` | Closes `DEF-001` (stale `d345062c...` rejected) |
| **R-10** | `GB-UPG-003` | **P0** | In-place `adb install -r` of release-signed v3.1 APK (`versionCode=7`) over installed v3.0 APK (`versionCode=6`) without uninstalling | Physical Phone (Android 10+) | **NOT RUN** | `N/A` | `TBD` | Verifies signing continuity & grandfathered v3.0 family access |
| **R-01** | `GB-ONB-004` | **P0** | Independent Parent Mode sign-up, email verification, Console-seeded `FG31-` invite claim, initial child creation (Web Console offline) | Phone A (Parent Mode) + Live `steam-tine-083d0` | **NOT RUN** | `N/A` | `TBD` | Independent mobile Parent onboarding (`R-01`, `R-15`) |
| **R-04** | `GB-PIN-005` | **P0** | Offline `FGUNLOCK1:` ECDSA P-256 unlock token (`PAUSE_VPN`) on Airplane-Mode Phone B; verify replay & wrong-action denial + PIN change | Phone A + Offline Phone B | **NOT RUN** | `N/A` | `TBD` | Guardian PIN isolation & offline Child override (`R-04`) |
| **R-05** | `GB-CHD-006` | **P0** | Multi-child add/edit/archive online & offline (`Pending Cloud Sync`), reconnect reconciliation, Parent restart roster hydration | Phone A (Parent Mode) | **NOT RUN** | `N/A` | `TBD` | `DurableOutboxQueue` convergence without duplicate children (`R-05`) |
| **R-06** | `GB-PAIR-007` | **P0** | `FGCHILD31:` QR issue → Cancel test → Reissue → Scan on Phone B → Verify no numeric cloud fallback → Revoke device | Phone A + Phone B | **NOT RUN** | `N/A` | `TBD` | High-entropy QR pairing & immediate revocation cutoff (`R-06`) |
| **R-08** | `GB-ENF-008` | **P0** | 6-state OS permission matrix, app usage limit / `LockOverlayActivity` (with Emergency Call), Instant Lock/Unlock, Local VPN DNS filter (zero MitM), monotonic policy rollback, reboot recovery (`BootCompletedReceiver`) | Phone A + Phone B | **NOT RUN** | `N/A` | `TBD` | v3.0 core enforcement & boot recovery regression (`R-08`) |
| **R-09** | `GB-LAN-009` | **P0** | Internet-offline two-phone sync over `_familyguard._tcp.` port `8765` (AES-256-GCM), tamper/replay rejection, last-known-valid enforcement, reconnect recovery | Phone A + Phone B (Same Wi-Fi/Hotspot, No Internet) | **NOT RUN** | `N/A` | `TBD` | Offline & encrypted local LAN v3.0 regression (`R-09`) |

---

## 4. Three-Family Physical Validation Table (`PHY-01`–`PHY-09` — Stage 5)

> **Mandatory Ownership Rule:** Use **three separate guardian accounts** for Families A, B, and C. Do **not** simulate three families using one guardian UID because the frozen architecture maps one primary guardian UID to one family workspace.

| Gate | Test ID | Procedure | Expected Evidence | Result | Timestamp (UTC) | Artifact / Notes |
| :---: | :--- | :--- | :--- | :---: | :--- | :--- |
| **G3** | `PHY-01` | Install the same debug APK (`adb install -r`) on at least two physical Android phones. | APK SHA-256 on both devices; install/launch result; device metadata. | **NOT RUN** | `N/A` | `TBD` |
| **G3** | `PHY-02` | Select Parent Mode on Phone A and Child Mode on Phone B. | Role routing works; no crash; selected role persists as designed. | **NOT RUN** | `N/A` | `TBD` |
| **G4** | `PHY-03` | Register three separate guardian accounts and create Families A, B, and C. | Three distinct guardian UIDs, family IDs, and `workspaceType` values; no account collision. | **NOT RUN** | `N/A` | `TBD` |
| **G4** | `PHY-04` | Pair a child device to each family using the approved high-entropy `FGCHILD31` QR flow. | Pairing succeeds only for the intended family; record device IDs and pairing audit evidence. | **NOT RUN** | `N/A` | `TBD` |
| **G4** | `PHY-05` | Change a policy in Family A. | Only Family A receives the policy update; Families B and C remain unchanged. | **NOT RUN** | `N/A` | `TBD` |
| **G4** | `PHY-06` | Attempt cross-family reads/writes for children, devices, policies, members, feedback, and diagnostics. | All unauthorized access is denied; retain security/emulator logs and app-visible results. | **NOT RUN** | `N/A` | `TBD` |
| **G5** | `PHY-07` | Disconnect Family B device from internet, perform supported offline actions, reconnect. | Offline state remains enforceable and reconciles without duplicate or cross-family records. | **NOT RUN** | `N/A` | `TBD` |
| **G5** | `PHY-08` | Revoke Family C device. | Revocation takes effect immediately for C; Families A and B remain operational. | **NOT RUN** | `N/A` | `TBD` |
| **G5** | `PHY-09` | Restart parent/child apps and reboot child devices. | Family/role state and policy enforcement recover without data crossover. | **NOT RUN** | `N/A` | `TBD` |

---

## 5. Gate B & `G7` Promotion Sign-Off

Gate B may be promoted from **BLOCKED / NOT RUN** to **GO** **only** when:
1. Every row `GB-BUILD-001` through `GB-LAN-009` and `PHY-01` through `PHY-09` is recorded as **PASS** with captured command/procedure, environment, exit code/timestamp, and artifact path.
2. `DEF-008` and `DEF-001` in `/docs/DEFECT_REGISTER_v3.1.md` are closed with verified `apksigner` SHA-256 continuity match (`52a4917c...`) and `public/downloads/apk-manifest.json` reports `"verificationStatus": "VERIFIED"`.
3. Zero P0 or Critical/High regressions remain open and explicit release-owner approval (`G7`) is recorded.
