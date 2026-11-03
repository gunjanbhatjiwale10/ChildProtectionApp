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

## 3. Milestone Progress Status
* **Milestone 0 (Requirements & Technical Foundation):** Approved.
* **Milestone 1 (Design Foundation & Application Shells):** Completed & Verified (16/16 UI Tests Passed).
* **Milestone 2 (Backend Foundation):** **Completed & Verified (13/13 Integration Tests Passed).**
* **Next Stage — Milestone 3 (Pairing and Device Management):**
  * Parent-child device pairing flow (P06 / C02).
  * 15-minute ephemeral pairing session generation with QR code.
  * Hardware capability negotiator probe (`isDeviceOwner`, SDK level, permissions).
  * Device heartbeat check-in service (P08 / C04).
  * Device unpairing and instant credential revocation (P16).
