# FamilyGuard v2.1 Security Specification & Payload-First TDD

## 1. Data & Identity Separation Invariants
1. **Strict Multi-Tenant Isolation**: No user or device may read or write any document outside its own `/families/{familyId}` hierarchy.
2. **Guardian vs. Child Device Separation (Section 3.5 & AT-008)**:
   - Guardians authenticate via Google Sign-In (`request.auth.token.email_verified == true`) and match `families/{familyId}.ownerUid == request.auth.uid`.
   - Child devices authenticate via an isolated per-device Firebase Auth UID (`deviceAuthUid`), bound atomically during a single-use 15-minute `pairingSessions/{sessionId}` claim to `/families/{familyId}/deviceAuth/{deviceAuthUid}` and `/families/{familyId}/devices/{deviceId}`.
   - Child devices are **DENIED** reading `/families/{familyId}`, **DENIED** writing `children/{childId}` or `policies/{policyId}`, **DENIED** reading another child's policy, **DENIED** approving extra-time requests, and **DENIED** revoking devices.
3. **Instant Synchronous Revocation (AT-009)**: Once `devices/{deviceId}.status == 'REVOKED'` (and `deviceAuth/{authUid}.status == 'REVOKED'`), all subsequent Child device reads and writes immediately return `PERMISSION_DENIED`.
4. **Monotonic Policy Versioning & Immutability (AT-013)**: `children/{childId}.policyVersion` can never decrease, and `policies/{policyId}` snapshots are strictly append-only (`update` and `delete` denied for all).
5. **Single-Use Time-Limited Pairing (Section 3.3)**: `pairingSessions/{sessionId}` cannot be listed by non-guardians, cannot be read by non-guardians, cannot be claimed after `expiresAt`, cannot be claimed without matching `claimCodeHash`, and locks terminally once `status == 'CLAIMED'` or `'EXPIRED'`.
6. **Append-Only Audit & Deduplicated Telemetry**: `auditLogs/{logId}` and `telemetry/{eventId}` allow `create` only (`update` and `delete` permanently denied).

## 2. Adversarial "Dirty Dozen+" Payloads (Section 14.1)
1. **Unauthenticated Family Read**: `GET /families/fam_1` with `auth = null` -> `PERMISSION_DENIED`.
2. **Unverified Guardian Write**: `CREATE /families/fam_1` with `email_verified = false` -> `PERMISSION_DENIED`.
3. **Cross-Tenant Family Read**: Guardian B (`uid_b`) reads `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
4. **Child Reads Family Profile (PII/PIN Leak)**: Active Child (`device_uid_1`) reads `/families/fam_a` -> `PERMISSION_DENIED`.
5. **Child Publishes/Modifies Policy**: Active Child (`device_uid_1`) updates `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
6. **Child Reads Sibling Policy**: Child bound to `child_a` reads `/families/fam_a/children/child_b` -> `PERMISSION_DENIED`.
7. **Revoked Device Telemetry Write**: Revoked Child (`status == 'REVOKED'`) updates `/families/fam_a/devices/dev_1` -> `PERMISSION_DENIED`.
8. **Pairing Session Replay Attack**: Device 2 tries to claim already-`CLAIMED` `pairingSessions/sess_1` -> `PERMISSION_DENIED`.
9. **Expired Pairing Claim**: Device tries to claim `pairingSessions/sess_exp` where `request.time >= expiresAt` -> `PERMISSION_DENIED`.
10. **Pairing Brute Force (Wrong Code Hash)**: Device claims `OPEN` session with mismatched `claimCodeHash` -> `PERMISSION_DENIED`.
11. **Shadow Field Injection**: Guardian or Child injects `"isAdmin": true` into `devices/dev_1` or `children/child_a` -> `PERMISSION_DENIED`.
12. **Client Timestamp Forgery**: Payload supplies `updatedAt: 2020-01-01T00:00:00Z` instead of `request.time` -> `PERMISSION_DENIED`.
13. **Audit Log Tampering**: Guardian or Child attempts `update` or `delete` on `/families/fam_a/auditLogs/log_1` -> `PERMISSION_DENIED`.
14. **Terminal Request Escalation**: Child attempts to update `requests/req_1` from `PENDING` to `APPROVED`, or Guardian modifies already-`APPROVED` request -> `PERMISSION_DENIED`.
15. **Policy Version Downgrade**: Update `children/child_a` with `policyVersion = existing - 1` -> `PERMISSION_DENIED`.
16. **ID Poisoning & Oversized Payload**: Document ID > 128 chars or containing invalid symbols, or `appRules.size() > 50` -> `PERMISSION_DENIED`.
