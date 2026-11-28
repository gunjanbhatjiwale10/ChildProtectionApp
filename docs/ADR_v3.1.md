<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 Correction Release — Additive Architecture Decision Records (ADR-013 through ADR-022).
-->
# FamilyGuard™ v3.1 Correction Release — Architecture Decision Records (ADR-013 through ADR-022)

**Owner & Rights Holder:** Gunjan Bhatjiwale  
**Release Scope:** FamilyGuard™ v3.1 Correction Release (`com.familyguard.app`, `versionName = "3.1.0"`, `versionCode = 7`, Zero-Cost Firebase Starter Tier)  
**Firebase Target:** Project `steam-tine-083d0`, Firestore Database `ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899`  
**Relationship to Historical ADRs:** Strictly **additive** to `/docs/ADR_v3.0.md` (which remains unaltered as the immutable historical record of ADR-001 through ADR-012). Where a v3.1 Correction Release decision hardens or supersedes an initial v3.1 draft assumption in ADR-009 through ADR-012, the supersession is declared explicitly below.

---

## ADR-013 — Real Firebase Emulator Suite Verification Harness (Phase 1)
- **Status:** Accepted & Verified
- **Decision:** Introduce an executable Firebase Firestore Emulator Suite test harness (`vitest.rules.config.ts`, `test/firebase-rules/*.rules.test.ts` using `@firebase/rules-unit-testing`) running directly against `/firestore.rules`, strictly separated from legacy in-memory engine simulations (which remain labeled `SIMULATION ONLY` and are never counted as Firestore Rules proof).
- **Consequences:**
  - Every security invariant (`getAfter()` batch atomicity, tenant isolation, role escalation, concurrent race serialization, expression budget `MAX_EXPR_HITS = 0`) is verified against the real Google Cloud Firestore rules engine.

## ADR-014 — Deterministic `guardianFamilyIndex/{uid}` & Single Atomic 6-Document Bootstrap (Phase 2)
- **Status:** Accepted & Verified *(Supersedes two-commit bootstrap note in ADR-009)*
- **Decision:** Introduce a non-listable, immutable top-level `/guardianFamilyIndex/{ownerUid}` index and require new v3.1 family creation to execute as a **single atomic Firestore commit** coupling:
  1. `/pilotInvitations/{invitationId}` (`AVAILABLE -> CLAIMED` via `getAfter()`)
  2. `/guardianFamilyIndex/{ownerUid}` (`bootstrapMode: "PILOT_ENROLLMENT"`)
  3. `/families/{familyId}`
  4. `/families/{familyId}/members/{ownerUid}` (`PRIMARY_GUARDIAN`)
  5. `/families/{familyId}/children/{childId}` (strictly validated `ageBand`, zero `guardianPinHash`)
  6. `/families/{familyId}/policies/{policyId}` (initial v1 policy)
  *(plus `/families/{familyId}/guardianSecurity/{ownerUid}` when a PIN is set at bootstrap).*
- **Consequences:**
  - Any validation failure (e.g., invalid `ageBand`) rolls back the entire commit leaving zero partial documents and leaving the pilot invitation `AVAILABLE`.
  - Prevents concurrent sign-up requests from minting duplicate families for the same UID without Cloud Functions.
  - Existing pre-v3.1 single-family owners receive transparent one-time `GRANDFATHERED_V30` indexing; accounts with multiple legacy families halt into a safe manual recovery flow.

