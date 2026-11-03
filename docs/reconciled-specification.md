# FAMILYGUARD — RECONCILED IMPLEMENTATION SPECIFICATION & ARCHITECTURAL BASELINE
**Platform:** Android-First Parental Control Platform (Parent App + Child App + Spring Boot Cloud Plane)  
**Document Version:** 2.1 (Reconciled from Baseline FRD v1.0, Refinement Addendum v1.1, and Screen-by-Screen UI Wireframe Spec v1.0)  
**Date:** November 2026  
**Status:** Milestone 0 Deliverable Package (Awaiting Formal Product Owner Sign-Off)  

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

## 2. Milestone 0 Deliverables

### 2.1 Proposed Repository & Multi-Module Structure

```
familyguard-platform/
├── android/
│   ├── build.gradle.kts                          # Root Android build configuration
│   ├── settings.gradle.kts                       # Multi-module declarations
│   ├── app-parent/                               # Parent Android Application (P01 - P38)
│   │   ├── build.gradle.kts                      # Jetpack Compose, Material 3, Hilt, Retrofit
│   │   └── src/main/java/com/familyguard/parent/
│   │       ├── ui/                               # Compose UI screens by module
│   │       │   ├── onboarding/                   # P01 - P08 (Welcome, Register, Verify, Family, Pair, Mode, Checklist)
│   │       │   ├── home/                         # P09 (Parent Dashboard - Balanced Density)
│   │       │   ├── devices/                      # P10 - P16 (List, Details, Status, Inventory, App Details, Activity, Unpair)
│   │       │   ├── rules/                        # P17 - P21 (App Management, Restriction Editor, Limits, Schedules)
│   │       │   ├── web/                          # P22 - P27 (Web Overview, Domain Rules, Add Domain, Categories, Activity, Diagnostics)
│   │       │   ├── requests/                     # P28 - P31 (Request Inbox, Details, Approval Confirmation, History)
│   │       │   └── settings/                     # P32 - P38 (Notifications, Family, Privacy/DPDP, Security, Subscription, Audit, Deletion)
│   │       ├── viewmodel/                        # Android MVVM ViewModels
│   │       └── di/                               # Hilt Dagger Modules
│   ├── app-child/                                # Child Companion Android Application (C01 - C11)
│   │   ├── build.gradle.kts                      # Compose, WorkManager, Room, EncryptedSharedPreferences
│   │   └── src/main/java/com/familyguard/child/
│   │       ├── ui/
│   │       │   ├── onboarding/                   # C01 - C03 (Welcome, Pairing Claim, Transparent Permissions Setup)
│   │       │   ├── home/                         # C04 - C05 (Device Status, Today's Screen-Time & App Breakdown)
│   │       │   ├── controls/                     # C06 - C09 (App Restriction Splash, Extra-Time Request, Request Status, Web Block Splash)
│   │       │   └── support/                      # C10 - C11 (Help & Recovery, Child Privacy Notice)
│   │       ├── adapter/
│   │       │   ├── standard/                     # Standard Mode Adapter (UsageStatsManager, Package Broadcasts, Overlays)
│   │       │   └── managed/                      # Managed Mode Adapter (DevicePolicyManager, setPackagesSuspended, UninstallLock)
│   │       ├── filtering/                        # Gated Filtering Engine (Candidate VpnService TUN & DNS DoT Profile)
│   │       ├── service/                          # HeartbeatJob, OutboxSyncWorker, ForegroundService
│   │       └── data/local/                       # Room Local Outbox & Encrypted Policy Cache
│   └── core-model/                               # Shared Kotlin Multiplatform / JVM Data Models
│       ├── src/main/java/com/familyguard/core/
│       │   ├── model/                            # DeviceCapabilityProfile, PolicyPayload, DomainRule, EventType
│       │   └── status/                           # EnforcementStatus: Configured, Pending, Acknowledged, Enforced, Failed
├── backend/
│   ├── build.gradle                              # Spring Boot 3.3 / Java 21 Toolchain
│   ├── src/main/java/com/familyguard/api/
│   │   ├── auth/                                 # Guardian JWT & Device HMAC Authentication
│   │   ├── family/                               # Family Multi-Tenant Service
│   │   ├── device/                               # Device Registry & Capability Negotiation
│   │   ├── policy/                               # Policy Compiler, Conflict Precedence Engine, Versioning
│   │   ├── event/                                # Idempotent Batch Ingestion & Transactional Outbox
│   │   ├── notification/                         # FCM Push Hint Dispatcher
│   │   ├── request/                              # Extra-Time Request & Approval Lifecycles
│   │   └── audit/                                # Append-Only Immutable Audit Ledger
│   └── src/main/resources/
│       ├── db/migration/                         # Flyway Relational Migrations (V1__init.sql, V2__indexes.sql)
│       └── application.yml
├── specs/
│   └── openapi.yaml                              # OpenAPI 3.1 REST API Contracts
├── docs/
│   ├── reconciled-specification.md               # This Master Specification Document
│   ├── vpn-vs-dns-poc-plan.md                    # Feasibility Gate B Test Protocol
│   └── play-policy-compliance.md                 # Google Play & Indian DPDP Act Governance
└── README.md
```

