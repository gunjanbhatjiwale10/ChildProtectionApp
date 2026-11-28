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

## 2. Managing Support Triage Administrators (`platformAdmin/{uid}` — Phase 9 UID-Only Allowlist)

Client code **cannot** list, create, edit, or delete `/platformAdmin/{uid}` documents (`allow list, create, update, delete: if false;`). **Zero hardcoded email bypasses** exist in `firestore.rules`, the Android app, or the Companion Web Console.

- **Server-Enforced Roles (`isPlatformAdmin()`):**
  - Requires a verified Firebase Auth email (`email_verified == true`) **and** a Console-provisioned document at `/platformAdmin/{uid}` with `"active": true` and `"role"` set to either `"PLATFORM_OWNER"` or `"SUPPORT_ADMIN"`.
- **One-Time Project Owner Provisioning (Required Before Opening Support Triage):**
  1. Sign in with the project owner account and verify the email address.
  2. Copy the owner's Firebase Auth UID from Firebase Console → Authentication → Users.
  3. In Firestore Database → Data (`ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`), create document `/platformAdmin/{ownerUid}`:
     ```json
     {
       "active": true,
       "role": "PLATFORM_OWNER",
       "displayName": "Project Owner"
     }
     ```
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
  4. To revoke access immediately, set `"active": false` or delete the `/platformAdmin/{theirUid}` document (takes effect on the next Firestore request).

---

## 3. Hard 100-Slot Pilot Inventory — Firebase Console Operator Runbook (FR-02, Phase 3)

### Quota & Security Model (Firebase Starter Tier — Zero Cloud Functions / Zero Embedded Admin SDK)

- **Quota Definition:** The pilot is capped at **100 total cumulative claimed family workspaces (non-reusable slots)**.
- **Server-Side Boundary (Not UI-Enforced):** `firestore.rules` sets `allow create: if false;` and `allow delete: if false;` on `/pilotInvitations/{invitationId}` for **all** client SDK users, including `platformAdmin` and the Companion Web Console. No client application can mint a 101st slot or erase a claimed slot to reuse it.
- **Role of Support Triage Console:** The **Support Triage → Pilot Inventory** view is strictly for inspecting actual provisioned slot inventory, retiring unused slots (`AVAILABLE → REVOKED` or `AVAILABLE → EXPIRED`), and exporting inventory audit CSV/JSON files.
- **Atomic Family Coupling:** Ordinary parents cannot create `/families/{familyId}` without an atomic `AVAILABLE → CLAIMED` update on an unexpired `/pilotInvitations/{invitationId}` coupled via `getAfter()` to `/guardianFamilyIndex/{uid}`, `/families/{familyId}`, and `/families/{familyId}/members/{uid}`.

### Step-by-Step Fixed 100-Slot Provisioning Procedure (Firebase Console)

1. **Generate 100 High-Entropy Codes Offline (Never Commit to Git / Never Store Plaintext in Firestore):**
   - On a secured operator workstation, run the zero-dependency offline generator targeting an external directory outside the repository:
     ```bash
     node scripts/generate-pilot-invitations.mjs --out-dir /secure/offline/fg31-pilot --count 100 --cohort pilot-wave-1 --ttl-days 90
     ```
   - The script generates **100** unique codes using alphabet `ABCDEFGHJKLMNPQRSTUVWXYZ23456789` in format `FG31-XXXX-XXXX-XXXX` (60 bits of entropy each), computing exact byte-for-byte hash parity with `src/firebase.ts` and `PilotInvitationClaimHelper.kt`:
     - Normalize: `normalized = code.trim().toUpperCase().replace(/[^A-Z0-9]/g, '')`
     - Hash: `codeHash = SHA-256("FG31_PILOT_INVITE:" + normalized)` (64 lowercase hex characters)
     - Deterministic Document ID: `docId = "inv_" + codeHash.slice(0, 24)`
   - Store `pilot-invitations-PRIVATE-distribution.csv` **once** inside an encrypted private operator vault. **Never** write plaintext codes into Firestore, source control, logs, or APK assets.