## ADR-015 — Hard 100-Slot Cumulative Pilot Boundary & `INTERNAL_TEST` Admin Workspace Isolation (Phase 3 / WP-02)
- **Status:** Accepted & Verified *(Hardens ADR-009)*
- **Decision:** Lock `/pilotInvitations/{invitationId}` with `allow create: if false;` and `allow delete: if false;` for **all** client SDK users (including `platformAdmin` and the Companion Web Console). Seed exactly 100 cumulative hashed slots out-of-band via the Firebase Console runbook (`/docs/PILOT_OPERATIONS_v3.1.md`). Technically isolate the `ADMIN_BOOTSTRAP` exception via an immutable `workspaceType` field on `/families/{familyId}` (`"PILOT_EXTERNAL" | "GRANDFATHERED_V30" | "INTERNAL_TEST"`): `ADMIN_BOOTSTRAP` strictly requires `isPlatformAdmin()`, `workspaceType == "INTERNAL_TEST"`, and absent/empty `pilotInvitationId`, whereas `PILOT_ENROLLMENT` requires `workspaceType == "PILOT_EXTERNAL"` coupled atomically to an `AVAILABLE -> CLAIMED` pilot slot.
- **Consequences:**
  - The 100-family external pilot cap is enforced by Firestore Rules + fixed pre-provisioned inventory rather than bypassable client UI counters.
  - Internal operator test workspaces can never spoof or relabel as external pilot workspaces, and no external user can bypass the 100-slot cap.
  - Claimed slots are permanent and non-reusable; Support Triage is restricted to inspecting inventory, retiring unused slots (`AVAILABLE -> REVOKED | EXPIRED`), and exporting audit logs.

## ADR-016 — Guardian PIN Verifier Isolation & ECDSA P-256 One-Time Child Unlock Tokens (Phase 4)
- **Status:** Accepted & Verified *(Hardens ADR-002 & ADR-003)*
- **Decision:** Forbid `guardianPinHash` on all Child-readable `/families/{familyId}/children/{childId}` documents and Child QR payloads (`FGCHILD31:`/`FG1:`). Relocate the authoritative PBKDF2-HMAC-SHA256 PIN verifier exclusively to `/families/{familyId}/guardianSecurity/{guardianUid}` (`allow list: if false;`, readable/writable solely by the verified family owner). Authorize offline protected local actions on Child devices (`PAUSE_VPN`, `STOP_MONITOR`, `UNPAIR_DEVICE`, `SWITCH_ROLE`) via short-lived (5m default, 15m hard cap), single-use ECDSA P-256 unlock tokens (`FGUNLOCK1:`) signed by the Parent and verified offline against the family's pinned public key with a persisted consumed-nonce ledger.
- **Consequences:**
  - Eliminates offline PIN brute-force exposure on compromised Child devices while preserving offline Parent override capability.
  - Legacy child documents containing `guardianPinHash` may only strip the field once `/families/{familyId}/guardianSecurity/{ownerUid}` exists (or is created in the same atomic commit).

## ADR-017 — Cloud-Synced Multi-Child Lifecycle & Paginated Roster Sync (Phase 5)
- **Status:** Accepted & Verified
- **Decision:** Route child profile creation, editing, and archiving through idempotent atomic Firestore commits (`/children/{childId}` + initial `/policies/{policyId}`) with explicit `status` (`ACTIVE` / `ARCHIVED`), paginated `nextPageToken` roster synchronization, and durable offline outbox queuing (`DurableOutboxQueue`) displaying explicit `Pending Cloud Sync` status.
- **Consequences:**
  - Child roster changes converge reliably across Android Parent Mode and the Optional Companion Web Console without overwriting newer remote metadata or erasing historical devices/policies upon archive.

## ADR-018 — High-Entropy 256-Bit QR Pairing Only; 6-Digit Numeric Cloud Fallback Disabled (Phase 6)
- **Status:** Accepted & Verified *(Supersedes 6-digit cloud fallback note in ADR-010)*
- **Decision:** Disable 6-digit numeric cloud pairing (`numericCodeHash` / `FGCHILD21`) in `/firestore.rules`, Android Parent/Child apps, and the Optional Companion Web Console for the external pilot. Require 256-bit `FGCHILD31`/`FGCHILD30` QR sessions (`expiresAt <= request.time + 20m`, targeting an active non-archived child) with atomic 3-way claim coupling (`pairingSessions` + fresh `deviceAuth` + fresh `devices`). Preserve v3.0 local AES-256-GCM LAN sync (`FG1:`, port `8765`) as offline-only.
- **Consequences:**
  - Eliminates online 6-digit guessing exposure on Firebase Starter Tier where server-side global rate limiting (Cloud Functions) is unavailable.

