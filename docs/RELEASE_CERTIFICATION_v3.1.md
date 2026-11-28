<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 Release Readiness Certification & Evidence Report (Reconciled with 28 November 2026 Sprint Plan).
-->
# FamilyGuard™ v3.1 — Release Readiness Certification & Evidence Report

**Certification Date (UTC):** 2026-11-28  
**Owner & Rights Holder:** Gunjan Bhatjiwale  
**Target Firebase Project:** `steam-tine-083d0`  
**Target Firestore Database:** `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`  
**Active Unified Android Modules:** `/android/app` + `/android/core-model` (`applicationId = "com.familyguard.app"`, `versionName = "3.1.0"`, `versionCode = 7`)  
**Legacy Excluded Modules:** `/android/app-parent`, `/android/app-child` *(untouched; excluded from `android/settings.gradle.kts`)*  
**Historical ADRs:** `/docs/ADR_v3.0.md` *(untouched; additive v3.1 decisions recorded in `/docs/ADR_v3.1.md`)*  
**Companion Registers:** `/docs/DEFECT_REGISTER_v3.1.md` · `/docs/GATE_B_PHYSICAL_TEST_LOG_v3.1.md` · `/docs/PILOT_OPERATIONS_v3.1.md`

---

## 1. Release Gate Verdict: **`NO-GO` FOR EXTERNAL PILOT (`AMBER` — Continue Release-Readiness Sprint)**

| Release Gate | Scope | Status | Summary |
| :--- | :--- | :---: | :--- |
| **Gate A — Backend & Security Assurance** | Real Auth + Firestore Emulator Suite, tenant/role isolation, 100-slot cap + `INTERNAL_TEST` admin isolation, PIN isolation & retry migration, `>100`-record interrupted deletion, live `DeployRules` | **PASS** | **11 / 11 suites · 83 / 83 tests PASS** (`MAX_EXPR_HITS = 0`, `EXIT_CODE = 0`); `npx eslint firestore.rules` (`0` errors); hardened rules deployed to `steam-tine-083d0`. |
| **Gate B — Android Integration, APK & Physical Devices** | `:core-model:testDebugUnitTest`, `:app:verifyNoMocksInRelease`, `:app:assembleRelease`, `zipalign`, `apksigner` continuity vs `52a4917c...`, two-phone physical & LAN regression | **BLOCKED / NOT RUN** | **1 Open P0 Blocker (`DEF-001`):** Container lacks Gradle, Android SDK, `apksigner`, keystore, and physical ADB devices. Stale pre-correction manifest has been **quarantined** (`QUARANTINED_UNVERIFIED`) and turnkey workstation script `./scripts/certify-android-release.sh` + physical log template are ready. |
| **Gate C — Governance & External Pilot Authorization** | Strict Sprint Plan Section 7 Decision Rules | **`NO-GO` (`AMBER`)** | Per Sprint Plan Section 7, `CONDITIONAL GO` is permitted **only when every P0 acceptance criterion passes**. Because P0 criteria `R-08`, `R-09`, and `R-10` (plus the physical halves of `R-01`, `R-04`, `R-05`, `R-06`) remain `BLOCKED`/`NOT RUN`, external pilot enrollment is **NOT YET AUTHORIZED (`NO-GO`)** until Gate B completes and closes `DEF-001`. |

---

## 2. Release Acceptance Checklist (`R-01` through `R-15` — Sprint Plan Section 6)

