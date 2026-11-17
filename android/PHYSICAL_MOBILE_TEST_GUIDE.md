# FamilyGuard Offline Physical Two-Phone Test Guide

This guide explains how to build and install the **standalone offline APKs** (`app-parent` and `app-child`) onto **two physical Android phones** without running any backend server.

---

## Architecture Overview (Offline Standalone Mode)

- **Phone A (`FamilyGuard Parent`, `com.familyguard.parent`)**: Manages family profile, pairing QR/PIN, app limits, Instant Lock, and DNS domain/category rules locally. Discovers the Child phone on the same Wi-Fi/hotspot via `NsdManager` (`_familyguard._tcp.`) and pushes HMAC-SHA256-signed policies directly over port `8765` (with signed `FGP1:` Policy QR fallback if LAN is isolated).
- **Phone B (`FamilyGuard Child`, `com.familyguard.child`)**: Runs `GuardianMonitorService` (foreground `UsageStatsManager` watcher + local `OfflinePeerSyncServer` on port `8765`), `LockOverlayActivity` (Instant Lock & app limit shield), and `VpnFilterService` (local loopback UDP port `53` DNS filter with **Zero TLS/HTTPS decryption**).

---

## 1. Download or Build Both APKs

### Option A: Direct Download from the Running Web App (Fastest)
1. Open the FamilyGuard web app URL on **Phone A** and **Phone B** (or download onto your PC and transfer/ADB install).
2. On the **Mobile APKs** tab, download:
   - **`familyguard-parent-debug.apk`** -> install on **Phone A (Parent)**
   - **`familyguard-child-debug.apk`** -> install on **Phone B (Child)**
3. When prompted by Android, enable **Install unknown apps** for your browser.

### Option B: Headless CLI Build (No Android Studio Required)
```bash
./android/build-apks.sh
```

### Option C: Android Studio / Gradle CLI on Local Machine
1. Open the `/android` folder in **Android Studio** (or run `gradle :app-parent:assembleDebug :app-child:assembleDebug` inside `android/`).
2. Install onto connected phones via USB Debugging:
```bash
adb -s <PARENT_PHONE_SERIAL> install -r app-parent/build/outputs/apk/debug/app-parent-debug.apk
adb -s <CHILD_PHONE_SERIAL>  install -r app-child/build/outputs/apk/debug/app-child-debug.apk
```

---

## 2. Two-Phone Physical MVP Test Plan

Connect **both phones to the same Wi-Fi network** (or turn on Phone A's mobile hotspot and connect Phone B to it).

### Test 1: Offline Pairing (QR or 6-Digit PIN)
1. Open **FamilyGuard Parent** on Phone A -> tap the **Devices** tab.
2. Open **FamilyGuard Child** on Phone B -> tap **Scan Parent Pairing QR** and scan the QR shown on Phone A (or type the **6-digit code** displayed on Phone A).
3. **Expected:** Phone B transitions to the Child Dashboard and displays `LAN Peer Endpoint: <Child_IP>:8765`.
4. On Phone A (**Devices** tab), tap the discovered Child device (or enter the Child IP shown on Phone B) and tap **Connect & Sync**.
5. **Expected:** Parent shows `Enforced` status chip and pulls initial device health & battery telemetry.

### Test 2: Grant Required OS Permissions on Child Phone (Phone B)
On Phone B (**Device Status** tab -> *Required Android Permissions*):
1. **Usage Access (`PACKAGE_USAGE_STATS`)**: Tap *Open Usage Settings* -> enable **FamilyGuard Child**.
2. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)**: Tap *Grant Overlay* -> enable **FamilyGuard Child**.
3. **Local VPN Web Shield (`VpnService`)**: Tap *Enable VPN* -> accept the Android VPN connection dialog.
4. **Notifications (`POST_NOTIFICATIONS`)**: Tap *Allow Notifications* -> allow so background monitoring stays alive.

Confirm on Phone A (**Home** tab -> tap **Sync Now**) that all 3 permission rows show `GRANTED`.

### Test 3: App Usage Limit & Instant App Block (`LockOverlayActivity`)
1. On Phone A (**Rules** tab), find **Chrome Browser** (`com.android.chrome`) or **YouTube** (`com.google.android.youtube`).
2. Tap **1m Test** (or **Block**) -> tap **Push via Wi-Fi** (or use **Policy QR** -> scan from Phone B if testing offline without Wi-Fi).
3. On Phone B, open Chrome or YouTube.
4. **Expected:** Within ~2 seconds (immediately if blocked, or after 1 min used if `1m Test`), `LockOverlayActivity` opens over the app with **"Ask Parent for +15 Min"**, **"Return to Home Screen"**, and **"Emergency Call"**.
5. Optional Bonus Time Flow: Tap **Ask Parent for +15 Min** on Phone B -> on Phone A open **Requests** tab -> tap **Pull from Child** -> tap **Approve +15m** -> Chrome/YouTube becomes accessible again on Phone B.

### Test 4: Guardian Instant Lock
1. On Phone A (**Home** tab), tap **Lock Child Phone Instantly**.
2. **Expected:** Phone B locks within ~2 seconds (`Device Locked`), preventing opening apps while preserving **Emergency Call**.
3. On Phone A (**Home** tab), tap **Unlock Child Phone Now**.
4. **Expected:** Phone B automatically dismisses the lock screen within ~2 seconds.

### Test 5: Local VPN DNS Web Shield (Zero TLS Decryption)
1. Ensure **Local VPN Web Shield** is active on Phone B (key/VPN icon in status bar) and enabled in Phone A **Rules**.
2. On Phone A (**Rules** tab -> *Custom Blocked Domains*), add a test domain (e.g., `reddit.com`; `tiktok.com` is already blocked by default) -> tap **Push via Wi-Fi**.
3. On Phone B Chrome browser:
   - Visit `https://tiktok.com` (or `https://reddit.com`): **Expected:** Fails to resolve (`NXDOMAIN` synthesized locally; page cannot load).
   - Visit `https://wikipedia.org`: **Expected:** Loads normally via protected upstream DNS forwarding (`1.1.1.1:53`) with zero HTTPS decryption.
4. On Phone A (**Home** tab), tap **Sync Now** and open **Settings** -> inspect live DNS blocked counter and blocked domain log.
