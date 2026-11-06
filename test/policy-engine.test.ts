import {
  ApiEngine,
  db,
  isBedtimeActive,
  BedtimeSchedule
} from '../src/backend/apiEngine';
import { sha256Hex } from '../src/backend/cryptoUtils';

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

export function runPolicyEngineTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD MILESTONE 4: POLICY MANAGEMENT & APP RULES TEST SUITE ---');

  // SETUP: Register guardian Rajesh Sharma and family
  const regRes = ApiEngine.register({
    email: 'rajesh.policy@example.com',
    password: 'SecurePassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Family'
  });
  const guardianToken = regRes.body.accessToken;
  const familyId = regRes.body.parent.familyId;

  // Create Child profile: Arjun Sharma (age 10)
  const childRes = ApiEngine.addChild(
    familyId,
    { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
    `Bearer ${guardianToken}`
  );
  const childId = childRes.body.id;

  // Enroll device for Arjun
  const pairSession = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`).body;
  const enrollRes = ApiEngine.claimDeviceEnrollment({
    token: pairSession.token,
    hardwareModel: 'Pixel 8a',
    osVersion: 'Android 14',
    sdkInt: 34,
    agentVersion: '1.2.0',
    isDeviceOwner: false,
    hasUsageStats: true,
    hasNotificationListener: true,
    hasAccessibility: false,
    hasOverlayPermission: true
  });
  const deviceId = enrollRes.body.deviceId;
  const deviceToken = enrollRes.body.deviceJwt;

  // =========================================================================
  // TC-008: Policy Compilation & Monotonic Version Increment
  // =========================================================================
  const getPolicyV1 = ApiEngine.getPolicy(familyId, childId, `Bearer ${guardianToken}`);
  assert(
    'TC-008a: Initial Policy Auto-Bootstrap (Version 1)',
    getPolicyV1.status === 200 && getPolicyV1.body.version === 1,
    'HTTP 200 with version=1',
    `HTTP ${getPolicyV1.status}, version=${getPolicyV1.body?.version}`
  );

  // Update policy: set daily limit to 90 min and games limit to 40 min
  const updateRes1 = ApiEngine.updatePolicy(
    familyId,
    childId,
    {
      dailyTotalLimitMinutes: 90,
      categoryLimits: {
        GAMES: 40,
        SOCIAL: 20,
        ENTERTAINMENT: 45,
        EDUCATION: 90
      }
    },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-008b: First Policy Update Increments Version to 2',
    updateRes1.status === 200 && updateRes1.body.version === 2,
    'HTTP 200 with version=2',
    `HTTP ${updateRes1.status}, version=${updateRes1.body?.version}`
  );

  // Update policy again: add custom app limit
  const updateRes2 = ApiEngine.updatePolicy(
    familyId,
    childId,
    {
      appRules: [
        {
          packageName: 'com.roblox.client',
          appName: 'Roblox',
          category: 'GAMES',
          limitMinutes: 30,
          blocked: false
        }
      ]
    },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-008c: Second Update Monotonically Increments to Version 3',
    updateRes2.status === 200 && updateRes2.body.version === 3,
    'HTTP 200 with version=3',
    `HTTP ${updateRes2.status}, version=${updateRes2.body?.version}`
  );

  // =========================================================================
  // TC-009: Daily Screen Time Budget & Category Quotas Validation
  // =========================================================================
  const invalidLimitRes = ApiEngine.updatePolicy(
    familyId,
    childId,
    { dailyTotalLimitMinutes: -15 },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-009a: Rejection of Negative Screen Time Quota',
    invalidLimitRes.status === 400 && invalidLimitRes.body.type.includes('VALIDATION_FAILED'),
    'HTTP 400 ProblemDetails with VALIDATION_FAILED',
    `HTTP ${invalidLimitRes.status}, title=${invalidLimitRes.body?.title}`
  );

  const currentPolicy = ApiEngine.getPolicy(familyId, childId, `Bearer ${guardianToken}`).body;
  assert(
    'TC-009b: Category Limits Preserved and Normalized',
    currentPolicy.policyPayload.categoryLimits.GAMES === 40 &&
      currentPolicy.policyPayload.dailyTotalLimitMinutes === 90,
    'dailyTotal=90, categoryLimits.GAMES=40',
    `dailyTotal=${currentPolicy.policyPayload.dailyTotalLimitMinutes}, GAMES=${currentPolicy.policyPayload.categoryLimits.GAMES}`
  );

  // =========================================================================
  // TC-010: Bedtime / Curfew Schedule Calculation
  // =========================================================================
  const testSchedule: BedtimeSchedule = {
    enabled: true,
    weekday: { start: '21:00', end: '07:00' },
    weekend: { start: '22:30', end: '08:00' }
  };

  // Tuesday at 22:00 (Weekday night -> Active)
  const tuesdayNight = new Date('2026-11-03T22:00:00'); // Tuesday
  const isBedtimeTueNight = isBedtimeActive(testSchedule, tuesdayNight);

  // Tuesday at 14:00 (Weekday daytime -> Inactive)
  const tuesdayDay = new Date('2026-11-03T14:00:00');
  const isBedtimeTueDay = isBedtimeActive(testSchedule, tuesdayDay);

  // Saturday at 21:30 (Weekend early night -> Inactive, curfew is 22:30)
  const saturdayEarly = new Date('2026-11-07T21:30:00'); // Saturday
  const isBedtimeSatEarly = isBedtimeActive(testSchedule, saturdayEarly);

  // Saturday at 23:15 (Weekend late night -> Active)
  const saturdayLate = new Date('2026-11-07T23:15:00');
  const isBedtimeSatLate = isBedtimeActive(testSchedule, saturdayLate);

  assert(
    'TC-010a: Weekday Bedtime Active During Curfew Window (22:00)',
    isBedtimeTueNight === true,
    'isBedtimeActive=true',
    `isBedtimeActive=${isBedtimeTueNight}`
  );

  assert(
    'TC-010b: Weekday Bedtime Inactive During Daytime (14:00)',
    isBedtimeTueDay === false,
    'isBedtimeActive=false',
    `isBedtimeActive=${isBedtimeTueDay}`
  );

  assert(
    'TC-010c: Weekend Extended Hours Honored (Inactive at 21:30, Active at 23:15)',
    isBedtimeSatEarly === false && isBedtimeSatLate === true,
    'Sat 21:30=false, Sat 23:15=true',
    `Sat 21:30=${isBedtimeSatEarly}, Sat 23:15=${isBedtimeSatLate}`
  );

  // =========================================================================
  // TC-011: Instant Lock Override (P08 Instant Emergency Lock)
  // =========================================================================
  const lockRes = ApiEngine.setInstantLock(
    deviceId,
    { locked: true, reason: 'Family Dinner Time' },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-011a: Guardian Instant Lock Engaged',
    lockRes.status === 200 && lockRes.body.instantLockActive === true,
    'HTTP 200 with instantLockActive=true',
    `HTTP ${lockRes.status}, instantLockActive=${lockRes.body?.instantLockActive}`
  );

  // Device sync reflects emergency lock
  const deviceSyncLocked = ApiEngine.getDevicePolicy(deviceId, `Bearer ${deviceToken}`).body;
  assert(
    'TC-011b: Device Policy Sync Reflects Emergency Lock Status and Reason',
    deviceSyncLocked.scheduleEvaluation.instantLockActive === true &&
      deviceSyncLocked.scheduleEvaluation.lockReason === 'Family Dinner Time',
    'instantLockActive=true with reason="Family Dinner Time"',
    `instantLockActive=${deviceSyncLocked.scheduleEvaluation.instantLockActive}, reason=${deviceSyncLocked.scheduleEvaluation.lockReason}`
  );

  // Guardian unlocks device
  const unlockRes = ApiEngine.setInstantLock(
    deviceId,
    { locked: false },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-011c: Guardian Instant Lock Released',
    unlockRes.status === 200 && unlockRes.body.instantLockActive === false,
    'HTTP 200 with instantLockActive=false',
    `HTTP ${unlockRes.status}, instantLockActive=${unlockRes.body?.instantLockActive}`
  );

  // =========================================================================
  // TC-012: Child Device Policy Sync & Cryptographic Checksum
  // =========================================================================
  const deviceSyncLatest = ApiEngine.getDevicePolicy(deviceId, `Bearer ${deviceToken}`).body;
  const expectedChecksum = sha256Hex(JSON.stringify(deviceSyncLatest.policyPayload));

  assert(
    'TC-012a: Policy Payload Checksum Matches SHA-256 Digest',
    deviceSyncLatest.checksumSha256 === expectedChecksum,
    `Checksum matches sha256: ${expectedChecksum.substring(0, 16)}...`,
    `Computed: ${deviceSyncLatest.checksumSha256?.substring(0, 16)}...`
  );

  // Revoked device cannot sync policy
  ApiEngine.unpairDevice(deviceId, `Bearer ${guardianToken}`);
  const syncRevokedRes = ApiEngine.getDevicePolicy(deviceId, `Bearer ${deviceToken}`);
  assert(
    'TC-012b: Revoked Device Policy Sync Denied with HTTP 401',
    syncRevokedRes.status === 401 && syncRevokedRes.body.type.includes('DEVICE_REVOKED'),
    'HTTP 401 ProblemDetails DEVICE_REVOKED',
    `HTTP ${syncRevokedRes.status}`
  );

  // Re-enroll device for remaining tests
  const pairSession2 = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`).body;
  const enrollRes2 = ApiEngine.claimDeviceEnrollment({
    token: pairSession2.token,
    hardwareModel: 'Pixel 8a',
    osVersion: 'Android 14',
    sdkInt: 34,
    agentVersion: '1.2.0',
    isDeviceOwner: false,
    hasUsageStats: true,
    hasNotificationListener: true,
    hasAccessibility: false,
    hasOverlayPermission: true
  });
  const deviceId2 = enrollRes2.body.deviceId;
  const deviceToken2 = enrollRes2.body.deviceJwt;

  // =========================================================================
  // TC-013: Device Policy Acknowledgement (ENFORCED vs DEGRADED)
  // =========================================================================
  const ackRes = ApiEngine.acknowledgeDevicePolicy(
    deviceId2,
    {
      version: 5,
      enforcementState: 'ENFORCED'
    },
    `Bearer ${deviceToken2}`
  );

  assert(
    'TC-013a: Device Policy Acknowledgement Accepted as ENFORCED',
    ackRes.status === 200 && ackRes.body.enforcementState === 'ENFORCED',
    'HTTP 200 with enforcementState=ENFORCED',
    `HTTP ${ackRes.status}, state=${ackRes.body?.enforcementState}`
  );

  // Permission degradation acknowledgement
  const ackDegradedRes = ApiEngine.acknowledgeDevicePolicy(
    deviceId2,
    {
      version: 5,
      enforcementState: 'DEGRADED',
      degradedReason: 'Usage Stats permission revoked by child in Android Settings'
    },
    `Bearer ${deviceToken2}`
  );

  assert(
    'TC-013b: Degraded Enforcement State Recorded with Diagnostic Rationale',
    ackDegradedRes.status === 200 && ackDegradedRes.body.enforcementState === 'DEGRADED',
    'HTTP 200 with enforcementState=DEGRADED',
    `HTTP ${ackDegradedRes.status}, state=${ackDegradedRes.body?.enforcementState}`
  );

  // =========================================================================
  // TC-014: Conflicting Rule Resolution & Cross-Tenant Protection
  // =========================================================================
  // Attempt to unblock mandatory casino app: should be overridden and kept blocked
  const attemptUnblockMandatory = ApiEngine.updatePolicy(
    familyId,
    childId,
    {
      appRules: [
        {
          packageName: 'com.gambling.casino',
          appName: 'Casino & Betting',
          category: 'GAMES',
          blocked: false // Caller attempts to unblock
        }
      ]
    },
    `Bearer ${guardianToken}`
  );

  const casinoRule = attemptUnblockMandatory.body.policyPayload.appRules.find(
    (r: any) => r.packageName === 'com.gambling.casino'
  );

  assert(
    'TC-014a: Mandatory Safety Block Overrides Parental Allowlist',
    casinoRule && casinoRule.blocked === true && casinoRule.mandatory === true,
    'Casino app remains blocked=true (mandatory protection)',
    `blocked=${casinoRule?.blocked}, mandatory=${casinoRule?.mandatory}`
  );

  // Foreign family parent attempts to read Arjun's policy
  const foreignReg = ApiEngine.register({
    email: 'foreign.parent@example.com',
    password: 'Password123!',
    fullName: 'Foreign Parent',
    acceptTermsAndPrivacy: true,
    familyName: 'Foreign Family'
  });
  const foreignToken = foreignReg.body.accessToken;

  const crossTenantPolicyRes = ApiEngine.getPolicy(familyId, childId, `Bearer ${foreignToken}`);
  assert(
    'TC-014b: Cross-Tenant Policy Access Forbidden (HTTP 403 BOLA Prevention)',
    crossTenantPolicyRes.status === 403 && crossTenantPolicyRes.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 CROSS_TENANT_FORBIDDEN',
    `HTTP ${crossTenantPolicyRes.status}`
  );

  // PRINT SUMMARY
  console.log('\n======================================================');
  console.log(`TOTAL MILESTONE 4 TESTS: ${assertions.length}`);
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

// Direct execution when run via `npx tsx test/policy-engine.test.ts`
if (
  typeof process !== 'undefined' &&
  process &&
  Array.isArray(process.argv) &&
  process.argv[1] &&
  typeof import.meta !== 'undefined' &&
  import.meta.url === `file://${process.argv[1]}`
) {
  const result = runPolicyEngineTestSuite();
  if (result.failed > 0) {
    process.exit(1);
  } else {
    process.exit(0);
  }
}