| ID | Requirement | Priority | Gate A (Backend / Emulator) | Gate B (Workstation / Physical) | Overall Status | Traceable Evidence / Test IDs |
| :---: | :--- | :---: | :---: | :---: | :---: | :--- |
| **R-01** | Parent authentication and email verification | **P0** | **PASS** | **NOT RUN** | **PARTIAL (Gate B Pending)** | Combined `--only auth,firestore` emulator run (`baseline.rules.test.ts`, `phase2-bootstrap.rules.test.ts`); physical onboarding `GB-ONB-004` pending |
| **R-02** | 100-family cumulative pilot boundary (incl. `INTERNAL_TEST` admin isolation) | **P0** | **PASS** | N/A *(Console seed pending)* | **PASS (Emulator) / Seed Pending** | `phase3-pilot-cap.rules.test.ts` (100 distinct claims + 101st denial + race) + `EMU-WP02-ADMIN-ISOLATION` (`INTERNAL_TEST` isolation) |
| **R-03** | Atomic family provisioning and one-family-per-UID | **P0** | **PASS** | N/A | **PASS** | `phase2-bootstrap.rules.test.ts` (12/12: all-or-none rollback, retry, concurrent same-UID, v3.0 grandfathering, exact `ageBand`) |
| **R-04** | Guardian verifier isolation and offline one-time unlock | **P0** | **PASS** | **BLOCKED / NOT RUN** | **PARTIAL (Gate B Pending)** | `phase4-pin-isolation.rules.test.ts` (11/11) + `EMU-WP04-PIN-MIGRATION-RETRY`; Kotlin offline unlock tests & `GB-PIN-005` pending Gate B |
| **R-05** | Cloud child create / archive / roster reconciliation | **P0** | **PASS** | **BLOCKED / NOT RUN** | **PARTIAL (Gate B Pending)** | `phase5-multi-child.rules.test.ts` (7/7: atomic create, archive without erasing devices/policies, paginated roster); offline outbox `GB-CHD-006` pending Gate B |
| **R-06** | QR pairing and synchronous device revocation | **P0** | **PASS** | **NOT RUN** | **PARTIAL (Gate B Pending)** | `phase6-secure-pairing.rules.test.ts` (6/6: `numericCodeHash`/`FGCHILD21` denied, 20m TTL cap, concurrent claim race, immediate revocation); two-phone `GB-PAIR-007` pending |
| **R-07** | Tenant isolation and role enforcement | **P0** | **PASS** | N/A | **PASS** | `baseline.rules.test.ts` + `phase7-multi-guardian.rules.test.ts` + `phase9-feedback-admin.rules.test.ts` + `EMU-WP02-ADMIN-ISOLATION` |
| **R-08** | Policy and v3.0 enforcement regression | **P0** | **PASS *(Rules only)*** | **BLOCKED / NOT RUN** | **BLOCKED (Gate B P0)** | Monotonic `policyVersion`, 15m extra-time TTL, 6-state permission schema verified in Emulator; `:core-model` tests & physical enforcement `GB-ENF-008` blocked on workstation/phones |
| **R-09** | Offline / encrypted local LAN behavior (`_familyguard._tcp.`, port `8765`) | **P0** | N/A *(Offline-only)* | **BLOCKED / NOT RUN** | **BLOCKED (Gate B P0)** | Static code intact (`LanCryptoEnvelope.kt`, `OfflinePeerSyncClient.kt`); `:core-model` LAN tests & two-phone `GB-LAN-009` pending Gate B |
| **R-10** | Unified APK build and signing continuity (`52a4917c...`) | **P0** | **QUARANTINED (`DEF-001`)** | **BLOCKED** | **FAIL / BLOCKED (`DEF-001`)** | Stale manifest quarantined (`QUARANTINED_UNVERIFIED`); turnkey `./scripts/certify-android-release.sh` ready for workstation (`GB-BUILD-001`, `GB-SIGN-002`, `GB-UPG-003`) |
| **R-11** | Guardian membership lifecycle (`FGGUARD1` invite/accept/revoke/RBAC) | **P1** | **PASS** | N/A | **PASS** | `phase7-multi-guardian.rules.test.ts` (5/5: 7d TTL, atomic accept race, `GUARDIAN` vs `READ_ONLY_GUARDIAN`, immediate revocation) |
| **R-12** | Family and account deletion (`>100` records, crash retry, Auth re-auth) | **P1** | **PASS** | **NOT RUN *(Auth re-auth physical)*** | **PASS (Emulator)** | `phase8-lifecycle-deletion.rules.test.ts` (4/4) + `EMU-WP07-LARGE-DELETION-RETRY` (**146 docs** across subcollections + simulated crash + resumable retry) |
| **R-13** | Feedback and diagnostic privacy (consent, scrubbing, pagination, 90d retention) | **P1** | **PASS** | N/A | **PASS** | `phase9-feedback-admin.rules.test.ts` (5/5) + manual monthly operator purge runbook (`docs/PILOT_OPERATIONS_v3.1.md` Section 4) |
| **R-14** | UID-based support admin (zero hardcoded email bypass) | **P1** | **PASS** | N/A *(Console `/platformAdmin/{uid}` seed pending)* | **PASS (Code/Rules)** | `phase9-feedback-admin.rules.test.ts` + static grep `0` hardcoded email matches |
| **R-15** | Optional Web Console independence, single-schema parity & docs reconciliation | **P1** | **PASS** | **NOT RUN *(Physical)*** | **PASS (Container)** | `phase10-cross-client-parity.rules.test.ts` (3/3) + `ANDROID_INDEPENDENT_OK` (`0` web URLs) + reconciled `PHYSICAL_MOBILE_TEST_GUIDE.md`, `ADR_v3.1.md`, `PILOT_OPERATIONS_v3.1.md`, `DEFECT_REGISTER_v3.1.md` |

