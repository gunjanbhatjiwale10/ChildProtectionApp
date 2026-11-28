<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 Correction Release — Final Release Candidate Certification & Evidence Report (Phase 11).
-->
# FamilyGuard™ v3.1 Correction Release — Release Candidate Certification & Evidence Report

**Date:** 2026-11-27  
**Owner & Rights Holder:** Gunjan Bhatjiwale  
**Target Firebase Project:** `steam-tine-083d0`  
**Target Firestore Database:** `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`  
**Active Unified Android Application:** `/android/app` + `/android/core-model` (`applicationId = "com.familyguard.app"`, `versionName = "3.1.0"`, `versionCode = 7`)  
**Legacy Excluded Modules:** `/android/app-parent`, `/android/app-child` (untouched)  
**Historical ADRs:** `/docs/ADR_v3.0.md` (untouched; additive v3.1 decisions recorded in `/docs/ADR_v3.1.md`)

---

## 1. Release Gate Verdict: **CONDITIONAL GO**

> **Verdict Rationale (Evidence-Only Discipline):**  
> All cloud security rules, schema invariants, Companion Web Console builds, TypeScript checks, static security hygiene guards, labeled legacy simulations, and all **80 / 80 real Firebase Emulator Suite security & parity tests** (`10 / 10` suites, `MAX_EXPR_HITS = 0`) **PASSED** in this container environment, and hardened `/firestore.rules` has been deployed to `steam-tine-083d0`.  
>
> However, an **unconditional GO cannot be claimed** from this container alone because **Gradle and the Android SDK are not installed here** (`BLOCKED`), and the checked-in `/public/downloads/apk-manifest.json` predates Phases 2–10 (`2026-11-26T03:39:08Z`), lacks a compiled `.apk` binary in `/public/downloads/`, references stale pre-Phase-6 copy ("Numeric Fallback"), and reports a signing certificate SHA-256 (`d345062c...`) that differs from the documented continuity fingerprint (`52a4917c...`). External pilot enrollment MUST wait until the **5 Mandatory Release Conditions** in Section 5 are executed and verified on an Android SDK/Gradle workstation and Firebase Console.

---

## 2. Master Verification Evidence Matrix (`PASS / FAIL / NOT RUN / BLOCKED`)