2. **Seed Exactly 100 Documents in Firebase Console → Firestore Database (`ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`):**
   - Under top-level collection `pilotInvitations`, create exactly 100 documents (`slotNumber` `1` through `100`) using each derived `docId` and the exact schema below:
     ```json
     {
       "codeHash": "<64-char-lowercase-sha256-hex>",
       "claimProof": "",
       "status": "AVAILABLE",
       "invitationVersion": 1,
       "slotNumber": 1,
       "cohortLabel": "pilot-wave-1",
       "claimedByUid": "",
       "claimedFamilyId": "",
       "expiresAt": "<Firestore Timestamp: e.g. +90 days>",
       "createdAt": "<Firestore Timestamp: seeding time>",
       "updatedAt": "<Firestore Timestamp: seeding time>"
     }
     ```
3. **Mandatory Post-Seeding Inventory Verification Checklist (Before Launching Pilot):**
   - Confirm `/pilotInvitations` document count equals **exactly `100`** in Firebase Console.
   - Open **Support Triage → Pilot Inventory** as a verified allowlisted admin and verify:
     - **Provisioned Inventory** reads `100 / 100` (with zero over-provisioned audit warning).
     - **Claimed Families** reads `0 / 100`, **Unclaimed Available** reads `100`, **Retired** reads `0`.
     - **Export Inventory JSON/CSV** and confirm `slotNumber` values `1..100` are unique and zero plaintext codes exist in any document field.
   - Verify client creation/deletion denial with the real Firebase Emulator Suite command:
     `firebase emulators:exec --only auth,firestore "npm run test:rules"`

### Revocation, Expiry & Audited Reissue Policy

- **Terminal Retirement:** Revoking (`AVAILABLE → REVOKED`) or expiring (`AVAILABLE → EXPIRED`) an unused invitation in Support Triage is permanent. Retired slots do **not** automatically become a new invitation.
- **Audited Reissue (Unused Slots Only):** If an operator must replace an unused `REVOKED` or `EXPIRED` slot without exceeding 100 total cumulative pilot families, the project owner must perform an explicit Firebase Console update/re-seed recorded in the operator audit log, **never** deleting or modifying any `CLAIMED` slot and keeping `(CLAIMED + active AVAILABLE) <= 100` and total cumulative claimed families `<= 100`.
- **Documented Exceptions (Technically Isolated; Zero External Pilot Quota Bypass):**
  - **Grandfathered v3.0 Families (`GRANDFATHERED_V30`):** Guardians with an existing pre-v3.1 family workspace sign in normally and receive a one-time `guardianFamilyIndex/{uid}` (`bootstrapMode: "GRANDFATHERED_V30"`) without claiming a pilot slot.
  - **Admin Bootstrap Internal Test Path (`INTERNAL_TEST`):** Explicitly allowlisted `platformAdmin/{uid}` accounts using `ADMIN_BOOTSTRAP` are technically restricted by `firestore.rules` to creating a single immutable `workspaceType: "INTERNAL_TEST"` workspace with no `pilotInvitationId`. External pilot workspaces (`workspaceType: "PILOT_EXTERNAL"`) can never bypass the 100-slot inventory gate, and `workspaceType` cannot be mutated after creation.

---

## 4. Privacy, Verifiable Family Closure, Account Deletion & 90-Day Manual Diagnostic Purge Runbook (FR-12, FR-15, Phase 8)