---

## 3. Master Verification Evidence Matrix (`PASS / FAIL / NOT RUN / BLOCKED / SIMULATION ONLY`)

| Gate ID | Verification Area | Exact Command / Tool Executed | Environment | Exit Code | Captured Result | Status |
| :--- | :--- | :--- | :--- | :---: | :--- | :---: |
| **RC-01** | **Real Combined Firebase Auth + Firestore Emulator Suite** *(Phases 1–11 + WP-02/04/07)* | `PATH="/opt/jre21/bin:$PATH" npx firebase emulators:exec --project steam-tine-083d0 --only auth,firestore "npx vitest run --config vitest.rules.config.ts"` | Linux container · Node `v22.23.5` · Firebase CLI `15.36.0` · Temurin OpenJDK `21.0.13.1` · Auth + Firestore Emulators | `0` | **`11 passed (11)` files · `83 passed (83)` tests · `52.68s` · `MAX_EXPR_HITS=0`** | **PASS** |
| **RC-02** | **Firestore Rules Static Lint (`@firebase/eslint-plugin-security-rules`)** | `npx eslint firestore.rules` | Linux container · Node `v22.23.5` · ESLint flat config | `0` | `0 errors, 0 warnings` (`ESLINT_RULES=OK`) | **PASS** |
| **RC-03** | **Live Production Firestore Rules Deployment** | `rpc_action(service_name: "fax", method_name: "DeployRules")` *(post-WP-02 `workspaceType` hardening)* | Firebase project `steam-tine-083d0` (`ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`) | Succeeded | Deployed hardened `/firestore.rules` cleanly (`{}`) | **PASS** |
| **RC-04** | **TypeScript Type Check (Web Console + Emulator Suites)** | `lint_applet` (`tsc --noEmit`) | Linux container · Node `v22.23.5` | `0` | `0 errors` | **PASS** |
| **RC-05** | **Companion Web Console Production Build** | `compile_applet` (`vite build`) | Linux container · Node `v22.23.5` · Vite | `0` | `Build succeeded - the applet is compiled` | **PASS** |
| **RC-06** | **Workstation Certification Scripts Syntax Check** | `bash -n scripts/certify-android-release.sh && bash -n android/build-apks.sh` | Linux container · Bash | `0` | `SHELL_SYNTAX=OK` | **PASS** |
| **RC-07** | **Legacy In-Memory Engine Suite *(SIMULATION ONLY — NOT Firestore Proof)*** | `npm run test:unit` | Linux container · Node `v22.23.5` · `tsx` | `0` | `[SIMULATION ONLY]` banner printed; **84 / 84** legacy in-memory assertions passed | **PASS *(SIMULATION ONLY)*** |
| **RC-08** | **Zero-Mocks Release Guard (`:app:verifyNoMocksInRelease`) + Hygiene Audits** | Executed Gradle 8.9 `:app:verifyNoMocksInRelease` + static repo audits across `firestore.rules`, `src/`, `:app`, `:core-model` | Linux container · Temurin JDK `17.0.21.1` · Gradle `8.9` · Android SDK `35` | `0` *(task)* | `FG30-FR-001 check passed: 0 mock repositories found in :app and :core-model production sources`; `0` hardcoded admin emails; `0` Admin SDK/Storage/Functions; `0` Web URLs in Android | **PASS** |
| **RC-09** | **Android `:core-model` Kotlin Compile & Unit Tests (10 Kotlin suites)** | Ephemeral Gradle `8.9` run caught 35 Kotlin symbol mismatches (`DEF-008`), all fixed in source (`ZERO_RESIDUAL_MISMATCHES`); post-fix Gradle re-run interrupted by container reset | Linux container (`DEF-008` fixed in source; full post-fix Gradle run awaits workstation) | N/A | Requires `./scripts/certify-android-release.sh` (`:core-model:testDebugUnitTest`) on Android SDK/Gradle workstation to confirm post-fix `PASS` and close `DEF-008` | **BLOCKED (`DEF-008` Retest Pending)** |
| **RC-10** | **Signed Unified Release APK Build & Continuity Certificate Verification (`DEF-001`)** | Requires `./scripts/certify-android-release.sh` (`:app:verifyNoMocksInRelease`, `:app:assembleRelease`, `unzip -tq`, `zipalign -c -v 4`, `apksigner verify --print-certs`) | Linux container (`gradle`, Android SDK, `apksigner`, release keystore absent) | N/A | Stale manifest **quarantined** (`QUARANTINED_UNVERIFIED`); no `.apk` binary published until workstation build verifies SHA-256 continuity (`52a4917c...`) | **BLOCKED (`DEF-001` OPEN)** |
| **RC-11** | **Live Firebase Console Provisioning & Physical Two-Phone Acceptance Tests** | Manual execution per `docs/PILOT_OPERATIONS_v3.1.md` & `docs/GATE_B_PHYSICAL_TEST_LOG_v3.1.md` | Live `steam-tine-083d0` + 2 physical Android phones | N/A | Must provision `/platformAdmin/{ownerUid}`, seed exactly 100 `/pilotInvitations/*` slots, and complete `GB-UPG-003` through `GB-LAN-009` | **NOT RUN** |

