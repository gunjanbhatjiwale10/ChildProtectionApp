# FamilyGuard™ v3.1 Security Specification & Payload-First TDD

Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.

## 1. Data & Identity Separation Invariants
1. **Strict Multi-Tenant Isolation (FR-03, FR-05)**: No user or device may read or write any document outside its own `/families/{familyId}` hierarchy. Client-supplied `familyId`, `ownerUid`, `role`, or `isAdmin` are never trusted without checking authoritative stored documents.
2. **Controlled 100-Family Pilot Enrollment & Atomic Family Bootstrap (FR-02, Phases 2–3)**:
   - Exactly 100 cumulative single-use invitation slots are pre-provisioned out-of-band via Firebase Console (or an owner-run trusted offline runbook) in `/pilotInvitations/{invitationId}` storing only `codeHash` (SHA-256 hex, never plaintext).
   - **Hard Starter-Tier Quota Boundary (Phase 3)**: `/pilotInvitations/{invitationId}` enforces `allow create: if false;` and `allow delete: if false;` for **ALL** client SDK users (including `platformAdmin` and the Support Web Console). Client-side UI counts are never a security boundary.
   - Ordinary clients cannot list, create, revoke, or delete invitation inventory. `AVAILABLE -> REVOKED` / `EXPIRED` transitions are admin-only and strictly terminal (retired slots do not automatically reopen a new slot; claimed slots can never be erased or reused).
   - Deterministic top-level `/guardianFamilyIndex/{ownerUid}` enforces at most one owned family workspace per verified parent UID without Cloud Functions. `guardianFamilyIndex` is strictly non-listable, immutable (`allow update: if false`), and deletable only when the referenced family no longer exists after commit.
   - New v3.1 family creation executes as ONE single atomic commit coupling `/pilotInvitations/{invitationId}` (`AVAILABLE -> CLAIMED` with `getAfter()` linkage), `/guardianFamilyIndex/{ownerUid}`, `/families/{familyId}`, `/families/{familyId}/members/{uid}` (`PRIMARY_GUARDIAN`), initial `/families/{familyId}/children/{childId}` (with strictly validated `ageBand`), and initial `/families/{familyId}/policies/{policyId}`.
   - Existing grandfathered v3.0 single-family owners may create `/guardianFamilyIndex/{ownerUid}` once (`bootstrapMode: 'GRANDFATHERED_V30'`) pointing to their pre-existing owned family without claiming a pilot slot; multi-family legacy anomalies halt for manual recovery.
3. **Guardian Membership Governance (FR-04)**:
   - `/families/{familyId}/members/{memberUid}` enforces `PRIMARY_GUARDIAN`, `GUARDIAN`, and `READ_ONLY_GUARDIAN`.
   - Unauthorized users cannot add themselves or self-promote to `PRIMARY_GUARDIAN`. Child device UIDs are never treated as guardian members.
4. **Unified App Role Isolation & Child Device Separation (FR-06, FR-09)**:
   - Child devices authenticate with isolated Firebase Anonymous Auth UIDs bound atomically during single-use `pairingSessions/{sessionId}` claims (`PENDING`/`OPEN` -> `CLAIMED`; `EXPIRED`/`CANCELLED` terminal).
   - Child devices are strictly **DENIED** reading `/families/{familyId}`, `members`, `feedback`, `diagnosticReports`, other children, or other devices; **DENIED** publishing policies, approving requests, or deleting family data.
   - Revoked devices (`devices/{deviceId}.status == 'REVOKED'` or `deviceAuth/{uid}.status == 'REVOKED'`) immediately lose all cloud write permissions.
5. **Feedback Privacy & Support Triage Isolation (FR-11, FR-12, FR-13)**:
   - Parents may create feedback (`status == 'SUBMITTED'` only) and read only their own family's feedback and opt-in sanitized `diagnosticReports`.
   - Parents can never set feedback status to `RESOLVED` or self-assign `platformAdmin`.
   - Cross-family Support Triage reads and status transitions are strictly restricted to verified `platformAdmin` allowlist entries (strictly non-writable by clients).
