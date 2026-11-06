import { ApiEngine, db, verifyJwt, signJwt } from '../src/backend/apiEngine';

interface TestAssertion {
  testName: string;
  passed: boolean;
  expected: string;
  actual: string;
  details?: string;
}

const assertions: TestAssertion[] = [];

function assert(testName: string, condition: boolean, expected: string, actual: string, details?: string) {
  assertions.push({
    testName,
    passed: condition,
    expected,
    actual,
    details
  });
}

export function runBackendIntegrationTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD BACKEND INTEGRATION TEST SUITE ---');

  // TEST 1: TC-001 Guardian Registration Validation (DPDP Act Consent)
  const regNoConsent = ApiEngine.register({
    email: 'parent1@example.com',
    password: 'Password123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: false
  });
  assert(
    'TC-001a: Registration Rejects Missing DPDP Consent',
    regNoConsent.status === 400 && regNoConsent.body.invalidFields?.acceptTermsAndPrivacy !== undefined,
    'HTTP 400 with acceptTermsAndPrivacy validation error',
    `HTTP ${regNoConsent.status}`
  );

  // TEST 2: TC-001b Password Length Policy Enforcement
  const regShortPass = ApiEngine.register({
    email: 'parent1@example.com',
    password: 'short',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true
  });
  assert(
    'TC-001b: Registration Rejects Password < 8 characters',
    regShortPass.status === 400 && regShortPass.body.invalidFields?.password !== undefined,
    'HTTP 400 with password validation error',
    `HTTP ${regShortPass.status}`
  );

  // TEST 3: TC-001c Successful Registration & 15-Minute JWT Token Issuance
  const regValid = ApiEngine.register({
    email: 'parent1@example.com',
    password: 'StrongPassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Family'
  });
  const tokenValid = verifyJwt(regValid.body?.accessToken || '');
  assert(
    'TC-001c: Valid Registration Issues 15-min JWT Token and Creates Family Tenant',
    regValid.status === 201 && tokenValid.valid === true && regValid.body.expiresInSeconds === 900,
    'HTTP 201 with valid JWT expiring in 900 seconds',
    `HTTP ${regValid.status}, valid=${tokenValid.valid}`
  );

  const familyAId = regValid.body.parent.familyId;
  const tokenA = regValid.body.accessToken;

  // TEST 4: TC-001d Duplicate Registration Prevention
  const regDuplicate = ApiEngine.register({
    email: 'parent1@example.com',
    password: 'StrongPassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true
  });
  assert(
    'TC-001d: Registration Rejects Duplicate Email (HTTP 409 Conflict)',
    regDuplicate.status === 409 && regDuplicate.body.type.includes('DUPLICATE_ACCOUNT'),
    'HTTP 409 Conflict',
    `HTTP ${regDuplicate.status}`
  );

  // TEST 5: TC-002 Authentication & Credential Verification
  const loginWrongPass = ApiEngine.login({
    email: 'parent1@example.com',
    password: 'WrongPassword!'
  });
  assert(
    'TC-002a: Login Denies Incorrect Password (HTTP 401 Unauthorized)',
    loginWrongPass.status === 401 && loginWrongPass.body.type.includes('INVALID_CREDENTIALS'),
    'HTTP 401 Unauthorized',
    `HTTP ${loginWrongPass.status}`
  );

  const loginSuccess = ApiEngine.login({
    email: 'parent1@example.com',
    password: 'StrongPassword123!'
  });
  assert(
    'TC-002b: Login Returns Fresh Scoped Access Token',
    loginSuccess.status === 200 && loginSuccess.body.accessToken !== undefined,
    'HTTP 200 with JWT',
    `HTTP ${loginSuccess.status}`
  );

  // Register Family B (Second Tenant)
  const regFamilyB = ApiEngine.register({
    email: 'parent2@example.com',
    password: 'Password456!Secure',
    fullName: 'Priya Patel',
    acceptTermsAndPrivacy: true,
    familyName: 'Patel Family'
  });
  const familyBId = regFamilyB.body.parent.familyId;
  const tokenB = regFamilyB.body.accessToken;

  // TEST 6: TC-003 STRICT TENANT BOUNDARY TEST (BOLA Prevention)
  // Family A attempts to access Family B data
  const crossFamilyAccess = ApiEngine.getFamily(familyBId, `Bearer ${tokenA}`);
  assert(
    'TC-003: Cross-Tenant Access Prohibited (Family A accessing Family B returns 403 Forbidden)',
    crossFamilyAccess.status === 403 && crossFamilyAccess.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 Forbidden with RFC 7807 CROSS_TENANT_FORBIDDEN',
    `HTTP ${crossFamilyAccess.status}: ${crossFamilyAccess.body?.type}`
  );

  // Legitimate Family B access works
  const familyBAccess = ApiEngine.getFamily(familyBId, `Bearer ${tokenB}`);
  assert(
    'TC-003b: Authorized Tenant Access Succeeds',
    familyBAccess.status === 200 && familyBAccess.body.id === familyBId,
    `HTTP 200 for family ${familyBId}`,
    `HTTP ${familyBAccess.status}`
  );

  // TEST 7: TC-004 Child Profile Addition & Privacy Age Band Enforcement
  const addChildInvalid = ApiEngine.addChild(familyAId, {
    displayName: 'Aarav',
    ageBand: 'INVALID_AGE_BAND'
  }, `Bearer ${tokenA}`);
  assert(
    'TC-004a: Add Child Rejects Invalid Age Band',
    addChildInvalid.status === 400,
    'HTTP 400 Validation Error',
    `HTTP ${addChildInvalid.status}`
  );

  const addChildSuccess = ApiEngine.addChild(familyAId, {
    displayName: 'Aarav Sharma',
    ageBand: '9_TO_12',
    avatarId: 'avatar_bear'
  }, `Bearer ${tokenA}`);
  assert(
    'TC-004b: Add Child Successfully Creates Profile',
    addChildSuccess.status === 201 && addChildSuccess.body.ageBand === '9_TO_12',
    'HTTP 201 with ageBand 9_TO_12',
    `HTTP ${addChildSuccess.status}`
  );

  // TEST 8: TC-005 Cryptographic Token Tampering & Expiry
  const tamperedToken = `${tokenA.substring(0, tokenA.length - 6)}ABCDEF`;
  const tamperedResult = verifyJwt(tamperedToken);
  assert(
    'TC-005a: Cryptographic Signature Tampering Detected',
    tamperedResult.valid === false && tamperedResult.error === 'Invalid signature',
    'valid=false, error=Invalid signature',
    `valid=${tamperedResult.valid}, error=${tamperedResult.error}`
  );

  const expiredToken = signJwt({ sub: 'user-123', family_id: familyAId }, -10); // 10 seconds in past
  const expiredResult = verifyJwt(expiredToken);
  assert(
    'TC-005b: Expired Token Rejected',
    expiredResult.valid === false && expiredResult.error === 'Token expired',
    'valid=false, error=Token expired',
    `valid=${expiredResult.valid}, error=${expiredResult.error}`
  );

  // TEST 9: TC-006 Audit Trail Ledger
  const auditEntries = db.auditRecords.filter(a => a.familyId === familyAId);
  const hasRegistrationAudit = auditEntries.some(a => a.action === 'GUARDIAN_REGISTERED');
  const hasCrossTenantAudit = db.auditRecords.some(a => a.action === 'CROSS_TENANT_ACCESS_ATTEMPT');
  assert(
    'TC-006: Immutable Audit Ledger Captures Actions (Registration & Rejected Cross-Tenant Attempt)',
    hasRegistrationAudit && hasCrossTenantAudit,
    'Audit ledger contains GUARDIAN_REGISTERED and CROSS_TENANT_ACCESS_ATTEMPT',
    `Recorded audit count: ${db.auditRecords.length}`
  );

  console.log('--- TEST EXECUTION COMPLETE ---');
  let passCount = 0;
  for (const a of assertions) {
    if (a.passed) {
      passCount++;
      console.log(`[PASS] ${a.testName}`);
    } else {
      console.error(`[FAIL] ${a.testName} (Expected: ${a.expected}, Actual: ${a.actual})`);
    }
  }

  console.log(`\nSUMMARY: ${passCount} / ${assertions.length} TESTS PASSED (${Math.round((passCount / assertions.length) * 100)}%)\n`);
  return { passCount, total: assertions.length, assertions };
}

// Run immediately if executed via CLI
if (
  typeof process !== 'undefined' &&
  process &&
  Array.isArray(process.argv) &&
  process.argv[1] &&
  typeof import.meta !== 'undefined' &&
  import.meta.url === `file://${process.argv[1]}`
) {
  runBackendIntegrationTestSuite();
}