---

## 4. Real Combined Auth + Firestore Emulator Test Breakdown (`11 / 11` Suites · `83 / 83` Tests · `MAX_EXPR_HITS = 0`)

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
| 11 | `test/firebase-rules/phase11-sprint-gaps.rules.test.ts` | `EMU-WP02-ADMIN-ISOLATION` (immutable `INTERNAL_TEST` admin bootstrap isolation), `EMU-WP04-PIN-MIGRATION-RETRY` (interrupted multi-child legacy PIN migration retry), `EMU-WP07-LARGE-DELETION-RETRY` (**146-doc** paginated deletion with simulated mid-delete crash & resumable retry) | **PASS (3/3)** |

---

## 5. 19-Item v3.0 Regression Protection Checklist

| # | v3.0 Protected Capability | Verification Method in v3.1 | Status |
| :---: | :--- | :--- | :---: |
| 1 | Unified single Android APK (`com.familyguard.app`, `:app` + `:core-model`) | Verified in `android/settings.gradle.kts` & `android/app/build.gradle.kts` (`versionCode = 7`, `versionName = "3.1.0"`); `PHYSICAL_MOBILE_TEST_GUIDE.md` reconciled; legacy `:app-parent`/`:app-child` untouched | **PASS (Static)** |
| 2 | Strict Parent vs Child Keystore storage isolation (`fg_v30_parent_store` / `fg_v30_child_store`) | Preserved in `KeystoreEncryptedStore.kt`, `ParentOfflineStateStore.kt`, `ChildOfflineStateStore.kt`, `AppRoleStore.kt` | **PASS (Static) / NOT RUN (Physical)** |
| 3 | Child enforcement services refuse to run in Parent Mode | Preserved in `GuardianMonitorService.kt`, `VpnFilterService.kt`, `BootCompletedReceiver.kt` | **PASS (Static) / NOT RUN (Physical)** |
| 4 | Offline policy enforcement without cloud connectivity | Preserved in `ChildOfflineStateStore.kt` + `ChildAppScreens.kt` | **NOT RUN (Physical)** |
| 5 | Encrypted local LAN sync (`_familyguard._tcp.`, port `8765`, AES-256-GCM) | Preserved in `LanCryptoEnvelope.kt` + `OfflinePeerSyncClient.kt`; untouched by cloud pairing changes | **NOT RUN (Physical)** |
| 6 | LAN timestamp/nonce replay & tamper defense | `LanCryptoEnvelope.kt` (`FamilyGuardV21SecurityTest.kt` awaits workstation Gradle run) | **BLOCKED (Gradle)** |
| 7 | Asymmetric ECDSA P-256 policy signing (`SHA256withECDSA`) & rollback protection | `AsymmetricPolicySigner.kt` + monotonic `policyVersion` enforced in `firestore.rules` (Emulator verified) | **PASS (Rules) / BLOCKED (Gradle)** |
| 8 | Local loopback DNS/VPN filtering (`VpnFilterService.kt`, zero HTTPS MitM) | Preserved in `VpnFilterService.kt` | **NOT RUN (Physical)** |
| 9 | Truthful 6-state Android OS permission matrix (`DevicePermissionMatrix`) | Validated by `isValidDevicePermissions()` in `firestore.rules` (Emulator verified); physical check pending | **PASS (Rules) / NOT RUN (Physical)** |
| 10 | Boot & time-change recovery receivers (`BootCompletedReceiver`, monotonic timers) | Preserved in `BootCompletedReceiver.kt` & `AndroidManifest.xml` | **NOT RUN (Physical)** |
| 11 | Durable offline outbox queue & network reconnection (`DurableOutboxQueue`, `NetworkRecoveryMonitor`) | Preserved & extended in Phase 5 (`SyncRecoveryModels.kt`, `NetworkRecoveryMonitor.kt`) | **BLOCKED (Gradle) / NOT RUN (Physical)** |
| 12 | Optimistic concurrency / policy version conflict detection | Preserved in `CloudSyncClient.kt` + immutable `policies/{id}` in `firestore.rules` | **PASS (Rules) / BLOCKED (Gradle)** |
| 13 | 15-minute extra-time request server-side TTL & terminal state lock | Enforced in `firestore.rules` and verified in Emulator | **PASS (Emulator)** |
| 14 | Immutable append-only `auditLogs` & `policies` | Enforced in `firestore.rules` (`allow update: if false`) and verified in Emulator | **PASS (Emulator)** |
| 15 | Synchronous Child device revocation (`REVOKED` cuts off reads & writes) | Verified in `EMU-PAIR-P6-005` & `EMU-DEL-001` (Emulator); physical check `GB-PAIR-007` pending | **PASS (Emulator) / NOT RUN (Physical)** |
| 16 | Grandfathered v3.0 single-family owner onboarding (no pilot code required) | Verified in `phase2-bootstrap.rules.test.ts` (Emulator) | **PASS (Emulator)** |
| 17 | Zero-mocks release gate (`:app:verifyNoMocksInRelease`) | Static check `0` mock files, task wired; Gradle execution awaits workstation script | **PASS (Static) / BLOCKED (Gradle)** |
| 18 | DPDP privacy export & verifiable family deletion | Upgraded to irreversible `CLOSING` + 5-stage paginated deletion (`EMU-DEL-001`–`004` + 146-doc `EMU-WP07-LARGE-DELETION-RETRY` PASS) | **PASS (Emulator)** |
| 19 | Release APK signing certificate continuity (`52a4917c...`) | **OPEN BLOCKER (`DEF-001`):** Stale manifest quarantined (`QUARANTINED_UNVERIFIED`); run `./scripts/certify-android-release.sh` on workstation | **BLOCKED (`DEF-001` OPEN)** |