---

## 3. Screen Inventory & Traceability Mapping (All 49 Screens)

### 3.1 Parent Application (38 Screens: P01 to P38)

| Screen ID | Module | Screen Name | Functional Purpose & Key Actions | Mapped FR / NFR | API / Contract Target |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **P01** | Onboarding | Welcome | App introduction, branding, login/create account routing | FR-001, FR-003 | Static / Public |
| **P02** | Onboarding | Registration | Capture guardian credentials, terms & DPDP consent | FR-001, FR-003 | `POST /v1/auth/register` |
| **P03** | Onboarding | Verification | 6-digit OTP email/SMS challenge with rate limiting | FR-001 | `POST /v1/auth/verify-otp` |
| **P04** | Onboarding | Create Family | Establish tenant family workspace | FR-002 | `POST /v1/families` |
| **P05** | Onboarding | Add Child | Create child profile with privacy age band | FR-002, FR-003 | `POST /v1/families/{id}/children` |
| **P06** | Onboarding | Pair Device | Generate 15-min ephemeral pairing QR / 6-digit code | FR-004 | `POST /v1/families/{id}/pairing-sessions` |
| **P07** | Onboarding | Choose Control Mode | Honest disclosure: Standard Companion vs Managed Mode | FR-005, FR-027, FR-028 | `GET /v1/devices/{id}/capabilities` |
| **P08** | Onboarding | Setup Checklist | Verify observable permissions before dashboard unlock | FR-011, FR-012 | `POST /v1/devices/{id}/heartbeat` |
| **P09** | Home | Parent Dashboard | Balanced summary: device status, screen-time, top apps, alerts | FR-009, FR-011, NFR-005 | `GET /v1/families/{id}/dashboard-summary` |
| **P10** | Devices | Device List | Browse enrolled family devices with active sync status | FR-005 | `GET /v1/devices` |
| **P11** | Devices | Device Details | Hardware specs, active mode, policy version, health | FR-005, FR-011, FR-014 | `GET /v1/devices/{id}` |
| **P12** | Devices | Setup Status | Granular diagnostics for usage access, VPN, battery | FR-011, FR-012, FR-029 | `GET /v1/devices/{id}/health` |
| **P13** | Devices | Installed Applications | Search and filter permitted device package inventory | FR-006, FR-007 | `GET /v1/devices/{id}/inventory` |
| **P14** | Devices | Application Details | App screen time, current rule, capability compatibility | FR-006, FR-020, FR-023 | `GET /v1/devices/{id}/inventory/{pkg}` |
| **P15** | Devices | Device Activity | Paginated chronological event feed with deduplication | FR-008, FR-009, NFR-006 | `GET /v1/devices/{id}/events` |
| **P16** | Devices | Unpair Device | Confirm unpair, revoke device tokens, trigger audit | FR-030, FR-032 | `DELETE /v1/devices/{id}/enrollment` |
| **P17** | App Rules | App Management | Unified app rules catalog (Allowed, Limited, Blocked) | FR-020, FR-023 | `GET /v1/families/{id}/app-rules` |
| **P18** | App Rules | Restriction Editor | Select Allow, Limit, Schedule, Block with capability checks | FR-013, FR-023 | `PUT /v1/families/{id}/policy` |
| **P19** | App Rules | Usage Limits | Configure daily screen-time allowance and reset timezone | FR-021 | `PUT /v1/families/{id}/policy/limits` |
| **P20** | App Rules | App Schedule | Allowed/blocked recurring time windows (bedtime, school) | FR-022 | `PUT /v1/families/{id}/policy/schedules` |
| **P21** | App Rules | Restricted Applications | Review active restrictions and verified enforcement state | FR-014, FR-023 | `GET /v1/devices/{id}/effective-rules` |
| **P22** | Web Protection | Web Protection Overview | Active filtering engine state, limitations, and sub-nav | FR-018 | `GET /v1/devices/{id}/filter-status` |
| **P23** | Web Protection | Website Rules | Manage allowed and blocked domains under default-deny | FR-015 | `GET /v1/families/{id}/domain-rules` |
| **P24** | Web Protection | Add Website Rule | Domain hostname syntax validation and wildcard scoping | FR-015 | `POST /v1/families/{id}/domain-rules` |
| **P25** | Web Protection | Category Filtering | Mandatory adult, gambling, and gaming category overrides | FR-016 | `PUT /v1/families/{id}/policy/categories` |
| **P26** | Web Protection | Filtering Activity | Minimal observable domain lookup feed without TLS decryption | FR-017 | `GET /v1/devices/{id}/filter-events` |
| **P27** | Web Protection | Filtering Diagnostics | Troubleshoot TUN packet driver, DoT evasion, 3P VPN conflicts | FR-018, TC-013 | `POST /v1/devices/{id}/filter-diagnostics` |
| **P28** | Requests | Request Inbox | Review child requests for extra time or blocked domains | FR-024, FR-025 | `GET /v1/families/{id}/extra-time-requests` |
| **P29** | Requests | Request Details | Examine app, child reason, existing usage, and limits | FR-024, FR-025 | `GET /v1/extra-time-requests/{id}` |
| **P30** | Requests | Approval Confirmation | Approve 15/30/60m extra time with monotonic expiry | FR-025, FR-026 | `POST /v1/devices/{id}/extra-time-grants` |
| **P31** | Requests | Request History | Historical requests with decision actor and timestamps | FR-025, FR-032 | `GET /v1/families/{id}/request-history` |
| **P32** | Settings | Notifications | Granular event toggles (installs, tamper) & quiet hours | FR-034 | `PUT /v1/parents/{id}/notification-settings` |
| **P33** | Settings | Family Management | Manage parent roles and child profile metadata | FR-002 | `GET /v1/families/{id}/members` |
| **P34** | Settings | Privacy & Consent | DPDP Act disclosures, data retention rules, consent log | FR-003, FR-031 | `GET /v1/families/{id}/consent-records` |
| **P35** | Settings | Security | Manage credentials, active sessions, force session signout | FR-001 | `GET /v1/auth/sessions` |
| **P36** | Settings | Subscription | Server-authoritative entitlement and device quotas | FR-035 | `GET /v1/families/{id}/subscription` |
| **P37** | Settings | Audit Log | Append-only ledger of guardian actions and policy revisions | FR-032 | `GET /v1/families/{id}/audit-log` |
| **P38** | Settings | Account Deletion | Self-serve GDPR/DPDP account and telemetry erasure request | FR-031 | `POST /v1/families/{id}/delete-request` |

