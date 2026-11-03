# FAMILYGUARD — RECONCILED IMPLEMENTATION SPECIFICATION & ARCHITECTURAL BASELINE
**Platform:** Android-First Parental Control Platform (Parent App + Child App + Spring Boot Cloud Plane)  
**Document Version:** 2.2 (Milestone 2 Backend Foundation Verified)  
**Date:** November 2026  
**Status:** Milestone 0 Approved • Milestone 1 Completed & Verified • Milestone 2 Completed & Verified  

---

## 1. Document Control & Precedence Matrix

This specification reconciles all three project documents into a single authoritative technical baseline:
1. **Refined Codex Build Plan (v1.1):** Takes absolute precedence for:
   - Architecture & dual device-control modes (Standard Companion vs Managed-Device).
   - Web filtering selection (mandatory physical-device proof-of-concept between VPN and DNS before production selection).
   - Distribution and release strategy (private testing first, controlled beta, Google Play readiness).
2. **Full Architecture, Workflow & FRD (v1.0):** Baseline for business logic, 36 functional requirements (FR-001 to FR-036), 16 non-functional requirements (NFR-001 to NFR-016), security, and data flow.
3. **Screen-by-Screen UI Wireframe & Development Specification (v1.0):** Baseline for the complete 49-screen inventory (38 Parent Screens P01–P38, 11 Child Screens C01–C11), Material 3 Modern Premium design system, navigation graphs, and UI states.

---

## 2. Milestone 2 Backend Foundation — Verified Implementation

### 2.1 Backend Architecture & Components
* **Toolchain & Framework:** Spring Boot 3.3.4, Java 21, Spring Security (Stateless JWT), Spring Data JPA, Flyway.
* **Database Migration (`V1__init_schema.sql`):** PostgreSQL 16 relational DDL creating all 11 core tables:
  * `families`: Tenant boundary table.
  * `parent_accounts`: Guardian credentials with bcrypt password hashing and MFA secrets.
  * `child_profiles`: Privacy-preserving child profiles with discrete age bands (`UNDER_9`, `9_TO_12`, `13_TO_15`, `16_PLUS`).
  * `devices`: Enrolled hardware inventory with verified `capability_profile` JSONB.
  * `pairing_sessions`: Ephemeral 15-minute single-use pairing tokens stored as SHA-256 hashes.
  * `policy_versions`: Immutable versioned policy revisions with SHA-256 checksums.
  * `device_policy_status`: Device policy receipt and enforcement status tracking.
  * `device_events`: Idempotent batch event ingestion table with `(device_id, dedupe_key)` uniqueness.
  * `app_inventory_snapshots`: Package inventory records.
  * `extra_time_grants`: Monotonically expiring temporary time grants.
  * `audit_records`: Append-only immutable administrative action ledger.
* **Security & Tenant Isolation (`TenantSecurityFilter.java`):**
  * Intercepts all `/v1/families/{id}/**` requests.
  * Enforces that the authenticated JWT's `family_id` matches the path target.
  * Rejects unauthorized cross-tenant requests with `403 Forbidden` and emits an RFC 7807 problem details envelope (`CROSS_TENANT_FORBIDDEN`), recording an audit attempt in the security ledger.
* **OpenAPI 3.1 Contract (`specs/openapi.yaml`):** Complete specifications for Auth, Family, and Child endpoints.

### 2.2 Integration Test Verification Results (`test/backend-integration.test.ts`)
The automated test runner was executed via `npx tsx test/backend-integration.test.ts`. All 13 tests passed:
1. `[PASS] TC-001a: Registration Rejects Missing DPDP Consent` (HTTP 400 with `acceptTermsAndPrivacy` error)
2. `[PASS] TC-001b: Registration Rejects Password < 8 characters` (HTTP 400 password policy)
3. `[PASS] TC-001c: Valid Registration Issues 15-min JWT Token and Creates Family Tenant` (HTTP 201, 900s TTL)
4. `[PASS] TC-001d: Registration Rejects Duplicate Email` (HTTP 409 Conflict)
5. `[PASS] TC-002a: Login Denies Incorrect Password` (HTTP 401 Unauthorized)
6. `[PASS] TC-002b: Login Returns Fresh Scoped Access Token` (HTTP 200 with JWT)
7. `[PASS] TC-003: Cross-Tenant Access Prohibited` (Family A accessing Family B returns HTTP 403 Forbidden with RFC 7807 envelope)
8. `[PASS] TC-003b: Authorized Tenant Access Succeeds` (HTTP 200 for matching family)
9. `[PASS] TC-004a: Add Child Rejects Invalid Age Band` (HTTP 400 Validation Error)
10. `[PASS] TC-004b: Add Child Successfully Creates Profile` (HTTP 201 with `9_TO_12` band)
11. `[PASS] TC-005a: Cryptographic Signature Tampering Detected` (`valid=false`, `error=Invalid signature`)
12. `[PASS] TC-005b: Expired Token Rejected` (`valid=false`, `error=Token expired`)
13. `[PASS] TC-006: Immutable Audit Ledger Captures Actions` (Verified recording of `GUARDIAN_REGISTERED` and `CROSS_TENANT_ACCESS_ATTEMPT`)