---

## 6. Mandatory Promotion Path (`NO-GO [AMBER]` → `GO` for External Pilot)

External pilot enrollment remains **blocked (`NO-GO`)** until every item below is executed and logged:

1. **Execute Controlled Android CI Verification (`G1`, `G2`, `G6`, `R-10`, closes `DEF-008` and `DEF-001`):**
   - **Mode A — `verify_only` (Zero Secrets — closes `G1`, `G2`, `DEF-008`):** Run `.github/workflows/android-gate-b-certification.yml` with `build_mode=verify_only` (`gh workflow run android-gate-b-certification.yml -f build_mode=verify_only`). Executes `:core-model:testDebugUnitTest`, `:app:verifyNoMocksInRelease`, and `:app:assembleDebug`, retaining raw logs, JUnit XML counts, `aapt2` metadata, and the debug APK strictly as GitHub Actions artifacts while keeping `public/downloads/apk-manifest.json` quarantined.
   - **Mode B — Signing Continuity Inspection & Hard-Stop `release_signed` (closes `G6`, `DEF-001`):** Inspect your original v3.0 APK/installed app/keystore with `./scripts/inspect-signing-cert.sh` to positively match `52a4917c...` (the stale `d345062c...` digest is rejected automatically), add the 4 encrypted GitHub Secrets (`FAMILYGUARD_KEYSTORE_BASE64`, `FAMILYGUARD_KEYSTORE_PASSWORD`, `FAMILYGUARD_KEY_ALIAS`, `FAMILYGUARD_KEY_PASSWORD`), and run `gh workflow run android-gate-b-certification.yml -f build_mode=release_signed`.
   - Confirm `GATE_B_APK_CERTIFICATION=PASS`, `SIGNING_CONTINUITY_MATCH=PASS`, `public/downloads/apk-manifest.json` updated to `"verificationStatus": "VERIFIED"`, and retain the generated `artifacts/gate-b-logs/gate-b-cert-<UTC>.log` + JUnit XML reports.