| Gate ID | Verification Area | Command / Tool Executed | Environment | Exit Code | Captured Result | Status |
| :--- | :--- | :--- | :--- | :---: | :--- | :---: |
| **RC-01** | **Real Firebase Firestore Emulator Security & Parity Suite** *(Phases 1–10 + Baseline Defect Probes)* | `PATH="/opt/jre21/bin:$PATH" npx firebase emulators:exec --only firestore "npx vitest run --config vitest.rules.config.ts"` | Linux container + Temurin OpenJDK `21.0.13.1` + Firestore Emulator | `0` | **`10 passed (10)` files · `80 passed (80)` tests · `49.60s` · `MAX_EXPR_HITS=0`** | **PASS** |
| **RC-02** | **Firestore Rules Static Lint (`@firebase/eslint-plugin-security-rules`)** | `npx eslint firestore.rules` | Node / ESLint flat config | `0` | `0 errors, 0 warnings` (`ESLINT_RULES_EXIT=0`) | **PASS** |
| **RC-03** | **Production Firestore Rules Deployment** | `rpc_action(service_name: "fax", method_name: "DeployRules")` *(Phase 9; unchanged in Phases 10–11)* | Firebase project `steam-tine-083d0` | Succeeded | Deployed hardened `/firestore.rules` cleanly (`{}`) | **PASS** |
| **RC-04** | **TypeScript Type Check (Web Console + Emulator Tests)** | `lint_applet` (`tsc --noEmit`) | Node / TypeScript | `0` | `0 errors` | **PASS** |
| **RC-05** | **Companion Web Console Production Build** | `compile_applet` (`vite build`) | Node / Vite | `0` | `Build succeeded - the applet is compiled` | **PASS** |
| **RC-06** | **Legacy In-Memory Engine Suite *(SIMULATION ONLY — NOT Firestore Proof)*** | `npm run test:unit` | Node / `tsx` | `0` | `[SIMULATION ONLY]` banner printed; **84 / 84** legacy in-memory assertions passed (`13+13+17+13+14+14`, `0 failed`) | **PASS *(SIMULATION ONLY)*** |
| **RC-07** | **Zero-Mocks Release Guard (Static Check)** | `find android/app/src/main android/core-model/src/main -name '*Mock*.kt'` + `android/app/build.gradle.kts` inspection | Linux container | `0` | `0` mock repo files; `:app:verifyNoMocksInRelease` task registered & wired to release build | **PASS** |
| **RC-08** | **Zero Hardcoded Admin Email Bypass Guard** | `grep -rn 'gunjan.bhatjiwale@gmail.com' firestore.rules src/ android/app/src/main android/core-model/src/main` | Linux container | `0` | `0` matches | **PASS** |
| **RC-09** | **Zero Embedded Secrets / Admin SDK / Paid Firebase Services Guard** | `grep` across `src/` & active Android for `firebase-admin`, `service_account`, `BEGIN PRIVATE KEY`, `firebase/storage`, `firebase/functions` | Linux container | `0` | `0` matches (Zero-Cost Starter Tier Auth + Firestore only) | **PASS** |
| **RC-10** | **Independent Android Parent Mode Guard (Zero Web Console Dependency)** | `grep -rnE 'localhost:3000\|run\.app\|ais-dev\|ais-pre\|/api/\|webConsoleUrl\|WEB_CONSOLE_URL' android/app/src/main android/core-model/src/main` | Linux container | `0` | `0` matches (`ANDROID_INDEPENDENT_OK`) | **PASS** |
| **RC-11** | **Android `:core-model` JVM Unit Tests (10 test files incl. Phases 4–9)** | Requires `./gradlew :core-model:test` | Linux container (`gradle` missing, `android/gradlew` absent, `ANDROID_HOME=UNSET`) | N/A | **Cannot execute in container** — 10 Kotlin test files present under `android/core-model/src/test` | **BLOCKED** |
| **RC-12** | **Signed Unified Android Release APK Build (`:app:assembleRelease` + `:app:verifyNoMocksInRelease`)** | Requires `./gradlew :app:assembleRelease` with release keystore | Linux container (`gradle`, Android SDK, `apksigner` absent) | N/A | **Cannot execute in container**; `/public/downloads/` contains no compiled `.apk` binary | **BLOCKED** |
| **RC-13** | **APK Signing Certificate Continuity & Manifest Reconciliation** | Inspected `public/downloads/apk-manifest.json` vs `docs/PILOT_OPERATIONS_v3.1.md` | Linux container | N/A | **DISCREPANCY DETECTED:** Pre-correction `apk-manifest.json` (`2026-11-26T03:39:08Z`) lists cert SHA-256 `d345062c...` vs documented `52a4917c...`, mentions retired "Numeric Fallback", and lacks `.apk` binary — **must rebuild & verify with `apksigner verify --print-certs`** | **FAIL / ACTION REQUIRED** |
| **RC-14** | **Live Firebase Console Provisioning & Physical Two-Phone Pilot Smoke Tests** | Manual operator verification per `docs/PILOT_OPERATIONS_v3.1.md` Sections 2, 3, 4, 5 | Live `steam-tine-083d0` + 2 physical Android phones | N/A | Must provision `/platformAdmin/{ownerUid}`, seed exactly 100 `/pilotInvitations/*` slots, and execute 5 physical smoke checks | **NOT RUN** |

---

## 3. Real Firebase Emulator Test Suite Breakdown (`10 / 10` Suites · `80 / 80` Tests · `MAX_EXPR_HITS = 0`)

