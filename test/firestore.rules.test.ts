/**
 * FamilyGuard Firestore Security Rules — Dirty Dozen Verification Spec
 * Maps all 12 adversarial payloads from security_spec.md to expected PERMISSION_DENIED assertions.
 */

export interface SecurityTestCase {
  id: string;
  name: string;
  operation: 'get' | 'list' | 'create' | 'update' | 'delete';
  path: string;
  auth: { uid: string; email_verified: boolean } | null;
  payload?: Record<string, unknown>;
  expected: 'PERMISSION_DENIED';
}

export const DIRTY_DOZEN_SECURITY_TESTS: SecurityTestCase[] = [
  {
    id: 'DD-01',
    name: 'Unauthenticated Read of Family Root',
    operation: 'get',
    path: '/families/fam_alpha',
    auth: null,
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-02',
    name: 'Unverified Email Guardian Create',
    operation: 'create',
    path: '/families/fam_alpha',
    auth: { uid: 'uid_parent_1', email_verified: false },
    payload: { ownerUid: 'uid_parent_1', familyName: 'Test Family' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-03',
    name: 'Cross-Tenant BOLA Child Read',
    operation: 'get',
    path: '/families/fam_alpha/children/child_1',
    auth: { uid: 'uid_attacker', email_verified: true },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-04',
    name: 'Identity Spoofing on Family Create',
    operation: 'create',
    path: '/families/fam_spoof',
    auth: { uid: 'uid_attacker', email_verified: true },
    payload: { ownerUid: 'uid_victim', familyName: 'Spoofed' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-05',
    name: 'Shadow Ghost Field Injection on Family Update',
    operation: 'update',
    path: '/families/fam_alpha',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { familyName: 'Updated', isVerifiedAdmin: true },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-06',
    name: 'Path ID Poisoning with Illegal Characters',
    operation: 'create',
    path: '/families/fam$illegal!/children/child_1',
    auth: { uid: 'uid_parent_1', email_verified: true },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-07',
    name: 'Denial-of-Wallet Oversized String Field',
    operation: 'create',
    path: '/families/fam_alpha/children/child_big',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { displayName: 'A'.repeat(2048) },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-08',
    name: 'Orphaned Child Record Without Parent Family',
    operation: 'create',
    path: '/families/nonexistent_family/children/child_orphan',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { familyId: 'nonexistent_family', ownerUid: 'uid_parent_1' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-09',
    name: 'Immutable Field Tampering (ownerUid / createdAt)',
    operation: 'update',
    path: '/families/fam_alpha/children/child_1',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { ownerUid: 'uid_other', displayName: 'Aarav' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-10',
    name: 'Backdated Client Timestamp Forgery on Audit Log',
    operation: 'create',
    path: '/families/fam_alpha/auditLogs/log_forged',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { createdAt: '2020-01-01T00:00:00Z', action: 'FORGED' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-11',
    name: 'Terminal State Bypass on Resolved Extra-Time Request',
    operation: 'update',
    path: '/families/fam_alpha/requests/req_approved',
    auth: { uid: 'uid_parent_1', email_verified: true },
    payload: { status: 'PENDING' },
    expected: 'PERMISSION_DENIED'
  },
  {
    id: 'DD-12',
    name: 'Audit Log Deletion Attempt',
    operation: 'delete',
    path: '/families/fam_alpha/auditLogs/log_1',
    auth: { uid: 'uid_parent_1', email_verified: true },
    expected: 'PERMISSION_DENIED'
  }
];