---

## 3. Milestone 3 Pairing & Device Management — Verified Implementation

### 3.1 Device Management Architecture & Implementation
* **Capability Negotiator (`android/app-child/src/main/java/com/familyguard/child/pairing/CapabilityNegotiator.kt`):**
  * Android runtime probe inspecting `DevicePolicyManager.isDeviceOwnerApp()`, `UsageStatsManager`, `VpnService.prepare()`, `Settings.canDrawOverlays()`, and `PowerManager.isIgnoringBatteryOptimizations()`.
  * Negotiates between `DEVICE_OWNER` mode (full hardware policy enforcement, package suspension, anti-uninstall) and `STANDARD_COMPANION` mode (reactive overlays, notification-based alerts).
* **Pairing Session Controller & Engine (`DeviceController.java`, `DeviceDtos.java`, `apiEngine.ts`):**
  * Generates cryptographically random 6-digit numeric tokens with a strict 15-minute TTL (`expiresInSeconds: 900`).
  * Tokens are hashed with SHA-256 before storage in `pairing_sessions`.
  * QR Code payload formatted as compact JSON: `{"v":1,"sid":"...","fid":"...","tok":"...","exp":...}`.
  * Atomic claim locking: Enforces single-use invalidation (`used_at IS NOT NULL`). Replay attacks are rejected with HTTP 410 `TOKEN_ALREADY_USED`.
  * Expired tokens are rejected with HTTP 410 `TOKEN_EXPIRED`.
* **Heartbeat & Telemetry Ingestion (`/v1/devices/{id}/heartbeat`):**
  * Device check-in processing battery level, charging status, policy version, and active OS permission states.
  * **Dynamic Health Derivation:** If critical Usage Stats permission is revoked in Android OS Settings, device status immediately shifts from `HEALTHY` to `DEGRADED`, triggering parent alerts.
* **Remote Unpairing & Credential Revocation (`DELETE /v1/devices/{id}/enrollment`):**
  * Immediate revocation marks enrollment status as `REVOKED`.
  * Subsequent device heartbeat attempts receive HTTP 401 Unauthorized (`DEVICE_REVOKED`).
  * Emits tamper-evident audit record `DEVICE_UNPAIRED`.

### 3.2 Milestone 3 Integration Test Suite Results (`test/device-pairing.test.ts`)
Executed via `npx tsx test/device-pairing.test.ts`. All 13 tests passed:
1. `[PASS] TC-001a: Pairing Token Generation Success` (HTTP 201 with 6-digit numeric token)
2. `[PASS] TC-001b: 15-Minute TTL and QR Payload Structure` (expiresInSeconds=900, QR payload present)
3. `[PASS] TC-001c: QR Payload Fields Match Reconciled Spec v2.2` (v=1, sid matches, tok matches, fid matches)
4. `[PASS] TC-002: Rejection of Expired Pairing Token` (HTTP 410 with TOKEN_EXPIRED)
5. `[PASS] TC-003a: First Enrollment Claim Succeeds` (HTTP 200 with deviceJwt and deviceSecret)
6. `[PASS] TC-003b: Replay Attempt Rejected with HTTP 410` (HTTP 410 TOKEN_ALREADY_USED)
7. `[PASS] TC-004a: Standard Companion Mode Verified for Non-DO Device` (provisioningMode: STANDARD_COMPANION)
8. `[PASS] TC-004b: Device Owner Mode Verified when isDeviceOwner=true` (provisioningMode: DEVICE_OWNER)
9. `[PASS] TC-005a: Heartbeat with full permissions reports HEALTHY` (HTTP 200 with healthStatus=HEALTHY)
10. `[PASS] TC-005b: Revocation of Usage Stats immediately shifts health to DEGRADED` (HTTP 200 with healthStatus=DEGRADED)
11. `[PASS] TC-006a: Guardian successfully unpairs device (P16 action)` (HTTP 200 with status=REVOKED)
12. `[PASS] TC-006b: Revoked Device Heartbeat Rejected with HTTP 401` (HTTP 401 DEVICE_REVOKED)
13. `[PASS] TC-007: Audit Ledger contains all lifecycle events` (PAIRING_SESSION_CREATED, DEVICE_ENROLLED, and DEVICE_UNPAIRED)