| # | Test File | Coverage | Status |
| :---: | :--- | :--- | :---: |
| 1 | `test/firebase-rules/baseline.rules.test.ts` | Baseline Auth, Tenant Isolation, Child Isolation, Pilot Claim Concurrency, QR Pairing, Admin Triage + all 8 Baseline Defect Probes (P2–P9) | **PASS** |
| 2 | `test/firebase-rules/phase2-bootstrap.rules.test.ts` | Atomic 6-doc bootstrap, rollback on invalid `ageBand`, `guardianFamilyIndex/{uid}` uniqueness & concurrency, v3.0 grandfathering | **PASS (12/12)** |
| 3 | `test/firebase-rules/phase3-pilot-cap.rules.test.ts` | Client create/delete denial on `pilotInvitations`, 100-slot exhaustive claim + 101st denial, terminal revoke/expire | **PASS (7/7)** |
| 4 | `test/firebase-rules/phase4-pin-isolation.rules.test.ts` | `guardianSecurity/{uid}` owner-only isolation, `guardianPinHash` prohibition on `children/{id}`, safe legacy migration | **PASS (11/11)** |
| 5 | `test/firebase-rules/phase5-multi-child.rules.test.ts` | Atomic multi-child create, `ACTIVE`/`ARCHIVED` transitions, paginated owner roster list & child/cross-family denial | **PASS (7/7)** |
| 6 | `test/firebase-rules/phase6-secure-pairing.rules.test.ts` | `numericCodeHash`/`FGCHILD21` rejection, 20m TTL cap, 3-way concurrent QR claim race, synchronous parent revocation | **PASS (6/6)** |
| 7 | `test/firebase-rules/phase7-multi-guardian.rules.test.ts` | `FGGUARD1` invites (max 7d TTL), atomic accept + race, `GUARDIAN` vs `READ_ONLY_GUARDIAN` RBAC, immediate revocation cutoff | **PASS (5/5)** |
| 8 | `test/firebase-rules/phase8-lifecycle-deletion.rules.test.ts` | Irreversible `CLOSING` lock, 5-stage paginated 14-subcollection purge + root/index delete, non-owner denial, 90-day diagnostic purge guard | **PASS (4/4)** |
| 9 | `test/firebase-rules/phase9-feedback-admin.rules.test.ts` | Zero hardcoded owner-email bypass, `PLATFORM_OWNER`/`SUPPORT_ADMIN` role enforcement, `/platformAdmin/*` client write/list denial, paginated feedback, strict `diagnosticsOptIn` coupling | **PASS (5/5)** |
| 10 | `test/firebase-rules/phase10-cross-client-parity.rules.test.ts` | Standalone Android Parent lifecycle, bidirectional Android ↔ Web Console ↔ Co-Guardian ↔ Support Admin parity, default-deny shadow collection guard | **PASS (3/3)** |

---

## 4. 19-Item v3.0 Regression Protection Checklist

| # | v3.0 Protected Capability | Verification Method in v3.1 | Status |
| :---: | :--- | :--- | :---: |
| 1 | Unified single Android APK (`com.familyguard.app`, `:app` + `:core-model`) | Verified in `android/app/build.gradle.kts` (`versionCode = 7`, `versionName = "3.1.0"`); legacy `:app-parent`/`:app-child` untouched | **PASS (Static)** |
| 2 | Strict Parent vs Child Keystore storage isolation (`fg_v30_parent_store` / `fg_v30_child_store`) | Preserved in `KeystoreEncryptedStore.kt`, `ParentOfflineStateStore.kt`, `ChildOfflineStateStore.kt`, `AppRoleStore.kt` | **PASS (Static)** |
| 3 | Child enforcement services refuse to run in Parent Mode | Preserved in `GuardianMonitorService.kt`, `VpnFilterService.kt`, `BootCompletedReceiver.kt` | **PASS (Static)** |
| 4 | Offline policy enforcement without cloud connectivity | Preserved in `ChildOfflineStateStore.kt` + `ChildAppScreens.kt` | **PASS (Static)** |
| 5 | Encrypted local LAN sync (`_familyguard._tcp.`, port `8765`, AES-256-GCM) | Preserved in `LanCryptoEnvelope.kt` + `OfflinePeerSyncClient.kt`; untouched by cloud pairing changes | **PASS (Static)** |
| 6 | LAN timestamp/nonce replay & tamper defense | Preserved in `LanCryptoEnvelope.kt` (unit test `FamilyGuardV21SecurityTest.kt` blocked on Gradle) | **BLOCKED (Gradle)** |
| 7 | Asymmetric ECDSA P-256 policy signing (`SHA256withECDSA`) & rollback protection | Preserved in `AsymmetricPolicySigner.kt` + monotonic `policyVersion` enforced in `firestore.rules` (Emulator verified) | **PASS (Rules) / BLOCKED (Gradle)** |
| 8 | Local loopback DNS/VPN filtering (`VpnFilterService.kt`, zero HTTPS MitM) | Preserved in `VpnFilterService.kt` | **PASS (Static)** |
| 9 | Truthful 6-state Android OS permission matrix (`DevicePermissionMatrix`) | Preserved in `V31PlatformModels.kt` + validated by `isValidDevicePermissions()` in `firestore.rules` (Emulator verified) | **PASS (Rules) / BLOCKED (Gradle)** |
| 10 | Boot & time-change recovery receivers (`BootCompletedReceiver`, monotonic timers) | Preserved in `BootCompletedReceiver.kt` & `AndroidManifest.xml` | **PASS (Static)** |
| 11 | Durable offline outbox queue & network reconnection (`DurableOutboxQueue`, `NetworkRecoveryMonitor`) | Preserved & extended in Phase 5 (`SyncRecoveryModels.kt`, `NetworkRecoveryMonitor.kt`) | **BLOCKED (Gradle)** |
| 12 | Optimistic concurrency / policy version conflict detection | Preserved in `CloudSyncClient.kt` + immutable `policies/{id}` in `firestore.rules` | **PASS (Rules) / BLOCKED (Gradle)** |
| 13 | 15-minute extra-time request server-side TTL & terminal state lock | Enforced in `firestore.rules` and verified in Emulator | **PASS (Emulator)** |
| 14 | Immutable append-only `auditLogs` & `policies` | Enforced in `firestore.rules` (`allow update: if false`) and verified in Emulator | **PASS (Emulator)** |
| 15 | Synchronous Child device revocation (`REVOKED` cuts off reads & writes) | Verified in `EMU-PAIR-P6-005` & `EMU-DEL-001` (Emulator) | **PASS (Emulator)** |
| 16 | Grandfathered v3.0 single-family owner onboarding (no pilot code required) | Verified in `phase2-bootstrap.rules.test.ts` (Emulator) | **PASS (Emulator)** |
| 17 | Zero-mocks release gate (`:app:verifyNoMocksInRelease`) | Verified static presence (`0` mock files, task wired); Gradle execution blocked in container | **PASS (Static) / BLOCKED (Gradle)** |
| 18 | DPDP privacy export & verifiable family deletion | Upgraded to irreversible `CLOSING` + 5-stage paginated deletion (`EMU-DEL-001`–`004` PASS) | **PASS (Emulator)** |
| 19 | Release APK signing certificate continuity (`52a4917c...`) | **Discrepancy found** in stale `public/downloads/apk-manifest.json` (`d345062c...`); must rebuild with continuity keystore & re-verify via `apksigner` | **ACTION REQUIRED** |

