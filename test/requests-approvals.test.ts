import {
  ApiEngine,
  db
} from '../src/backend/apiEngine';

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

export function runRequestsApprovalsTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD MILESTONE 5: REQUESTS & APPROVALS TEST SUITE ---');

  // SETUP: Guardian Rajesh Sharma
  const regRes = ApiEngine.register({
    email: 'rajesh.requests@example.com',
    password: 'SecurePassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Family'
  });
  const guardianToken = regRes.body.accessToken;
  const familyId = regRes.body.parent.familyId;

  // Child: Arjun Sharma
  const childRes = ApiEngine.addChild(
    familyId,
    { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
    `Bearer ${guardianToken}`
  );
  const childId = childRes.body.id;

  // Enrolled child device
  const pairSession = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`).body;
  const enrollRes = ApiEngine.claimDeviceEnrollment({
    token: pairSession.token,
    hardwareModel: 'Pixel 8a',
    osVersion: 'Android 14',
    sdkInt: 34,
    agentVersion: '1.2.0',
    isDeviceOwner: false
  });
  const deviceId = enrollRes.body.deviceId;
  const deviceToken = enrollRes.body.deviceJwt;

  // =========================================================================
  // TC-015: Child Extra-Time Request Creation with 15-Minute TTL
  // =========================================================================
  const reqRes1 = ApiEngine.createExtraTimeRequest(
    deviceId,
    {
      packageName: 'com.roblox.client',
      appName: 'Roblox',
      requestedMinutes: 30,
      reason: 'Finishing an online project with school group'
    },
    `Bearer ${deviceToken}`
  );

  const req1 = reqRes1.body;
  const now = Date.now();
  const expiresAtMillis = new Date(req1.expiresAt).getTime();
  const expectedTtlMillis = 15 * 60 * 1000;
  const actualTtlDiff = Math.abs(expiresAtMillis - now - expectedTtlMillis);

  assert(
    'TC-015a: Request Created with HTTP 201 and Status PENDING',
    reqRes1.status === 201 && req1.status === 'PENDING',
    'HTTP 201 with status=PENDING',
    `HTTP ${reqRes1.status}, status=${req1.status}`
  );

  assert(
    'TC-015b: 15-Minute (900s) TTL Calculation Verified',
    actualTtlDiff < 2000 && req1.ttlSeconds === 900,
    'TTL equals 900 seconds (+/- 2s)',
    `ttlSeconds=${req1.ttlSeconds}, diff=${actualTtlDiff}ms`
  );

  // =========================================================================
  // TC-016: Request Deduplication (FR-024 / UI-010)
  // =========================================================================
  const dupReqRes = ApiEngine.createExtraTimeRequest(
    deviceId,
    {
      packageName: 'com.roblox.client',
      appName: 'Roblox',
      requestedMinutes: 45,
      reason: 'Spamming request button'
    },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-016: Duplicate Active Request Rejected with HTTP 409 Conflict',
    dupReqRes.status === 409 && dupReqRes.body.type.includes('REQUEST_ALREADY_PENDING'),
    'HTTP 409 REQUEST_ALREADY_PENDING',
    `HTTP ${dupReqRes.status}, title=${dupReqRes.body?.title}`
  );

  // =========================================================================
  // TC-017: TTL Expiration and Approval Rejection
  // =========================================================================
  // Create an expired request manually in DB
  const expiredReqId = 'expired-req-uuid-test';
  db.extraTimeRequests.set(expiredReqId, {
    id: expiredReqId,
    familyId,
    childId,
    deviceId,
    packageName: 'com.google.android.youtube',
    appName: 'YouTube',
    requestedMinutes: 20,
    status: 'PENDING',
    requestedAt: new Date(Date.now() - 20 * 60 * 1000).toISOString(),
    expiresAt: new Date(Date.now() - 5 * 60 * 1000).toISOString() // Expired 5 min ago
  });

  const decideExpiredRes = ApiEngine.decideExtraTimeRequest(
    expiredReqId,
    { decision: 'APPROVE', minutesGranted: 20 },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-017: Expired Request Cannot Be Approved (HTTP 410 REQUEST_EXPIRED)',
    decideExpiredRes.status === 410 && decideExpiredRes.body.type.includes('REQUEST_EXPIRED'),
    'HTTP 410 ProblemDetails with REQUEST_EXPIRED',
    `HTTP ${decideExpiredRes.status}, title=${decideExpiredRes.body?.title}`
  );

  // =========================================================================
  // TC-018: Guardian Approval Creates Signed Grant Without Base Policy Drift
  // =========================================================================
  // Baseline policy version before approval
  const policyBefore = ApiEngine.getPolicy(familyId, childId, `Bearer ${guardianToken}`).body;
  const versionBefore = policyBefore.version;

  const decideApproveRes = ApiEngine.decideExtraTimeRequest(
    req1.id,
    {
      decision: 'APPROVE',
      minutesGranted: 30,
      note: 'Good job finishing homework',
      biometricVerified: true
    },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-018a: Guardian Decision Approves with HTTP 200',
    decideApproveRes.status === 200 && decideApproveRes.body.status === 'APPROVED',
    'HTTP 200 with status=APPROVED',
    `HTTP ${decideApproveRes.status}, status=${decideApproveRes.body?.status}`
  );

  assert(
    'TC-018b: Cryptographic Grant Signature Generated',
    typeof decideApproveRes.body.grant?.grantSignature === 'string' &&
      decideApproveRes.body.grant.grantSignature.length > 20,
    'Cryptographic HMAC signature present in grant',
    `Signature: ${decideApproveRes.body.grant?.grantSignature?.substring(0, 16)}...`
  );

  // Verify Base Policy DID NOT Drift
  const policyAfter = ApiEngine.getPolicy(familyId, childId, `Bearer ${guardianToken}`).body;
  assert(
    'TC-018c: Zero Policy Drift — Base Policy Version Unchanged',
    policyAfter.version === versionBefore,
    `Base policy version remains v${versionBefore}`,
    `versionBefore=v${versionBefore}, versionAfter=v${policyAfter.version}`
  );

  // =========================================================================
  // TC-019: Guardian Rejection of Extra-Time Request
  // =========================================================================
  const reqRes2 = ApiEngine.createExtraTimeRequest(
    deviceId,
    {
      packageName: 'com.instagram.android',
      appName: 'Instagram',
      requestedMinutes: 60,
      reason: 'Browsing reels'
    },
    `Bearer ${deviceToken}`
  );

  const decideRejectRes = ApiEngine.decideExtraTimeRequest(
    reqRes2.body.id,
    { decision: 'REJECT', note: 'Bedtime is soon' },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-019a: Guardian Rejection Accepted with HTTP 200',
    decideRejectRes.status === 200 && decideRejectRes.body.status === 'REJECTED',
    'HTTP 200 with status=REJECTED',
    `HTTP ${decideRejectRes.status}, status=${decideRejectRes.body?.status}`
  );

  const auditEvents = db.auditRecords.map((r) => r.action);
  assert(
    'TC-019b: Audit Trail Captured Request, Approval, and Rejection',
    auditEvents.includes('EXTRA_TIME_REQUESTED') &&
      auditEvents.includes('EXTRA_TIME_APPROVED') &&
      auditEvents.includes('EXTRA_TIME_REJECTED'),
    'Audit includes REQUESTED, APPROVED, and REJECTED events',
    `Recorded events: ${auditEvents.filter((a) => a.startsWith('EXTRA_TIME')).join(', ')}`
  );

  // =========================================================================
  // TC-020: Cross-Tenant Protection on Requests & Decisions
  // =========================================================================
  const foreignReg = ApiEngine.register({
    email: 'foreign.parent.requests@example.com',
    password: 'Password123!',
    fullName: 'Foreign Guardian',
    acceptTermsAndPrivacy: true,
    familyName: 'Foreign Family'
  });
  const foreignToken = foreignReg.body.accessToken;

  // New request to test foreign tampering
  const reqRes3 = ApiEngine.createExtraTimeRequest(
    deviceId,
    { packageName: 'org.khanacademy.android', appName: 'Khan Academy', requestedMinutes: 30 },
    `Bearer ${deviceToken}`
  );

  const foreignDecisionRes = ApiEngine.decideExtraTimeRequest(
    reqRes3.body.id,
    { decision: 'APPROVE', minutesGranted: 30 },
    `Bearer ${foreignToken}`
  );

  assert(
    'TC-020: Foreign Guardian Approval Forbidden (HTTP 403 BOLA Prevention)',
    foreignDecisionRes.status === 403 && foreignDecisionRes.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 CROSS_TENANT_FORBIDDEN',
    `HTTP ${foreignDecisionRes.status}`
  );

  // =========================================================================
  // TC-021: Child Device Active Grants Sync
  // =========================================================================
  const activeGrantsRes = ApiEngine.getActiveGrants(deviceId, `Bearer ${deviceToken}`);
  assert(
    'TC-021: Device Retrieves Active Extra-Time Grants and Total Bonus Minutes',
    activeGrantsRes.status === 200 && activeGrantsRes.body.totalBonusMinutes >= 30,
    'HTTP 200 with totalBonusMinutes >= 30',
    `HTTP ${activeGrantsRes.status}, totalBonusMinutes=${activeGrantsRes.body?.totalBonusMinutes}`
  );

  // =========================================================================
  // TC-022: Parent-Initiated Spontaneous Bonus Time (FR-026)
  // =========================================================================
  const directGrantRes = ApiEngine.createDirectGrant(
    deviceId,
    {
      minutesGranted: 45,
      note: 'Reward for helping clean up room'
    },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-022a: Parent Direct Bonus Time Grant Issued with HTTP 201',
    directGrantRes.status === 201 && directGrantRes.body.minutesGranted === 45,
    'HTTP 201 with minutesGranted=45',
    `HTTP ${directGrantRes.status}, minutesGranted=${directGrantRes.body?.minutesGranted}`
  );

  const activeGrantsAfterDirect = ApiEngine.getActiveGrants(deviceId, `Bearer ${deviceToken}`).body;
  assert(
    'TC-022b: Total Bonus Time Reflects Approved Request + Direct Grant',
    activeGrantsAfterDirect.totalBonusMinutes >= 75,
    'Total bonus time includes 30m approved + 45m bonus (>= 75m)',
    `Total bonus minutes: ${activeGrantsAfterDirect.totalBonusMinutes}`
  );

  // PRINT SUMMARY
  console.log('\n======================================================');
  console.log(`TOTAL MILESTONE 5 TESTS: ${assertions.length}`);
  const passed = assertions.filter((a) => a.passed).length;
  const failed = assertions.filter((a) => !a.passed).length;
  console.log(`PASSED: ${passed}`);
  console.log(`FAILED: ${failed}`);
  console.log('======================================================\n');

  assertions.forEach((a, i) => {
    const icon = a.passed ? '✓' : '✗';
    console.log(`${icon} [${i + 1}] ${a.testName} -> Expected: ${a.expected} | Actual: ${a.actual}`);
    if (!a.passed && a.details) {
      console.log(`   Error details: ${a.details}`);
    }
  });

  return { total: assertions.length, passed, failed, assertions };
}

// CLI Execution check
if (
  typeof process !== 'undefined' &&
  process &&
  Array.isArray(process.argv) &&
  process.argv[1] &&
  typeof import.meta !== 'undefined' &&
  import.meta.url === `file://${process.argv[1]}`
) {
  const result = runRequestsApprovalsTestSuite();
  if (result.failed > 0) {
    process.exit(1);
  } else {
    process.exit(0);
  }
}