6. **Immutability, Anti-Rollback & Verifiable Deletion (FR-08, FR-15)**:
   - `policies/{policyId}` and `auditLogs/{logId}` deny client `update`; `children/{childId}.policyVersion` is strictly monotonic.
   - Extra-time approvals enforce a 15-minute server-side TTL (`request.time <= existing().createdAt + duration.value(15, 'm')`).
   - Only the verified Family Owner may execute verifiable family deletion.

## 2. Adversarial Security Test Matrix ("Dirty Dozen+" — Covering Section 6.5 & T01–T40)
1. **Unauthenticated Read/Write**: `GET /families/fam_1` with `auth = null` -> `PERMISSION_DENIED`.
2. **Unverified Guardian Write**: `CREATE /families/fam_1` with `email_verified = false` -> `PERMISSION_DENIED`.
3. **Cross-Family Read**: Guardian B (`uid_b`) reads `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
4. **Cross-Family Write**: Guardian B (`uid_b`) updates `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
5. **Owner UID Reassignment**: Guardian A attempts to update `/families/fam_a` changing `ownerUid` -> `PERMISSION_DENIED`.
6. **Member Role Self-Promotion**: Non-owner or `GUARDIAN` attempts to create/update `members/{uid}` to `PRIMARY_GUARDIAN` -> `PERMISSION_DENIED`.
7. **Child Reads Family Profile / PII**: Active Child (`device_uid_1`) reads `/families/fam_a` or `/families/fam_a/members/uid_a` -> `PERMISSION_DENIED`.
8. **Child Reads Other Devices or Sibling Policy**: Child bound to `child_a`/`dev_1` reads `children/child_b` or `devices/dev_2` -> `PERMISSION_DENIED`.
9. **Child Publishes Policy**: Active Child (`device_uid_1`) updates `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
10. **Revoked Device Write**: Revoked Child (`status == 'REVOKED'`) writes `devices/dev_1`, `telemetry`, `syncCursors`, or `requests` -> `PERMISSION_DENIED`.
11. **Expired / Cancelled / Replayed Pairing Claim**: Child attempts to claim `EXPIRED`, `CANCELLED`, or already-`CLAIMED` `pairingSessions/{sessionId}` -> `PERMISSION_DENIED`.
12. **Simultaneous Pairing Claims**: Two child devices concurrently claim the same `OPEN` session -> Firestore transaction serialization permits strictly one winner; second fails with `PERMISSION_DENIED` / conflict.
13. **Pilot Invitation Replay**: Parent B attempts to claim already-`CLAIMED` `/pilotInvitations/inv_1` -> `PERMISSION_DENIED`.
14. **101st Pilot Family Enrollment**: Parent attempts to create `/families/fam_101` without an `AVAILABLE` unexpired invitation -> `PERMISSION_DENIED`.
15. **Client Modifies Invitation Inventory**: Ordinary parent attempts `list`, `create`, `delete`, or status forge on `/pilotInvitations/*` -> `PERMISSION_DENIED`.
16. **Feedback Cross-Family Read**: Family B reads `/families/fam_a/feedback/fb_1` or `/families/fam_a/diagnosticReports/diag_1` -> `PERMISSION_DENIED`.
17. **Parent Self-Resolves Feedback**: Family A updates `/families/fam_a/feedback/fb_1` setting `status: 'RESOLVED'` -> `PERMISSION_DENIED`.
18. **Parent Self-Assigns Support/Admin**: Parent writes `/platformAdmin/{uid}` or injects `isAdmin: true` into any document -> `PERMISSION_DENIED`.
19. **Email Spoofing Without Verification**: Unverified user matching admin email attempts Support Triage read/write -> `PERMISSION_DENIED`.
20. **Audit Log Update**: Guardian or Child updates `/families/fam_a/auditLogs/log_1` -> `PERMISSION_DENIED`.
21. **Immutable Policy History Update**: Guardian or Child updates `/families/fam_a/policies/pol_1` -> `PERMISSION_DENIED`.
22. **Unknown/Shadow Field Injection & Client Timestamp Forgery**: Payload adds ghost key or backdates `updatedAt != request.time` -> `PERMISSION_DENIED`.