---

## 5. Mandatory Pre-Pilot Conditions (Required to Promote `CONDITIONAL GO` → `GO`)

Before inviting external families into the 100-family pilot:
1. **Run Android JVM Unit Tests on a Gradle/Android SDK Workstation:**
   - Execute `./gradlew :core-model:test` (all 10 Kotlin test files, including Phases 4–9) and confirm **100% PASS**.
2. **Build & Verify Continuity-Signed Unified Release APK (`v3.1.0`, `versionCode = 7`):**
   - Execute `./gradlew :app:verifyNoMocksInRelease :app:assembleRelease` using the official continuity keystore (`android/keystore/familyguard-release.jks`).
   - Run `apksigner verify --print-certs android/app/build/outputs/apk/release/app-release.apk` and confirm the SHA-256 certificate digest matches the installed v3.0 release certificate (`52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7`) — resolving the stale `d345062c...` fingerprint in `public/downloads/apk-manifest.json`.
   - Publish the rebuilt `familyguard-v3.1-unified-release.apk` and regenerated `apk-manifest.json` (removing stale "Numeric Fallback" copy) to `/public/downloads/`.
3. **Provision Owner UID Allowlist in Firebase Console (Phase 9 Requirement):**
   - Create `/platformAdmin/{ownerUid}` with `{ "active": true, "role": "PLATFORM_OWNER", "displayName": "Project Owner" }` in database `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899` (per `/docs/PILOT_OPERATIONS_v3.1.md` Section 2).
4. **Seed Exactly 100 Hashed Pilot Slots in Firebase Console (Phase 3 Requirement):**
   - Generate 100 high-entropy `FG31-XXXX-XXXX-XXXX` codes offline, seed exactly 100 hashed documents (`slotNumber` `1..100`) into `/pilotInvitations/{docId}`, and confirm `100 / 100` in **Support Triage → Pilot Inventory** (per `/docs/PILOT_OPERATIONS_v3.1.md` Section 3).
5. **Final Human Rules Review & Two-Phone Physical Smoke Test:**
   - Review `/firestore.rules` carefully before sharing the app broadly, then complete the 5 physical device checks in `/docs/PILOT_OPERATIONS_v3.1.md` Section 5 (in-place v3.0→v3.1 upgrade, standalone mobile Parent onboarding, `FGCHILD31` QR pairing + `FGUNLOCK1` one-time unlock + 6-state permissions, multi-family isolation, and opt-in feedback triage).