## ADR-019 — Multi-Guardian Membership Lifecycle & Server-Enforced RBAC (Phase 7)
- **Status:** Accepted & Verified
- **Decision:** Implement single-use, time-limited (max 7-day TTL) secondary guardian invitations (`FGGUARD1:`, `/families/{familyId}/guardianInvitations/{inviteId}`) issuable exclusively by `PRIMARY_GUARDIAN`, accepted atomically with `/families/{familyId}/members/{uid}`. Enforce full server-side RBAC across `PRIMARY_GUARDIAN`, `GUARDIAN`, and `READ_ONLY_GUARDIAN`, denying self-promotion, denying secondary access to governance/security vaults, and cutting off `REVOKED` guardians immediately on the next Firestore request.
- **Consequences:**
  - Multi-parent households can collaborate safely across Android and Web without sharing a single Firebase Auth login.

## ADR-020 — Irreversible `CLOSING` Lock, 5-Stage Paginated Family Deletion, Distinct Auth Deletion & Manual 90-Day Diagnostic Purge (Phase 8)
- **Status:** Accepted & Verified *(Hardens ADR-008 & ADR-012)*
- **Decision:**
  - Transitioning `/families/{familyId}` to `status: "CLOSING"` (Primary Owner only) irreversibly locks all operational subcollection writes while allowing paginated device revocation and paginated erasure (`nextPageToken` / `limit(200)`) across all 14 subcollections, fail-closed post-delete empty verification, and final atomic root + `guardianFamilyIndex` deletion.
  - Separate **Delete Firebase Account** into a distinct re-authenticated flow (`signInWithPassword` / `reauthenticateWithCredential` or `reauthenticateWithPopup`) before Auth deletion.
  - Back the 90-day `diagnosticReports.retentionUntil` metadata with an explicit manual monthly operator purge runbook (`/docs/PILOT_OPERATIONS_v3.1.md` Section 4) and server-side rule enforcement (`existing().retentionUntil <= request.time || existing().deletionStatus == 'PENDING_DELETION'`), making zero unverified claims of automated TTL deletion on Starter Tier.
- **Consequences:**
  - Eliminates partial orphaned subcollections on large families and ensures honest DPDP Act 2023 compliance on zero-cost Starter Tier.

## ADR-021 — UID-Only Platform Admin Allowlist & Strict Diagnostic Preview-to-Payload Parity (Phase 9)
- **Status:** Accepted & Verified *(Supersedes hardcoded email bootstrap note in ADR-012)*
- **Decision:** Remove all hardcoded owner-email admin bypasses (`gunjan.bhatjiwale@gmail.com`) from `/firestore.rules`, Android, and the Companion Web Console. Require a verified Firebase Auth email AND a Console-provisioned `/platformAdmin/{uid}` document with `active == true` and `role in ["PLATFORM_OWNER", "SUPPORT_ADMIN"]`. Enforce atomic bidirectional coupling between `feedback/{feedbackId}` (`diagnosticsOptIn`) and `diagnosticReports/{reportId}` in rules, freeze the reviewed diagnostic preview for byte-for-byte submission parity, and paginate family feedback history.
- **Consequences:**
  - Zero permanent identity shortcuts in rules or client binaries; zero possibility of attaching unconsented diagnostic reports when `diagnosticsOptIn == false`.

## ADR-022 — Independent Mobile Parent Mode & Zero-Duplicate-Schema Optional Web Companion (Phase 10)
- **Status:** Accepted & Verified *(Reconciles ADR-010)*
- **Decision:** Maintain the unified Android Parent Mode (`com.familyguard.app`) as a 100% self-sufficient mobile client communicating directly with Firebase Auth + Cloud Firestore REST endpoints (zero dependency on the Companion Web Console, `/api/*` routes, or web-hosted services). Both Android and the Optional Companion Web Console operate strictly on the single canonical 18-path schema defined in `/firebase-blueprint.json`, guarded by the global default-deny Firestore rule (`match /{document=**} { allow read, write: if false; }`).
- **Consequences:**
  - Families can onboard, pair devices, publish policies, manage co-guardians, submit feedback, and delete workspaces entirely on mobile even if the Web Console is completely offline.
  - Any mutation performed on Android or the Optional Web Console is immediately visible and structurally identical on the other surface with zero schema drift or duplicate collections.