### 3.2 Child Companion Application (11 Screens: C01 to C11)

| Screen ID | Module | Screen Name | Functional Purpose & Key Actions | Mapped FR / NFR | API / Contract Target |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **C01** | Onboarding | Child Welcome | Transparent intro: explains family rules; non-covert | FR-003 | Static Content |
| **C02** | Onboarding | Pair Device | Scan parent QR code or enter 6-digit ephemeral token | FR-004 | `POST /v1/device-enrollments/claim` |
| **C03** | Onboarding | Permissions Setup | Transparent rationale before launching system settings | FR-003, FR-012 | Child Agent Local DPC / Perms |
| **C04** | Home | Device Status | Primary home view: connection, sync freshness, active rules | FR-011, FR-014, FR-018 | `GET /v1/devices/{id}/policy` |
| **C05** | Home | Today's Usage | Transparent breakdown of today's screen time & limits | FR-020, FR-021 | Local UsageStats + Sync |
| **C06** | Controls | App Restriction Splash | Explains lock reason (daily limit reached or bedtime active) | FR-021, FR-022 | Local Policy Cache |
| **C07** | Controls | Request Extra Time | Child submits request for 15, 30, or 60 min bonus time | FR-024 | `POST /v1/devices/{id}/extra-time-requests` |
| **C08** | Controls | Request Status | Live status of pending, approved, or denied request | FR-024, FR-025 | `GET /v1/devices/{id}/requests/{id}` |
| **C09** | Controls | Website Block Splash | Transparent notice when web filter blocks an unapproved site | FR-015, FR-016, FR-017 | Local Filtering Engine |
| **C10** | Support | Help & Support | Self-service recovery for network drops & false positives | NFR-011 | Static + Diagnostic Ping |
| **C11** | Support | Privacy Information | Child transparency: details what parents can & cannot see | FR-003 | Static Legal Notice |

---

## 4. UI Design System & Reusable Component Library

