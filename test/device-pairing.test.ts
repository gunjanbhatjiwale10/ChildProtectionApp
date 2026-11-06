import { ApiEngine, db } from '../src/backend/apiEngine';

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

export function runDevicePairingTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD MILESTONE 3: PAIRING & DEVICE MANAGEMENT TEST SUITE ---');

  // SETUP: Register guardian Rajesh Sharma and create family
  const regRes = ApiEngine.register({
    email: 'rajesh.sharma@example.com',
    password: 'SecurePassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Family'
  });
  const guardianToken = regRes.body.accessToken;
  const familyId = regRes.body.parent.familyId;

  // Create Child profile (Arjun, age 10)
  const childRes = ApiEngine.addChild(
    familyId,
    { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
    `Bearer ${guardianToken}`
  );
  const childId = childRes.body.id;

  // =========================================================================
  // TC-001: 15-Minute Pairing Token Generation (Parent P06 Flow)
  // =========================================================================
  const pairRes = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`);
  const pairSession = pairRes.body;

  assert(
    'TC-001a: Pairing Token Generation Success',
    pairRes.status === 201 && typeof pairSession.token === 'string' && pairSession.token.length === 6,
    'HTTP 201 with 6-digit numeric token',
    `HTTP ${pairRes.status}, token=${pairSession.token}`
  );

  assert(
    'TC-001b: 15-Minute TTL and QR Payload Structure',
    pairSession.expiresInSeconds === 900 && typeof pairSession.qrPayload === 'string',
    'expiresInSeconds=900 with valid JSON qrPayload',
    `expiresInSeconds=${pairSession.expiresInSeconds}, qrPayload present`
  );

  const parsedQr = JSON.parse(pairSession.qrPayload);
  assert(
    'TC-001c: QR Payload Fields Match Reconciled Spec v2.2',
    parsedQr.v === 1 && parsedQr.sid === pairSession.sessionId && parsedQr.tok === pairSession.token && parsedQr.fid === familyId,
    'v=1, sid matches, tok matches, fid matches',
    `v=${parsedQr.v}, sid=${parsedQr.sid}`
  );

  // =========================================================================
  // TC-002: Expired Token Rejection
  // =========================================================================
  // Generate another session and manually simulate time passage > 15m
  const pairRes2 = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`);
  const expiredSessionId = pairRes2.body.sessionId;
  const expiredSessionRecord = db.pairingSessions.get(expiredSessionId)!;
  // Artificially expire the token:
  expiredSessionRecord.expiresAt = new Date(Date.now() - 60000).toISOString();

  const expiredClaimRes = ApiEngine.claimDeviceEnrollment({
    token: pairRes2.body.token,
    deviceName: "Arjun's Phone",
    hardwareModel: 'Samsung Galaxy A34',
    capabilityProfile: {
      isDeviceOwner: false,
      hasUsageStatsPermission: true,
      hasVpnPermission: true,
      androidVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.0.0'
    }
  });

  assert(
    'TC-002: Rejection of Expired Pairing Token',
    expiredClaimRes.status === 410 && expiredClaimRes.body.title === 'Pairing Token Expired',
    'HTTP 410 with TOKEN_EXPIRED',
    `HTTP ${expiredClaimRes.status}, title=${expiredClaimRes.body.title}`
  );

  // =========================================================================
  // TC-003: Replay Attack Prevention (Single-Use Claim Enforcement)
  // =========================================================================
  // Claim the active token from TC-001
  const firstClaimRes = ApiEngine.claimDeviceEnrollment({
    token: pairSession.token,
    deviceName: "Arjun's Tablet",
    hardwareModel: 'Google Pixel Tablet',
    capabilityProfile: {
      isDeviceOwner: false,
      hasUsageStatsPermission: true,
      hasOverlayPermission: true,
      hasNotificationListener: true,
      hasVpnPermission: true,
      isBatteryOptimizationIgnored: true,
      androidVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.0.0'
    }
  });

  assert(
    'TC-003a: First Enrollment Claim Succeeds',
    firstClaimRes.status === 200 && typeof firstClaimRes.body.deviceJwt === 'string',
    'HTTP 200 with deviceJwt and deviceSecret',
    `HTTP ${firstClaimRes.status}, deviceId=${firstClaimRes.body?.deviceId}`
  );

  const deviceId = firstClaimRes.body.deviceId;
  const deviceJwt = firstClaimRes.body.deviceJwt;

  // Attempt to replay the same token
  const replayClaimRes = ApiEngine.claimDeviceEnrollment({
    token: pairSession.token,
    deviceName: 'Attacker Rogue Phone',
    hardwareModel: 'Xiaomi Redmi',
    capabilityProfile: { isDeviceOwner: false }
  });

  assert(
    'TC-003b: Replay Attempt Rejected with HTTP 410',
    replayClaimRes.status === 410 && replayClaimRes.body.title === 'Pairing Token Already Claimed',
    'HTTP 410 TOKEN_ALREADY_USED',
    `HTTP ${replayClaimRes.status}, title=${replayClaimRes.body.title}`
  );

  // =========================================================================
  // TC-004: Capability Negotiation (Standard Companion vs Device Owner)
  // =========================================================================
  assert(
    'TC-004a: Standard Companion Mode Verified for Non-DO Device',
    firstClaimRes.body.provisioningMode === 'STANDARD_COMPANION',
    'provisioningMode: STANDARD_COMPANION',
    `provisioningMode: ${firstClaimRes.body.provisioningMode}`
  );

  // Pair a second device that has Device Owner active (provisioned via QR/adb)
  const pairResDo = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`);
  const doClaimRes = ApiEngine.claimDeviceEnrollment({
    token: pairResDo.body.token,
    deviceName: "Arjun's School Managed Phone",
    hardwareModel: 'Google Pixel 8a',
    capabilityProfile: {
      isDeviceOwner: true,
      hasUsageStatsPermission: true,
      hasVpnPermission: true,
      androidVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.0.0'
    }
  });

  assert(
    'TC-004b: Device Owner Mode Verified when isDeviceOwner=true',
    doClaimRes.status === 200 && doClaimRes.body.provisioningMode === 'DEVICE_OWNER',
    'provisioningMode: DEVICE_OWNER',
    `provisioningMode: ${doClaimRes.body?.provisioningMode}`
  );

  // =========================================================================
  // TC-005: Heartbeat Processing & Permission Health Derivation
  // =========================================================================
  // Send heartbeat with all permissions intact -> HEALTHY
  const hbNormal = ApiEngine.submitHeartbeat(
    deviceId,
    {
      batteryPercent: 88,
      isCharging: false,
      currentPolicyVersion: 14,
      permissionUsageStatsActive: true,
      permissionVpnActive: true,
      filterEngineStatus: 'RUNNING'
    },
    `Bearer ${deviceJwt}`
  );

  assert(
    'TC-005a: Heartbeat with full permissions reports HEALTHY',
    hbNormal.status === 200 && hbNormal.body.healthStatus === 'HEALTHY',
    'HTTP 200 with healthStatus=HEALTHY',
    `HTTP ${hbNormal.status}, healthStatus=${hbNormal.body?.healthStatus}`
  );

  // Send heartbeat where child turned off Usage Stats in OS Settings -> DEGRADED
  const hbDegraded = ApiEngine.submitHeartbeat(
    deviceId,
    {
      batteryPercent: 86,
      isCharging: false,
      currentPolicyVersion: 14,
      permissionUsageStatsActive: false, // Revoked by child in Android Settings
      permissionVpnActive: true,
      filterEngineStatus: 'RUNNING'
    },
    `Bearer ${deviceJwt}`
  );

  assert(
    'TC-005b: Revocation of Usage Stats immediately shifts health to DEGRADED',
    hbDegraded.status === 200 && hbDegraded.body.healthStatus === 'DEGRADED',
    'HTTP 200 with healthStatus=DEGRADED',
    `HTTP ${hbDegraded.status}, healthStatus=${hbDegraded.body?.healthStatus}`
  );

  // =========================================================================
  // TC-006: Device Unpairing & Revocation Security Lockout
  // =========================================================================
  // Guardian unpairs device from P16 Screen
  const unpairRes = ApiEngine.unpairDevice(deviceId, `Bearer ${guardianToken}`);

  assert(
    'TC-006a: Guardian successfully unpairs device (P16 action)',
    unpairRes.status === 200 && unpairRes.body.status === 'REVOKED',
    'HTTP 200 with status=REVOKED',
    `HTTP ${unpairRes.status}, status=${unpairRes.body?.status}`
  );

  // Now child device attempts subsequent heartbeat using previous device JWT -> 401 REVOKED
  const postUnpairHb = ApiEngine.submitHeartbeat(
    deviceId,
    { batteryPercent: 80, permissionUsageStatsActive: true },
    `Bearer ${deviceJwt}`
  );

  assert(
    'TC-006b: Revoked Device Heartbeat Rejected with HTTP 401',
    postUnpairHb.status === 401 && postUnpairHb.body.title === 'Device Credentials Revoked',
    'HTTP 401 DEVICE_REVOKED',
    `HTTP ${postUnpairHb.status}, title=${postUnpairHb.body?.title}`
  );

  // =========================================================================
  // TC-007: Tamper-Evident Audit Ledger Verification
  // =========================================================================
  const auditActions = db.auditRecords.map(a => a.action);
  const hasPairingCreated = auditActions.includes('PAIRING_SESSION_CREATED');
  const hasDeviceEnrolled = auditActions.includes('DEVICE_ENROLLED');
  const hasDeviceUnpaired = auditActions.includes('DEVICE_UNPAIRED');

  assert(
    'TC-007: Audit Ledger contains all lifecycle events',
    hasPairingCreated && hasDeviceEnrolled && hasDeviceUnpaired,
    'auditRecords contains PAIRING_SESSION_CREATED, DEVICE_ENROLLED, and DEVICE_UNPAIRED',
    `Actions in log: ${auditActions.join(', ')}`
  );

  // PRINT SUMMARY
  console.log('\n======================================================');
  console.log(`TOTAL MILESTONE 3 TESTS: ${assertions.length}`);
  const passed = assertions.filter(a => a.passed).length;
  const failed = assertions.filter(a => !a.passed).length;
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

// Direct execution when invoked via `npx tsx test/device-pairing.test.ts`
if (
  typeof process !== 'undefined' &&
  process &&
  Array.isArray(process.argv) &&
  process.argv[1] &&
  typeof import.meta !== 'undefined' &&
  import.meta.url === `file://${process.argv[1]}`
) {
  const result = runDevicePairingTestSuite();
  if (result.failed > 0) {
    process.exit(1);
  } else {
    process.exit(0);
  }
}
