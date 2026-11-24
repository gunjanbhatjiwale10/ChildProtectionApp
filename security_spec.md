# FamilyGuard v3.0 P0 Security Specification & Payload-First TDD

Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.

## 1. Data & Identity Separation Invariants
1. **Strict Multi-Tenant Isolation**: No user or device may read or write any document outside its own `/families/{familyId}` hierarchy.
2. **Unified App Role Isolation (Rev 1.1) & Guardian vs. Child Separation**:
   - Guardians authenticate via verified Firebase Auth (`request.auth.token.email_verified == true`, supporting Google Sign-In on Web and Email/Password in-app on Android & Web) and match `families/{familyId}.ownerUid == request.auth.uid`.
   - Child Mode devices authenticate via an isolated per-device Firebase Auth UID (`deviceAuthUid`), bound atomically during a single-use `pairingSessions/{sessionId}` claim to `/families/{familyId}/deviceAuth/{deviceAuthUid}` and `/families/{familyId}/devices/{deviceId}`.
   - Child devices are **DENIED** reading `/families/{familyId}`, **DENIED** writing `children/{childId}` or `policies/{policyId}`, **DENIED** reading another child's policy, **DENIED** approving extra-time requests, **DENIED** deleting family data, and **DENIED** revoking devices.
3. **Parent-App-Generated Pairing Credentials (Rev 1.2)**:
   - Parent Mode generates a 256-bit `SecureRandom` secret and registers only its SHA-256 `claimCodeHash` with `status == 'PENDING'` (or backward-compatible `'OPEN'`) and finite `expiresAt`.
   - Raw pairing secret is never stored in Firestore documents; Firestore Security Rules verify `claimProof == existing().claimCodeHash`, `request.time < existing().expiresAt`, single-use `PENDING/OPEN -> CLAIMED` transition, and atomic sibling creation of `deviceAuth/{uid}` and `devices/{deviceId}`.
4. **Asymmetric Policy Signing (ADR-003)**:
   - `families/{familyId}.policyPublicKeySpkiB64` stores only the Guardian's ECDSA P-256 public key; private signing key never leaves Guardian storage and is never present in Child Mode.
   - `children/{childId}.policyVersion` is strictly monotonic (`incoming().policyVersion >= existing().policyVersion`).
5. **Two-Way Reconciliation Cursors (`syncCursors/{deviceId}`, P0-2)**:
   - Bound Child devices may create/update ONLY their own `syncCursors/{deviceId}` matching `isActiveBoundDevice(familyId, deviceId)`.
   - Revoked devices lose `syncCursors` read/write immediately.
6. **Verifiable Privacy Deletion (`FG30-FR-030`)**:
   - Verified Family Owner (`ownerUid == request.auth.uid`) may delete family subcollection documents and root family document to execute full verifiable deletion; Child devices are strictly denied `delete` on every collection.

## 2. Adversarial "Dirty Dozen+" Payloads
1. **Unauthenticated Family Read**: `GET /families/fam_1` with `auth = null` -> `PERMISSION_DENIED`.
2. **Unverified Guardian Write**: `CREATE /families/fam_1` with `email_verified = false` -> `PERMISSION_DENIED`.
3. **Cross-Tenant Family Read**: Guardian B (`uid_b`) reads `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
4. **Child Reads Family Profile (PII/PIN Leak)**: Active Child (`device_uid_1`) reads `/families/fam_a` -> `PERMISSION_DENIED`.
5. **Child Publishes/Modifies Policy**: Active Child (`device_uid_1`) updates `/families/fam_a/children/child_a` -> `PERMISSION_DENIED`.
6. **Child Reads Sibling Policy**: Child bound to `child_a` reads `/families/fam_a/children/child_b` -> `PERMISSION_DENIED`.
7. **Revoked Device Telemetry / SyncCursor Write**: Revoked Child (`status == 'REVOKED'`) updates `/families/fam_a/devices/dev_1` or `syncCursors/dev_1` -> `PERMISSION_DENIED`.
8. **Pairing Session Replay Attack**: Device 2 tries to claim already-`CLAIMED` `pairingSessions/sess_1` -> `PERMISSION_DENIED`.
9. **Expired Pairing Claim**: Device tries to claim `pairingSessions/sess_exp` where `request.time >= expiresAt` -> `PERMISSION_DENIED`.
10. **Pairing Brute Force (Wrong 256-Bit Secret Hash)**: Device claims `PENDING` session with mismatched `claimProof` -> `PERMISSION_DENIED`.
11. **Shadow Field Injection**: Guardian or Child injects `"isAdmin": true` into `devices/dev_1`, `syncCursors/dev_1`, or `children/child_a` -> `PERMISSION_DENIED`.
12. **Client Timestamp Forgery**: Payload supplies `updatedAt: 2020-01-01T00:00:00Z` instead of `request.time` -> `PERMISSION_DENIED`.
13. **Child Deletes Family Data**: Bound Child attempts `delete` on `/families/fam_a` or any subcollection -> `PERMISSION_DENIED`.
14. **Audit Log Modification**: Guardian or Child attempts `update` on `/families/fam_a/auditLogs/log_1` -> `PERMISSION_DENIED`.
15. **Policy Version Downgrade**: Update `children/child_a` with `policyVersion = existing - 1` -> `PERMISSION_DENIED`.
16. **Cross-Device SyncCursor Poisoning**: Child bound to `dev_1` attempts to write `syncCursors/dev_2` -> `PERMISSION_DENIED`.
