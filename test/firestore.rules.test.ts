/**
 * STATIC SPECIFICATION ONLY — NOT AN EXECUTABLE FIRESTORE EMULATOR TEST.
 * Executable Firestore Security Rules tests run against the real Firebase Emulator Suite
 * under `test/firebase-rules/` via `npm run test:rules:emulators`.
 *
 * FamilyGuard v2.1 Adversarial Firestore Security Rules Test Specification (Section 14.1)
 * Documents 16 security invariants covering Guardian vs. Child identity separation,
 * single-use pairing proof-of-secret claims, synchronous revocation, policy immutability,
 * and append-only audit logs.
 */

export interface AdversarialCase {
  id: string;
  section14Ref: string;
  actor: 'UNAUTH' | 'UNVERIFIED_GUARDIAN' | 'CROSS_TENANT_GUARDIAN' | 'ACTIVE_CHILD' | 'REVOKED_CHILD' | 'GUARDIAN_OWNER';
  operation: 'GET' | 'LIST' | 'CREATE' | 'UPDATE' | 'DELETE';
  path: string;
  payload?: Record<string, unknown>;
  expectedResult: 'PERMISSION_DENIED';
  enforcedByRule: string;
}

export const ADVERSARIAL_FIRESTORE_CASES: AdversarialCase[] = [
  {
    id: 'ADV-001',
    section14Ref: 'Unauthenticated family access',
    actor: 'UNAUTH',
    operation: 'GET',
    path: '/families/fam_a',
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'isSignedIn() && existing().ownerUid == request.auth.uid',
  },
  {
    id: 'ADV-002',
    section14Ref: 'Unverified guardian write',
    actor: 'UNVERIFIED_GUARDIAN',
    operation: 'CREATE',
    path: '/families/fam_unverified',
    payload: { ownerUid: 'uid_unverified', familyName: 'Test' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'isVerifiedUser() requires request.auth.token.email_verified == true',
  },
  {
    id: 'ADV-003',
    section14Ref: 'Cross-tenant read (AT-010)',
    actor: 'CROSS_TENANT_GUARDIAN',
    operation: 'GET',
    path: '/families/fam_a/children/child_a',
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'existing().ownerUid == request.auth.uid && isFamilyOwnerByDoc(familyId)',
  },
  {
    id: 'ADV-004',
    section14Ref: 'Child reads family profile / PIN PII (AT-008)',
    actor: 'ACTIVE_CHILD',
    operation: 'GET',
    path: '/families/fam_a',
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: '/families/{familyId} allow get strictly checks existing().ownerUid == request.auth.uid',
  },
  {
    id: 'ADV-005',
    section14Ref: 'Child attempts to publish parent policy',
    actor: 'ACTIVE_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/children/child_a',
    payload: { dailyTotalLimitMinutes: 720, policyVersion: 99 },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: '/children/{childId} allow update requires isVerifiedUser() && isFamilyOwnerByDoc(familyId)',
  },
  {
    id: 'ADV-006',
    section14Ref: 'Child accesses another child policy (AT-027)',
    actor: 'ACTIVE_CHILD',
    operation: 'GET',
    path: '/families/fam_a/children/child_b',
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'isActiveBoundDeviceForChild(familyId, childId) checks deviceAuth.childId == childId',
  },
  {
    id: 'ADV-007',
    section14Ref: 'Revoked device continues cloud access (AT-009)',
    actor: 'REVOKED_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/devices/dev_revoked',
    payload: { status: 'ACTIVE', batteryPercent: 80 },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'existing().status != REVOKED && isActiveBoundDevice checks status != REVOKED',
  },
  {
    id: 'ADV-008',
    section14Ref: 'Pairing-token replay attack',
    actor: 'ACTIVE_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/pairingSessions/sess_claimed',
    payload: { status: 'CLAIMED', claimedByDeviceUid: 'uid_attacker' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'existing().status == OPEN locks CLAIMED sessions terminally',
  },
  {
    id: 'ADV-009',
    section14Ref: 'Expired pairing session claim',
    actor: 'ACTIVE_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/pairingSessions/sess_expired',
    payload: { status: 'CLAIMED', claimProof: 'valid_hash' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'request.time < existing().expiresAt',
  },
  {
    id: 'ADV-010',
    section14Ref: 'Pairing brute-force (mismatched claimProof)',
    actor: 'ACTIVE_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/pairingSessions/sess_open',
    payload: { status: 'CLAIMED', claimProof: '0000000000000000000000000000000000000000000000000000000000000000' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'incoming().claimProof == existing().claimCodeHash',
  },
  {
    id: 'ADV-011',
    section14Ref: 'Extra-field shadow injection',
    actor: 'GUARDIAN_OWNER',
    operation: 'UPDATE',
    path: '/families/fam_a/children/child_a',
    payload: { isAdmin: true, policyVersion: 2 },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'isValidChildProfile keys().hasOnly(...) && affectedKeys().hasOnly(...)',
  },
  {
    id: 'ADV-012',
    section14Ref: 'Client timestamp forgery',
    actor: 'GUARDIAN_OWNER',
    operation: 'CREATE',
    path: '/families/fam_a/auditLogs/log_forged',
    payload: { createdAt: '2020-01-01T00:00:00Z' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'incoming().createdAt == request.time',
  },
  {
    id: 'ADV-013',
    section14Ref: 'Audit log modification / deletion',
    actor: 'GUARDIAN_OWNER',
    operation: 'DELETE',
    path: '/families/fam_a/auditLogs/log_1',
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'allow update: if false; allow delete: if false;',
  },
  {
    id: 'ADV-014',
    section14Ref: 'Child approves own extra-time request / terminal modification',
    actor: 'ACTIVE_CHILD',
    operation: 'UPDATE',
    path: '/families/fam_a/requests/req_1',
    payload: { status: 'APPROVED' },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: '/requests/{requestId} allow update requires isVerifiedUser() && existing().status == PENDING',
  },
  {
    id: 'ADV-015',
    section14Ref: 'Policy version downgrade & immutable revision edit (AT-013)',
    actor: 'GUARDIAN_OWNER',
    operation: 'UPDATE',
    path: '/families/fam_a/children/child_a',
    payload: { policyVersion: 1 },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'incoming().policyVersion >= existing().policyVersion; /policies allow update: if false',
  },
  {
    id: 'ADV-016',
    section14Ref: 'Invalid document ID & oversized payload',
    actor: 'GUARDIAN_OWNER',
    operation: 'CREATE',
    path: '/families/fam_a/children/bad$id..injection',
    payload: { appRules: new Array(60).fill({}) },
    expectedResult: 'PERMISSION_DENIED',
    enforcedByRule: 'isValidId(childId) && data.appRules.size() <= 50',
  },
];