- **Data Minimization:** Child devices never upload page content, messages, photos, keystrokes, or HTTPS decrypted traffic.
- **Opt-In Diagnostics:** Disabled by default on every feedback submission. Parents inspect the exact redacted payload preview before consenting. Automated scrubbers strip emails, Bearer/JWT tokens, URLs, 32+ char hex secrets, and credential/PIN pairs.
- **Verifiable 5-Stage Family Closure (`Delete Entire Family`):**
  1. **Irreversible `CLOSING` Lock:** Only the verified `PRIMARY_GUARDIAN` transitions `families/{familyId}` to `status: "CLOSING"` (`closingInitiatedAt = serverTimestamp()`, `deletionCheckpoint`). `firestore.rules` immediately blocks all operational writes across all subcollections from secondary guardians, bound child devices, and the owner while permitting Primary Owner device revocation and deletion.
  2. **Paginated Device Revocation:** Active records in `devices` and `deviceAuth` are paginated and marked `status: "REVOKED"`.
  3. **Paginated Subcollection Erasure (All 14 Subcollections):** Client paginates via `nextPageToken` (Android REST) or `limit(200)` cursor loops (Web Console) across all 13 listable subcollections (`syncCursors`, `pairingSessions`, `telemetry`, `requests`, `policies`, `devices`, `deviceAuth`, `children`, `diagnosticReports`, `feedback`, `guardianInvitations`, `auditLogs`, `members`) plus direct deterministic deletion of non-listable `guardianSecurity/{ownerUid}`.
  4. **Fail-Closed Post-Delete Verification:** Client re-queries all 13 listable subcollections (`pageSize=1` / `limit(1)`) and checks `guardianSecurity/{ownerUid}` is absent (`404`). If any residual document remains, deletion halts without removing the root so the guardian can safely resume.
  5. **Atomic Root & Index Removal:** Only after verification passes empty does the client commit an atomic batch deleting `families/{familyId}` and `guardianFamilyIndex/{ownerUid}`.
- **Distinct Firebase Auth Account Deletion (`Delete Firebase Account`):**
  - Deleting a family workspace does **not** automatically delete the guardian's Firebase Auth identity.
  - Account deletion is a separate explicit workflow requiring immediate recent re-authentication (`accounts:signInWithPassword` on Android; `reauthenticateWithCredential` or `reauthenticateWithPopup` on Web) before invoking `accounts:delete` / `deleteUser(user)`. If the user owns an active family, they may opt to run verified 5-stage family closure first; if family closure is incomplete, account deletion aborts so the guardian retains credentials to finish cleanup.
- **90-Day Diagnostic Retention & Manual Operator Purge Runbook (Zero Automated TTL Claim on Starter Tier):**
  - **Honest Retention Posture:** Each `diagnosticReports/{reportId}` document stamps `retentionUntil = createdAt + 90 days`. On Firebase Starter Tier (zero Cloud Functions), **no automatic background deletion is claimed unless a live Firestore TTL policy on `retentionUntil` is separately enabled and verified in Firebase Console**. Until then, 90-day expiry is enforced through this manual operator purge procedure and server-side security rules.
  - **Server-Side Purge Guard (`firestore.rules`):**
    - The Primary Owner may delete/withdraw their own family's `diagnosticReports/{reportId}` at any time.
    - Allowlisted Platform Admins (`isPlatformAdmin()`) may delete a `diagnosticReports/{reportId}` document **only** when `existing().retentionUntil <= request.time` (90-day retention window elapsed) or `existing().deletionStatus == 'PENDING_DELETION'`. Unexpired `ACTIVE` reports cannot be deleted early by Support.
  - **Monthly Manual Operator Purge Procedure (Firebase Console / Support Admin):**
    1. Open Firebase Console → Firestore Database (`ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`) → **Query Builder** on Collection Group `diagnosticReports`.
    2. Filter `retentionUntil <= <current UTC timestamp>` (and separately `deletionStatus == "PENDING_DELETION"`).
    3. Export count and document IDs (never payload contents) into the operator maintenance log.
    4. Delete all returned expired documents (or delete via Support Admin tool once `retentionUntil <= now`).
    5. Re-run the same collection-group query and confirm **0 expired `diagnosticReports`** remain; record date, operator UID, and count purged in the pilot compliance log.
    6. *(Optional future hardening if enabled in GCP Console):* If the project owner enables native Firestore TTL on collection group `diagnosticReports`, field `retentionUntil`, verify TTL status shows `ACTIVE` in Firebase Console → Firestore → Time-to-live before updating this runbook.

