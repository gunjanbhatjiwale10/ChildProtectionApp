<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.0 — Architecture Decision Records (ADRs 001–008).
-->
# FamilyGuard™ v3.0 — Architecture Decision Records (ADR-001 through ADR-008)

**Owner & Rights Holder:** Gunjan Bhatjiwale  
**Release Scope:** FamilyGuard™ v3.0 (P0 + P1 + P2: Unified Single APK, Zero-Cost Firebase Starter Tier, P0-2 Auto-Reconnection & Resync, Rev 1.2 Parent-Generated 256-Bit Pairing, Rev 1.3 IP Protection, Focus Schedules, Bulk Domain Rules, Notification Quiet Hours, 15m Request TTL, Usage Analytics & Starter Tier Governance)  
**Status:** Accepted & Implemented (v3.0.0 Full Release)

---

## ADR-001 — Authoritative Backend & Zero-Cost Starter Tier Mandate
- **Decision:** Cloud Firestore + Firebase Authentication (project `steam-tine-083d0`, database `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`) operating strictly within **Firebase Starter Tier zero-cost free quotas**, paired with local AES-256-GCM encrypted LAN peer sync (`_familyguard._tcp.`, port 8765), is the sole authoritative backend.
- **Consequences:**
  - Zero Cloud Functions, zero Blaze billing triggers, zero paid third-party push/messaging relays.
  - Legacy Spring Boot / PostgreSQL simulator views in the Web Workbench are explicitly labeled **Legacy / Reference Only (Non-Authoritative)** and are never required at runtime.

## ADR-002 — Rev 1.1 Single Unified Android APK with Strict Role Isolation
- **Decision:** Consolidate the legacy `:app-parent` and `:app-child` modules into one unified release-signed Android application module `:app` (`applicationId = "com.familyguard.app"`, `versionCode = 6`, `versionName = "3.0.0"`).
- **Consequences:**
  - First launch presents a **Role Selection** screen (`Parent / Guardian Mode` vs `Child Device Mode`), persisted in `fg_v30_role_lock`.
  - **Strict Storage Isolation:** Parent Mode uses `fg_v30_parent_store` (AndroidKeyStore alias `fg_v30_parent_master_key`); Child Mode uses `fg_v30_child_store` (AndroidKeyStore alias `fg_v30_child_master_key`).
  - **Strict Runtime Isolation:** Child enforcement services (`GuardianMonitorService`, `VpnFilterService`, `BootCompletedReceiver`, `TimeChangeReceiver`) verify `AppRoleStore.getRole(context) == AppRole.CHILD` and refuse to run in Parent Mode.
  - Switching out of Child Mode requires verified Guardian PBKDF2 PIN (with 5-attempt / 5-minute monotonic lockout).

## ADR-003 — Asymmetric ECDSA P-256 Policy Integrity Signing
- **Decision:** Replace shared-secret-only policy HMAC signing with **asymmetric ECDSA P-256 (`SHA256withECDSA`)** using a non-exportable private key generated in the Parent device's `AndroidKeyStore` (`fg_v30_policy_ecdsa_p256`).
- **Consequences:**
  - The Parent publishes its X.509 SPKI public key (`policyPublicKeySpkiB64`) on `families/{familyId}` and embeds it in `FGCHILD30:` pairing payloads.
  - Child devices verify incoming policy snapshots using **only** the public key and can never forge policy signatures even if compromised.
  - HMAC-SHA256 verification is preserved solely as a backward-compatible fallback for Web Console edits (`policyAlgorithm = "HMAC_SHA256"`) and v2.x upgrades.

## ADR-004 — Rev 1.2 In-App Guardian Auth & Parent-Generated 256-Bit Pairing (`FGCHILD30`)
- **Decision:** Parent Mode authenticates Guardians directly inside the unified Android APK via Firebase Auth REST (Email/Password sign-in & sign-up with email verification) and directly mints 15-minute single-use **256-bit** `FGCHILD30:` Child pairing sessions in Firestore (`status: "PENDING"`, `claimCodeHash = SHA-256("FG30_PAIR:<sessionId>:<secret256Hex>")`) with **zero** Web Console prerequisite.
- **Consequences:**
  - Child devices never receive Guardian ID or refresh tokens; they sign in with an isolated Anonymous Firebase UID, atomically claim the single-use session (`PENDING -> CLAIMED`), and bind `/families/{fid}/deviceAuth/{childUid}`.

## ADR-005 — P0-2 Automatic Offline Reconnection, Durable Outbox & Two-Way Reconciliation
- **Decision:** Implement event-driven connectivity recovery via `NetworkRecoveryMonitor` (`ConnectivityManager.NetworkCallback` for default internet + Wi-Fi + IP changes), a keystore-persisted `DurableOutboxQueue` (persist-before-send, bounded exponential backoff `2s -> 60s`, ack-only deletion, immediate `resetRetryTimers()` on reconnection), deterministic `ReconciliationEngine`, encrypted LAN `/reconcile` endpoint, and Firestore `syncCursors/{deviceId}`.
- **Consequences:**
  - Both Parent Mode and Child Mode detect offline transitions immediately, queue changes locally without loss, re-register/restart NSD (`_familyguard._tcp.`) when Wi-Fi/IP changes, and converge automatically within seconds upon reconnection.
  - UI surfaces truthful sync diagnostics (`In Sync`, `Syncing`, `Reconnecting`, `Offline`, `Degraded`, `Conflict`) with a manual **`Retry now`** trigger.

## ADR-006 — Optimistic Concurrency & Policy Conflict Resolution (FG30-FR-013)
- **Decision:** Parent policy publishes supply `expectedRemoteVersion` and verify against remote `children/{childId}.policyVersion` prior to atomic `:commit`.
- **Consequences:**
  - If another Guardian console published a newer version while offline, Parent Mode surfaces a clear **Policy Version Conflict** dialog allowing either **Rebase to Cloud vN** or **Overwrite Cloud**, eliminating silent rule overwrites.

## ADR-007 — Zero-Mocks Release Build Gate (FG30-FR-001)
- **Decision:** Delete legacy `MockParentRepository.kt` and `MockChildRepository.kt` and attach Gradle verification task `:app:verifyNoMocksInRelease` as a mandatory dependency of `preReleaseBuild` and `assembleRelease`.
- **Consequences:**
  - Any accidental re-introduction of mock repositories fails the release build deterministically.

## ADR-008 — Verifiable Privacy Portability & Erasure (FG30-FR-030) and Rev 1.3 IP Governance
- **Decision:** Provide one-click **secret-scrubbed JSON privacy export** (zero tokens, PIN hashes, or secrets) and **verifiable family deletion** (`allow delete` strictly for verified Guardian `isFamilyOwner`, explicitly denied for Child devices) across both Parent Mode and Web Console, alongside standardized Rev 1.3 copyright and unregistered trademark notices declaring **Gunjan Bhatjiwale** as owner.