* **Visual Direction:** Modern Premium, clean Material 3, light mode baseline, balanced dashboard density.
* **Color Tokens:**
  * `Primary Navy:` `#173B70` (Brand headings, top-bars, primary surfaces)
  * `Accent Blue:` `#2878D0` (Primary action buttons, links, active navigation items)
  * `Success Surface:` `#E8F5EF` / Text `#0D6832` (Confirmed healthy check-ins only)
  * `Warning Surface:` `#FFF0D8` / Text `#8C4A00` (Attention required, permissions missing)
  * `Neutral Background:` `#F2F6FC` (Card surfaces and grouped panels)
  * `Body Text:` `#172B4D` / `Secondary Text:` `#667085`
* **Card Geometry:** `12dp` to `16dp` corner radius with subtle elevation.
* **Touch Targets:** Minimum `48dp` touch target baseline across all buttons and clickable rows.
* **Status Model:** Every policy item and device connection must strictly display one of 7 mutually exclusive states:
  1. `Configured`: Saved in backend, not yet delivered.
  2. `Pending Sync`: Queued for device delivery.
  3. `Acknowledged`: Received and validated by child agent.
  4. `Enforced`: Actively verified on hardware.
  5. `Degraded`: Partially running; permission missing or 3P conflict.
  6. `Unsupported`: Capability unavailable in current operating mode.
  7. `Unknown`: Insufficient telemetry (never claim protection when unknown).

---

## 5. Security & Privacy Risk Register (STRIDE & Indian DPDP Act)

| Risk ID | Threat Category | Threat Description | Architectural Mitigation | Verification Test |
| :--- | :--- | :--- | :--- | :--- |
| **R-01** | Spoofing | Pairing token brute-forced or stolen from screen | 15-min TTL, single-use invalidation upon claim, rate limits (max 3 tries), token stored only as SHA-256 hash | `TC-001`, `UI-007` |
| **R-02** | Tampering | Local SQLite policy cache modified by child on rooted phone | AES-256 encrypted storage (`EncryptedSharedPreferences`), policy SHA-256 checksum verification on every read | `TC-007`, `UI-005` |
| **R-03** | Repudiation | Guardian disputes policy change or unpairing | Immutable append-only `audit_records` ledger with actor UUID, IP hash, and server timestamp | `TC-032`, `UI-016` |
| **R-04** | Info Disclosure | Cross-tenant family access via BOLA API exploit | Backend Spring Security filters enforce strict `family_id` scoping; client-supplied family IDs are never trusted | `TC-002`, `UI-015` |
| **R-05** | Denial of Service | Event flooding via rapid app toggling | Client-side rate-limiting, bounded offline outbox (max 500), server-side deduplication on `(device_id, dedupe_key)` | `TC-004`, `TC-005` |
| **R-06** | Elevation of Privilege | Standard app claims Device Owner privileges | Backend verifies hardware capability facts; never unlocks enterprise APIs without verified DPC provisioning proofs | `TC-019`, `UI-006` |
| **R-07** | Regulatory (DPDP Act) | Processing child data without Verifiable Parental Consent | Onboarding forces explicit guardian consent (Section 9); zero behavioral profiling or advertising tracking | `TC-020`, `UI-013` |
| **R-08** | Regulatory (Play Store) | Rejection for `QUERY_ALL_PACKAGES` or `VpnService` | Explicit Google Play declaration package with documented safety rationale and prominent in-app disclosures | `TC-020`, `UI-012` |

---

## 6. Milestone 0 Acceptance Criteria Checklist

- [x] **Criterion 1 (Traceability):** Every requirement (FR-001 to FR-036, NFRs) is mapped to its user story, component, API, test case, and screen ID (P01–P38, C01–C11).
- [x] **Criterion 2 (Precedence Alignment):** Refined Build Plan controls the 3 core decisions (Dual Operating Modes, Gated Filtering POC, Private Testing).
- [x] **Criterion 3 (Repository Layout):** Clean multi-module architecture defined separating Parent App, Child App, Core Model, Spring Boot Backend, and DB Migrations.
- [x] **Criterion 4 (Database DDL):** PostgreSQL 16 schema designed with strict tenant isolation, UUID primary keys, and immutable audit logs.
- [x] **Criterion 5 (API Breakdown):** REST contracts defined under TLS 1.3 with RFC 7807 problem details and idempotent batch headers.
- [x] **Criterion 6 (Android Feasibility):** Honest platform constraints documented regarding uninstall, force-stop, factory reset, and app launching.
- [x] **Criterion 7 (Web Filtering POC):** Head-to-head test matrix (TC-B01 to TC-B10) designed without TLS decryption.
- [x] **Criterion 8 (No Premature Code):** No production application code generated prior to formal Milestone 0 review and approval.
