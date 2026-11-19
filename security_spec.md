# FamilyGuard Firestore Security Specification (Phase 0 TDD)

## 1. Data Invariants
1. **Strict Family Tenant Isolation:** Every document under `/families/{familyId}` and all subcollections (`children`, `devices`, `requests`, `auditLogs`) is readable and writable exclusively by the verified authenticated guardian (`request.auth.uid == ownerUid` and `request.auth.token.email_verified == true`).
2. **Master Gate Relational Sync:** Every subcollection create, get, update, and delete validates parent family ownership via `get(/databases/$(database)/documents/families/$(familyId)).data.ownerUid == request.auth.uid` and verifies `incoming().familyId == familyId`.
3. **Secure List Queries (Zero Client Trust, Zero O(n) Lookups):** All `allow list` rules explicitly check `resource.data.ownerUid == request.auth.uid && resource.data.familyId == familyId` without invoking `get()` or `exists()`.
4. **Strict Key Allowlisting & Size Bounds:** Every create enforces `keys().hasAll(...) && keys().hasOnly(...)`; every update is wrapped in `isValid[Entity](incoming())` and uses named Action branches with `affectedKeys().hasOnly(...)`. Every string and list has explicit upper bounds.
5. **Immutable Audit Trail:** Documents in `/families/{familyId}/auditLogs/{logId}` are append-only (`allow update, delete: if false;`).
6. **Terminal State Locking:** Devices marked `REVOKED` and ExtraTimeRequests resolved to `APPROVED`, `DENIED`, or `GRANTED_DIRECT` cannot be modified again.
7. **Server-Authoritative Timestamps:** Every `createdAt`, `updatedAt`, and `lastSeenAt` field must equal `request.time`; `createdAt`, `ownerUid`, and `familyId` are immortal/immutable after creation.

## 2. The "Dirty Dozen" Adversarial Payloads (All Must Return PERMISSION_DENIED)
1. **Unauthenticated Read/Write:** Attempt to read `/families/fam-1` with `request.auth == null`.
2. **Unverified Email Write:** Attempt to create `/families/fam-1` with `email_verified: false`.
3. **Cross-Tenant Family Read (BOLA):** User B (`uid-b`) reads User A's `/families/fam-a/children/child-1`.
4. **Identity Spoofing on Create:** User A (`uid-a`) creates `/families/fam-a` with `ownerUid: "uid-b"`.
5. **Shadow / Ghost Field Injection:** Update `/families/fam-a` with extra key `isAdmin: true`.
6. **ID Poisoning:** Create `/families/a$b!c/children/child-1` or document ID > 128 chars.
7. **Denial-of-Wallet Oversized String:** Create child profile with 50KB `displayName` or `blockedDomains` > 50 items.
8. **Orphaned Subcollection Record:** Create `/families/nonexistent-fam/children/c1` where parent family does not exist.
9. **Immutable Field Tampering:** Update `/families/fam-a/children/c1` changing `createdAt` or `ownerUid`.
10. **Client Timestamp Forgery:** Create `/families/fam-a/auditLogs/l1` with backdated `createdAt` != `request.time`.
11. **Terminal State Bypass:** Update an already `APPROVED` request back to `PENDING` or reactivate a `REVOKED` device.
12. **Audit Log Erasure / Mutation:** Attempt to `update` or `delete` `/families/fam-a/auditLogs/l1`.
