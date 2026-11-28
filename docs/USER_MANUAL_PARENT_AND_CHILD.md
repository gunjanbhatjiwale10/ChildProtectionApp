<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Parent & Child User Manual.
-->
# FamilyGuard™ v3.1 — Parent & Child User Manual

**Package:** `com.familyguard.app` (Unified Single APK for both Parent & Child Android phones)  
**Version:** `3.1.0` (`versionCode 7`)  
**Architecture:** Zero-Cost Firebase Starter Tier Cloud Sync + Encrypted AES-256-GCM Local Wi-Fi LAN Fallback

---

## 1. Before You Begin (Both Phones)

1. Download **`familyguard-v3.1-unified-release.apk`** from the **Unified APK** tab in the Companion Web Console.
2. Install the **same APK** on **Phone A (Parent / Guardian)** and **Phone B (Child)**.
   - On Android, if prompted, enable **Install unknown apps** for your browser or file manager.
3. Open **FamilyGuard™** on each phone and select its device role:
   - On **Phone A**, tap **Continue as Parent / Guardian**.
   - On **Phone B**, tap **Continue as Child Device**.
   - *Note:* Parent Mode and Child Mode keep completely separate encrypted local stores.

---

## 2. Parent / Guardian Mode User Manual (Phone A)

### 2.1 First-Time Local Onboarding
1. Enter your **Family Name** (for example, `My Family`).
2. Create a **4–6 digit Guardian PIN** (stored only in your parent-only security vault; never copied to Child phones).
3. Enter your **First Child's Name** and select their **DPDP Age Band** (`Under 9`, `9 to 12`, `13 to 15`, or `16 to 17`).
4. Review and check the **DPDP Act 2023 Verifiable Parental Consent** box, then tap **Complete Guardian Onboarding**.

### 2.2 Creating or Signing In to Your Guardian Cloud Account
Open the **Devices** tab → **Guardian Cloud Account (Independent Parent Access)**:
1. Enter your **Guardian Email** and **Password (6+ characters)**.
2. **Pilot Invitation Code (`FG31-XXXX-XXXX-XXXX`):**
   - **New v3.1 pilot families:** Enter the single-use Pilot Invitation Code provided by your pilot coordinator.
     - *For pilot administrators:* Generate up to 100 hash-only invite slots offline using `node scripts/generate-pilot-invitations.mjs --out-dir <external-folder>`, seed the hash-only JSON into Firestore's `pilotInvitations` collection, and distribute codes from the private CSV.
   - **Existing v3.0 families & allowlisted `platformAdmin/{uid}` accounts:** Leave the Pilot Invitation Code field blank.
3. Tap **Create Account** (for new accounts) or **Sign In** (for existing accounts).
4. **Verify Your Email:** Open the verification email sent to your inbox, click the link, return to the app, and tap **I Verified · Refresh**.
   - Once verified, the card shows **`CONNECTED · <email> · <Family Name> · Auto-Refresh Active`**.
   - *Tip:* If you forgot your password, tap **Forgot Password? Send Reset Email**.

### 2.3 Managing Multiple Children
- Use the **Child Switcher Bar** at the top of the screen to switch between children.
- Tap **+ Add Child** to create another child profile with its own DPDP age band, screen-time rules, and paired devices.

### 2.4 Pairing a Child Phone (15-Minute Single-Use Cloud QR — Recommended)
1. Select the child profile in the top switcher bar.
2. Go to the **Devices** tab.
3. Tap **Generate 15-Min Single-Use Child Pairing QR (FGCHILD31)**.
   - A 256-bit single-use QR code (`FGCHILD31:...`) valid for 15 minutes appears on screen.
   - You can tap **Copy FGCHILD31 Token** to share it manually or **Cancel Session** to invalidate it immediately.
4. Scan that QR code on **Phone B (Child Mode)**.
5. Once paired, Phone B appears under **Paired Cloud Devices**, showing live connectivity, enforced policy version, battery level, and the **6-State Android OS Permission Matrix** (Usage Access, Overlay, Local VPN, Battery Optimization, Accessibility, Device Admin).
   - Tap **Rename** to label the device (e.g., `Shreshth's Galaxy`).
   - Tap **Revoke / Unpair** if you ever need to disconnect the child device immediately.

> **Offline Local Wi-Fi (LAN-Only) Fallback:** If you do not have internet access, scroll to **Pair \<Child\>'s Phone (LAN / QR)** on the **Devices** tab to scan the `FG1:` QR code or enter the 6-digit **offline LAN** code while both phones are on the same Wi-Fi network. *(6-digit numeric cloud pairing is disabled for pilot security.)*

### 2.5 Home Dashboard & Quick Controls (`Home` Tab)
- **Sync Now:** Pushes any pending rule changes and pulls the latest child usage telemetry.
- **Instant Lock / Unlock:** Immediately locks or unlocks the child's device.
- **Grant Bonus Time (`+15m` / `+30m`):** Adds immediate extra screen time for today.
- **Policy History & Rollback:** View prior signed policy versions and restore any previous version as a new immutable version.

### 2.6 Configuring Rules, Bedtime, Focus Schedules & Web Shield (`Rules` Tab)
1. **Daily Screen Time Limit:** Adjust the daily total limit in minutes.
2. **Bedtime Schedule:** Enable bedtime and set separate **Weekday** and **Weekend** start/end times (`HH:mm`).
3. **Focus Schedules:** Add custom study/homework windows with specific allowed or blocked behaviors.
4. **Per-App & Category Limits:** Set daily minute limits per category or per app, or tap **Block / Unblock** on individual apps.
5. **Local VPN DNS Web Shield:**
   - Toggle **VPN Web Shield** ON to block unsafe categories (Adult, Gambling, Malware, Social Media, etc.) locally on the child device with zero TLS decryption.
   - Add domains to **Blocked Domains** (tap **Block**) or **Always Allowed Domains** (tap **Allow**).