---

## 4. Milestone 4: Policy Management & App Rules Implementation

### 4.1 Architecture & Domain Models
* **Policy Versioning:** Monotonically increasing versions (`v1, v2, v3...`) stored in `policy_versions` table with SHA-256 payload checksums.
* **Daily Screen Time Budget:** Overall daily allowance in minutes (0–360m) configured on `PUT /v1/families/{id}/children/{childId}/policy`.
* **Category Limits:** Individual quotas for `GAMES`, `SOCIAL`, `ENTERTAINMENT`, and `EDUCATION`.
* **Bedtime Curfew Windows:** Dual weekday (Sun–Thu) and weekend (Fri–Sat) time windows. Active status evaluated via `isBedtimeActive()`.
* **Instant Emergency Lock (P08):** `POST /v1/devices/{id}/lock` instantly locks child device screen regardless of remaining daily quota; emits `INSTANT_LOCK_ENGAGED` or `INSTANT_LOCK_RELEASED` in append-only audit ledger.
* **Conflict Resolution:** Mandatory safety blocks (e.g. Gambling/Casino) cannot be unblocked by parent allowlists; mandatory flag strictly takes precedence.
* **Android Enforcer (`PolicyEnforcer.kt`):** Dual-mode enforcement adapter supporting enterprise `DevicePolicyManager.setPackagesSuspended()` for `DEVICE_OWNER` mode vs reactive `SYSTEM_ALERT_WINDOW` overlay for `STANDARD_COMPANION` mode.

### 4.2 Milestone 4 Automated Test Suite Results (`test/policy-engine.test.ts`)
Executed via `npx tsx test/policy-engine.test.ts`. All 17 tests passed (100%):
1. `[PASS] TC-008a: Initial Policy Auto-Bootstrap (Version 1)`
2. `[PASS] TC-008b: First Policy Update Increments Version to 2`
3. `[PASS] TC-008c: Second Update Monotonically Increments to Version 3`
4. `[PASS] TC-009a: Rejection of Negative Screen Time Quota (HTTP 400 ProblemDetails)`
5. `[PASS] TC-009b: Category Limits Preserved and Normalized`
6. `[PASS] TC-010a: Weekday Bedtime Active During Curfew Window (22:00)`
7. `[PASS] TC-010b: Weekday Bedtime Inactive During Daytime (14:00)`
8. `[PASS] TC-010c: Weekend Extended Hours Honored (Inactive at 21:30, Active at 23:15)`
9. `[PASS] TC-011a: Guardian Instant Lock Engaged`
10. `[PASS] TC-011b: Device Policy Sync Reflects Emergency Lock Status and Reason`
11. `[PASS] TC-011c: Guardian Instant Lock Released`
12. `[PASS] TC-012a: Policy Payload Checksum Matches SHA-256 Digest`
13. `[PASS] TC-012b: Revoked Device Policy Sync Denied with HTTP 401`
14. `[PASS] TC-013a: Device Policy Acknowledgement Accepted as ENFORCED`
15. `[PASS] TC-013b: Degraded Enforcement State Recorded with Diagnostic Rationale`
16. `[PASS] TC-014a: Mandatory Safety Block Overrides Parental Allowlist`
17. `[PASS] TC-014b: Cross-Tenant Policy Access Forbidden (HTTP 403 BOLA Prevention)`

---

## 5. Milestone Progress Status
* **Milestone 0 (Requirements & Technical Foundation):** Approved.
* **Milestone 1 (Design Foundation & Application Shells):** Completed & Verified (16/16 UI Tests Passed).
* **Milestone 2 (Backend Foundation):** Completed & Verified (13/13 Integration Tests Passed).
* **Milestone 3 (Pairing and Device Management):** Completed & Verified (13/13 Integration Tests Passed).
* **Milestone 4 (Policy Management Engine & App Rules):** **Completed & Verified (17/17 Policy Engine Tests Passed).**
* **Cumulative Tests Passed:** **59 / 59 Tests (100% Pass Rate).**
* **Next Stage — Milestone 5 (Requests & Approvals):**
  * Child extra-time requests (C07, C08) with requested duration and optional reason.
  * Guardian requests inbox (P28, P29, P30) with 15-minute expiration timer and biometric re-authentication hook.
  * Ephemeral extra-time grant issuance without permanent policy drift.
  * Child grant receipt sync and monotonic countdown timer.


