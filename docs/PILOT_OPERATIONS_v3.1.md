<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Multi-Family Pilot Operations & Zero-Cost Starter Tier Runbook.
-->
# FamilyGuard™ v3.1 — Pilot Operations & Support Runbook

**Owner & Rights Holder:** Gunjan Bhatjiwale  
**Firebase Project:** `steam-tine-083d0`  
**Firestore Database:** `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`  
**Release Artifact:** `com.familyguard.app` · `v3.1.0` (`versionCode = 7`)  
**Continuity Signing Certificate SHA-256:** `52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7`

---

## 1. Zero-Cost Firebase Starter Tier Prerequisites (One-Time Console Check)

1. **Firebase Authentication → Sign-in method:**
   - Enable **Email/Password** (required for Independent Parent Mode mobile sign-up/sign-in & password reset).
   - Enable **Anonymous** (required for isolated Child Device UID binding during `FGCHILD31` pairing claim).
   - Enable **Google** (optional for Web Companion Console sign-in).
2. **Firestore Security Rules:**
   - Review `/firestore.rules` in Firebase Console → Firestore Database → Rules before enrolling external pilot families.
   - Verify no Firebase Storage bucket, Cloud Functions, or Blaze billing triggers are enabled.
3. **Collection-Group Indexes (for Support Triage):**
   - When opening **Support Triage** for the first time, Firestore automatically serves `collectionGroup('feedback')` and `collectionGroup('diagnosticReports')` queries. If a composite index link appears in browser DevTools, create it once in Firebase Console (free on Starter Tier).

---

## 2. Managing Support Triage Administrators (`platformAdmin/{uid}`)

Client code **cannot** create, edit, or delete `/platformAdmin/{uid}` documents (`allow create, update, delete: if false;`).

- **Bootstrapped Owner:** `gunjan.bhatjiwale@gmail.com` (verified email) is recognized automatically by `isPlatformAdmin()`.
- **Adding a Secondary Support Admin:**
  1. Have the administrator sign in and verify their email address.
  2. Copy their Firebase Auth UID from Firebase Console → Authentication → Users.
  3. In Firestore Database → Data, create document `/platformAdmin/{theirUid}` with:
     ```json
     {
       "active": true,
       "role": "SUPPORT_ADMIN",
       "displayName": "Support Operator Name"
     }
     ```
  4. To revoke access immediately, set `"active": false` or delete the document.

---

## 3. Provisioning & Distributing the 100-Family Pilot Invitations (FR-02)

1. Sign in as a verified Support Admin and open **Support Triage → Pilot Invitations**.
2. Choose quantity (1–25 per batch; total active `AVAILABLE + CLAIMED` slots are capped at **100**), cohort label (e.g., `pilot-wave-1`), and expiry window (e.g., `30` days).
3. Click **Generate Invite Codes**.
   - The console generates high-entropy codes (`FG31-XXXX-XXXX-XXXX`), computes `SHA-256("FG31_PILOT_INVITE:" + normalizedCode)`, derives deterministic doc ID `inv_<first24Hex>`, and stores **only the hash** in `pilotInvitations/{docId}`.
4. Immediately click **Download Plaintext CSV** or copy individual codes for private distribution (plaintext is never stored in Firestore).
5. Unused codes can be revoked at any time (`AVAILABLE -> REVOKED`), freeing that slot back into the 100-family cap.
6. **Existing v3.0 Families (Grandfathered):** Any guardian whose family already exists in Firestore from v3.0 signs in normally on v3.1 without entering an invite code.

---

## 4. Privacy, 90-Day Diagnostic Retention & Deletion Policy (FR-12, FR-15)

- **Data Minimization:** Child devices never upload page content, messages, photos, keystrokes, or HTTPS decrypted traffic.
- **Opt-In Diagnostics:** Disabled by default on every feedback submission. Parents inspect the exact redacted payload preview before consenting. Automated scrubbers strip emails, Bearer/JWT tokens, URLs, 32+ char hex secrets, and credential/PIN pairs.
- **90-Day Retention:** Each `diagnosticReports/{reportId}` document stamps `retentionUntil = createdAt + 90 days`. On Starter Tier (zero Cloud Functions), Support Admins periodically prune expired diagnostic documents via Firestore TTL policy on field `retentionUntil` (supported natively in Firestore at zero function cost) or manual Support cleanup.
- **Verifiable Family Deletion:** Guardians can export a secret-scrubbed JSON bundle and permanently delete their family workspace and all subcollections (`children`, `devices`, `deviceAuth`, `policies`, `pairingSessions`, `requests`, `telemetry`, `syncCursors`, `members`, `feedback`, `diagnosticReports`, `auditLogs`, and root `families/{familyId}`) from either Parent Mode or the Companion Web Console.

---

## 5. Multi-Family Isolation & Release Acceptance Checklist

Before inviting external families, execute all 5 physical checks:
1. **In-Place Upgrade:** Install `familyguard-v3.1-unified-release.apk` over v3.0.0 on an existing phone; confirm signing cert continuity (`52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7`) and grandfathered family access.
2. **Independent Mobile Onboarding:** On a fresh Parent phone, complete Sign-Up → Verify Email → Pilot Invite Code claim → Child Profile creation with zero Web Console usage.
3. **Pairing & 6-State Permissions:** Issue `FGCHILD31` QR + test Cancel Session, then issue a second QR, scan on Child phone, and verify all 6 Android permission states report truthfully.
4. **Three-Family Isolation:** Enroll Family A and Family B with distinct invite codes; confirm Family A cannot read/mutate Family B's children, devices, policies, or feedback, and a revoked Child phone loses Cloud access immediately.
5. **Feedback & Support Triage:** Submit feedback with opt-in diagnostics from Parent Mode, inspect the scrubbed payload in **Support Triage**, update status to `UNDER_REVIEW`, verify the parent sees the status update and `SUPPORT_ADMIN` audit entry, and export CSV/JSON.

---

## 6. Rollback Runbook

- **Rules Rollback:** Revert `/firestore.rules` from git history and deploy via Firebase Console / `DeployRules`. Because all v3.1 schema fields (`schemaVersion`, `permissions`, `deviceLabel`, `model`, `connectivity`, `feedback`, `diagnosticReports`, `members`) are strictly additive, v3.0 clients continue functioning without data loss.
- **APK Rollback:** Never downgrade `versionCode` on installed devices (Android rejects downgrades); instead ship a hotfix `versionCode = 8` signed with the same continuity keystore.