6. Tap **Push Policy to Child** to sign the rules with your hardware-backed ECDSA P-256 key and deliver them via Cloud + LAN.
   - *Offline delivery:* Tap **Show Signed Policy QR** to display an offline `FGP1:` QR code the child phone can scan without internet.

### 2.7 Extra-Time Requests (`Requests` Tab)
- When your child requests more time on a blocked or time-limited app, the request appears in **Requests**.
- Tap **Approve** to grant extra minutes or **Reject** to deny; decisions sync automatically.

### 2.8 Security, One-Time Child Unlock Codes, Feedback & Data Rights (`Settings` Tab)
- **Guardian Security PIN:** Update your 4–6 digit PIN stored strictly in the Guardian-only vault.
- **One-Time Child Unlock Authorization (`FGUNLOCK1`):** Because Child phones never store your Guardian PIN, choose an action scope (`Any Protected Action`, `Pause VPN`, `Stop Monitor`, `Unpair Child`, or `Switch Mode`) and tap **Generate 5-Min Single-Use Unlock Code**. Scan the QR or paste the code on the Child phone—works 100% offline.
- **Feedback & Support Centre:** Submit bug reports or usability feedback directly in-app. Technical diagnostics are **opt-in**, scrubbed of secrets/emails/PINs, and previewed before submission.
- **Privacy Export & Account Deletion:** Export a secret-scrubbed Privacy JSON snapshot, delete your entire family workspace (5-stage verified deletion across all 14 cloud collections), or delete your Firebase Auth account after password re-authentication.

---

## 3. Child Device Mode User Manual (Phone B)

### 3.1 Pairing the Child Phone
1. Open **FamilyGuard™** and tap **Continue as Child Device**.
2. Tap **Scan Child Pairing QR (Cloud or LAN)** and scan the 15-minute **`FGCHILD31`** QR code shown on the Parent phone.
   - *Alternative:* Paste the copied `FGCHILD31:` (or offline `FG1:`) token into **Alternative: Paste 256-Bit Cloud Token** and tap **Claim Cloud / LAN Pairing Token**.
3. The Child phone binds using an isolated anonymous device identity—zero Guardian passwords, tokens, or PIN hashes are stored on the Child phone.

### 3.2 Granting Required Android OS Permissions
After pairing, open **Device Status / Permissions** and enable each required Android permission so protection stays active:
1. **Usage Access (`PACKAGE_USAGE_STATS`):** Allows FamilyGuard to measure daily screen time and per-app limits.
2. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`):** Displays the calm time-limit / bedtime lock overlay when limits are reached.
3. **Local VPN Web Shield (`BIND_VPN_SERVICE`):** Runs a local-only DNS filter on-device (no remote VPN servers, no traffic decryption).
4. **Ignore Battery Optimizations:** Prevents Android from pausing protection in the background.
5. **Notification Permission (Android 13+):** Keeps the protection status notification visible.
6. **Optional Device Admin / Device Owner:** Strengthens anti-tamper protection on dedicated child devices.

Once enabled, the Parent phone's **6-State Android OS Permission Matrix** updates automatically to show healthy status.

### 3.3 Everyday Use on the Child Phone
- **Dashboard / Home:** Shows remaining daily screen time, active bedtime or focus windows, and current sync status.
- **When Time Runs Out:** A full-screen lock overlay appears.
  - Tap **Ask Parent for +15 Min** to send an extra-time request directly to the Parent phone.
  - Tap **Return to Home Screen** to exit the blocked app.
  - **Emergency Call** is always available directly from the lock screen.
- **Offline Policy Updates:** If the Child phone has no internet, open **Device Status → Scan Policy QR** and scan the Parent's signed `FGP1:` QR code.

### 3.4 Protected Actions (Parent Authorization Required)
To prevent unauthorized bypass, **Pause VPN**, **Stop Monitor**, **Unpair Device**, and **Switch Device Mode** are protected:
1. On **Phone A (Parent Mode)**, go to **Settings → One-Time Child Unlock Authorization** and generate a 5-minute **`FGUNLOCK1`** QR/code.
2. On **Phone B (Child Mode)**, scan or paste that single-use code when prompted.
3. Each code expires after 5 minutes and can only be used once.

---

## 4. Troubleshooting Quick Reference

| Issue | Resolution |
| :--- | :--- |
| **Pairing QR (`FGCHILD31`) does not appear** | Ensure your Guardian email is verified (`CONNECTED` status in **Devices**), you have internet access, and at least one child profile is selected. Tap **Generate 15-Min Single-Use Child Pairing QR (FGCHILD31)** and check the status message right below the button. |
| **Where do I get a Pilot Invitation Code?** | New v3.1 pilot families receive a single-use `FG31-XXXX-XXXX-XXXX` code from the pilot administrator (generated via `node scripts/generate-pilot-invitations.mjs` and seeded in Firestore `pilotInvitations`). Existing v3.0 families and allowlisted Platform Admins leave this field blank. |
| **Child device shows `Permissions Degraded`** | Open Child Mode → **Permissions** and re-enable Usage Access, Overlay, Local VPN, and Battery Optimization exclusion. |
| **Rules not syncing while offline** | Keep both phones on the same Wi-Fi network for automatic AES-256-GCM LAN sync, or use **Rules → Show Signed Policy QR (`FGP1`)** on Parent Mode and **Scan Policy QR** on Child Mode. |