---

## 5. Multi-Family Isolation & Release Acceptance Checklist

Before inviting external families, execute all 5 physical checks:
1. **In-Place Upgrade:** Install `familyguard-v3.1-unified-release.apk` over v3.0.0 on an existing phone; confirm signing cert continuity (`52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7`) and grandfathered family access.
2. **Independent Mobile Onboarding:** On a fresh Parent phone, complete Sign-Up → Verify Email → Pilot Invite Code claim → Child Profile creation with zero Web Console usage.
3. **Pairing & 6-State Permissions:** Issue `FGCHILD31` QR + test Cancel Session, then issue a second QR, scan on Child phone, and verify all 6 Android permission states report truthfully.
4. **Three-Family Isolation:** Enroll Family A and Family B with distinct invite codes; confirm Family A cannot read/mutate Family B's children, devices, policies, or feedback, and a revoked Child phone loses Cloud access immediately.
5. **Feedback & Support Triage:** Submit feedback with opt-in diagnostics from Parent Mode, inspect the scrubbed payload in **Support Triage**, update status to `UNDER_REVIEW`, verify the parent sees the status update and `SUPPORT_ADMIN` audit entry, and export CSV/JSON.

### 5.1 Independent Mobile Parent Mode & Cross-Client Single-Schema Parity (Phase 10)
- **Zero Web Console Dependency:** The unified Android app (`android/app`, `android/core-model`) communicates directly with Firebase Auth + Cloud Firestore REST endpoints. Every Parent workflow (sign-up, email verification, atomic pilot onboarding, multi-child add/edit/archive, policy publish/rollback, `FGCHILD31` QR pairing, `FGUNLOCK1` one-time Child unlock issuance, `FGGUARD1` multi-guardian management, opt-in feedback, verified 5-stage family closure, and re-authenticated Auth account deletion) functions **100% independently while the Optional Companion Web Console is offline**.
- **Single Canonical 18-Path Firestore Schema (Zero Duplicate Collections):** Both Android (`CloudSyncClient.kt`) and the Optional Companion Web Console (`src/components/LiveCloudFamilyConsole.tsx`, `src/components/SupportTriageConsole.tsx`) read and write the exact same 18 paths defined in `/firebase-blueprint.json`:
  - **Top-Level (3):** `/pilotInvitations/{id}`, `/platformAdmin/{uid}`, `/guardianFamilyIndex/{uid}`
  - **Family Root + Subcollections (15):** `/families/{fid}` plus `guardianSecurity`, `members`, `guardianInvitations`, `pairingSessions`, `deviceAuth`, `children`, `policies`, `devices`, `syncCursors`, `telemetry`, `requests`, `feedback`, `diagnosticReports`, and `auditLogs`.
- Any undeclared shadow or duplicate path (e.g. web-only or android-only collections) is rejected by the default-deny rule (`match /{document=**} { allow read, write: if false; }`), verified by `test/firebase-rules/phase10-cross-client-parity.rules.test.ts`.

---

## 6. Rollback Runbook

- **Rules Rollback:** Revert `/firestore.rules` from git history and deploy via Firebase Console / `DeployRules`. Because all v3.1 schema fields and subcollections (`schemaVersion`, `permissions`, `deviceLabel`, `model`, `connectivity`, `guardianFamilyIndex`, `guardianSecurity`, `guardianInvitations`, `feedback`, `diagnosticReports`, `members`, `closingInitiatedAt`, `deletionCheckpoint`) are strictly additive, v3.0 clients continue functioning without data loss.
- **APK Rollback:** Never downgrade `versionCode` on installed devices (Android rejects downgrades); instead ship a hotfix `versionCode = 8` signed with the same continuity keystore.