2. **Complete Two-Phone & Three-Family Physical Acceptance Suites (`G3`–`G5`, `R-01`, `R-04`, `R-05`, `R-06`, `R-08`, `R-09`, `R-10`):**
   - Install the Mode A debug APK artifact (`adb install -r`) on at least two physical Android phones and execute all 9 Gate B core checks (`GB-BUILD-001`–`GB-LAN-009`) plus all 9 three-family physical isolation checks (`PHY-01`–`PHY-09` using three separate guardian accounts for Families A, B, and C). Record and export the combined evidence into `/docs/GATE_B_PHYSICAL_TEST_LOG_v3.1.md` via the Web Console tracker.
3. **Provision Live Firebase Console Controls (`steam-tine-083d0`):**
   - Create `/platformAdmin/{ownerUid}` (`{ "active": true, "role": "PLATFORM_OWNER", "displayName": "Project Owner" }`) per `/docs/PILOT_OPERATIONS_v3.1.md` Section 2.
   - Seed exactly 100 hashed single-use `/pilotInvitations/{docId}` slots (`slotNumber` `1..100`) and verify `100 / 100` in **Support Triage → Pilot Inventory** per Section 3.
4. **Final Human Security Rules Review:**
   - Carefully review `/firestore.rules` in full before enrolling external pilot families.
5. **Re-Issue Final Verdict:**
   - Once `DEF-001` is closed in `/docs/DEFECT_REGISTER_v3.1.md` and all P0 criteria `R-01`–`R-10` report **PASS** with retained logs, promote this report from **`NO-GO` (`AMBER`)** to **`GO`**.
