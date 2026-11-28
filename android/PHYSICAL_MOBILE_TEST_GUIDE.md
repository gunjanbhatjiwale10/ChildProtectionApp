<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Unified Single-APK Physical Two-Phone Test Guide.
-->
# FamilyGuard™ v3.1 — Unified Physical Two-Phone Test Guide

This guide covers building, verifying, installing, and testing the **unified single Android APK** (`com.familyguard.app`, active Gradle modules `:app` and `:core-model`, `versionName = "3.1.0"`, `versionCode = 7`) on **two physical Android phones** (Phone A in **Parent Mode** and Phone B in **Child Mode**).

> **Architecture Note:** Legacy standalone modules (`app-parent` and `app-child`) are **excluded** from `android/settings.gradle.kts` and are **not** built or shipped in v3.1. Install the single unified APK `familyguard-v3.1-unified-release.apk` on **both** phones and choose **Parent Mode** or **Child Mode** on first launch.

---

## 1. Build & Certify the Unified Release APK (Android SDK/Gradle Workstation)

Run the turnkey Gate B certification script from the repository root:

```bash
./scripts/certify-android-release.sh
```

To compare against an independently retained v3.0 release APK file directly:

```bash
V30_REFERENCE_APK=/path/to/familyguard-v3.0-unified-release.apk ./scripts/certify-android-release.sh
```

The script automatically executes and logs:
1. `:core-model:testDebugUnitTest` (all 10 Kotlin unit test suites)
2. `:app:verifyNoMocksInRelease` (`FG30-FR-001` zero-mocks release guard)
3. `:app:assembleRelease` (signed unified `com.familyguard.app` v3.1.0, `versionCode = 7`)
4. `unzip -tq`, `zipalign -c -v 4`, and `apksigner verify --verbose --print-certs`
5. Strict SHA-256 signing certificate continuity comparison against `52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7` (aborts without publishing on mismatch)
6. Publishes `public/downloads/familyguard-v3.1-unified-release.apk` and updates `public/downloads/apk-manifest.json` (`verificationStatus: "VERIFIED"`).

### Install via ADB on Both Physical Phones

```bash
adb -s <PHONE_A_PARENT_SERIAL> install -r public/downloads/familyguard-v3.1-unified-release.apk
adb -s <PHONE_B_CHILD_SERIAL>  install -r public/downloads/familyguard-v3.1-unified-release.apk
```

*(For an in-place v3.0 → v3.1 upgrade check, install directly over an existing v3.0 `com.familyguard.app` installation without uninstalling first; Android will accept the upgrade only if the continuity certificate matches.)*

---

## 2. Two-Phone Physical Acceptance Procedures (Record Results in `docs/GATE_B_PHYSICAL_TEST_LOG_v3.1.md`)

### Test 1 (`R-01`, `R-15`): Independent Parent Mode Onboarding (Web Console Offline)
1. Ensure the Optional Companion Web Console is **not** used.
2. Launch **FamilyGuard™** on Phone A → select **Parent Mode**.
3. Complete **Create Account** (Email/Password), verify email address via Firebase Auth verification link, enter a valid Console-seeded `FG31-XXXX-XXXX-XXXX` pilot invitation code, and create the initial child profile (selecting a specific `ageBand`).
4. **Expected:** Atomic family creation succeeds on Phone A alone; selected `ageBand` persists exactly across app restarts; Parent Mode never launches Child enforcement services (`GuardianMonitorService` / `VpnFilterService`).

### Test 2 (`R-06`): High-Entropy `FGCHILD31:` QR Cloud Pairing, Cancel & Reissue (Numeric Cloud Fallback Disabled)
1. On Phone A (**Devices** tab), generate a **`FGCHILD31:` QR pairing session** (256-bit secret, 15-minute expiry; confirm no 6-digit numeric cloud pairing code is shown).
2. Tap **Cancel Session** and attempt to scan the cancelled QR on Phone B (**Child Mode**): **Expected:** Claim rejected cleanly.
3. Issue a fresh **`FGCHILD31:` QR** on Phone A and scan it on Phone B (**Child Mode**).
4. **Expected:** Phone B binds cleanly via isolated Firebase Anonymous Auth UID, transitions to the Child Dashboard, and reports live device health. Re-scanning the already-claimed QR on a third device is rejected.

### Test 3 (`R-08`): Truthful 6-State Android OS Permissions on Child Phone (Phone B)
On Phone B (**Device Status** → *Required Android Permissions*), verify each state reports truthfully before and after granting:
1. **Usage Access (`PACKAGE_USAGE_STATS`)**
2. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)**
3. **Local VPN Web Shield (`VpnService`)**
4. **Notifications (`POST_NOTIFICATIONS`)**
5. **Battery Optimization Exemption (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)**
6. **Camera (`CAMERA`, required for QR scanning)**

Confirm Phone A displays the matching 6-state matrix after sync.

### Test 4 (`R-04`): Guardian PIN Isolation & Offline `FGUNLOCK1:` One-Time Child Unlock
1. Verify on Phone B (Child Mode) that no Guardian PIN hash is stored in Child local storage or readable from Firestore.
2. Disconnect Phone B from Wi-Fi and mobile data (Airplane Mode).
3. On Phone A (Parent Mode), generate a single-use ECDSA P-256 **`FGUNLOCK1:` Unlock Token** scoped to `PAUSE_VPN` (5-minute TTL).
4. Scan/apply the token on offline Phone B: **Expected:** `PAUSE_VPN` succeeds offline; attempting to reuse the same token nonce or apply it to `UNPAIR_DEVICE` is **rejected**.

### Test 5 (`R-08`): App Enforcement, Instant Lock, Local DNS/VPN & Policy Rollback
1. On Phone A (**Rules**), set a 1-minute limit or block on Chrome (`com.android.chrome`) and add a custom blocked domain (e.g., `example.org`) → **Publish Policy**.
2. On Phone B, open Chrome: **Expected:** `LockOverlayActivity` shields the app within ~2s while preserving **Emergency Call** and **Ask Parent for +15 Min**.
3. On Phone B with Local VPN Web Shield enabled: visit the blocked domain (fails via local `NXDOMAIN`; zero HTTPS MitM) while an allowed domain (`wikipedia.org`) loads normally.
4. Test **Instant Lock / Unlock**, **Extra-Time Request (+15m)**, **Policy Rollback** (monotonic `policyVersion` increments), and **Device Reboot** (`BootCompletedReceiver` restores monitoring).

### Test 6 (`R-09`): Offline Queue Reconciliation & Encrypted Local LAN Sync (`_familyguard._tcp.`, Port `8765`)
1. Disconnect internet access on both phones while keeping them on the same local Wi-Fi / hotspot.
2. On Phone A, edit a child profile / rule offline: **Expected:** UI shows explicit **`Pending Cloud Sync`** (never false `Synced`).
3. Perform encrypted AES-256-GCM LAN sync over `_familyguard._tcp.` port `8765` (or `FG1:` local LAN pairing): **Expected:** Policy syncs cleanly over LAN; tampered or replayed frames are rejected; last-known-valid policy remains enforced.
4. Restore internet access on both phones: **Expected:** `DurableOutboxQueue` reconciles non-destructively without duplicating children or losing policy revisions.

### Test 7 (`R-06`, `R-08`): Synchronous Child Device Revocation
1. On Phone A (**Devices**), tap **Revoke Device** for Phone B.
2. **Expected:** Phone B immediately loses Cloud Firestore read/write access on its next request and receives `REVOKED` status.
