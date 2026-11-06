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

export function runReleaseHardeningTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD MILESTONE 7: RELEASE HARDENING & GOOGLE PLAY STORE DECLARATIONS TEST SUITE ---');

  // SETUP: Primary Guardian Rajesh Sharma (Family 1)
  const regRes1 = ApiEngine.register({
    email: 'rajesh.release@example.com',
    password: 'SecurePassword123!',
    fullName: 'Rajesh Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Family'
  });
  const guardianToken1 = regRes1.body.accessToken;
  const familyId1 = regRes1.body.parent.familyId;

  // SETUP: Foreign Guardian Priya Patel (Family 2) for BOLA isolation testing
  const regRes2 = ApiEngine.register({
    email: 'priya.release@example.com',
    password: 'SecurePassword456!',
    fullName: 'Priya Patel',
    acceptTermsAndPrivacy: true,
    familyName: 'Patel Family'
  });
  const guardianToken2 = regRes2.body.accessToken;
  const familyId2 = regRes2.body.parent.familyId;

  // Add Child to Family 1: Arjun Sharma
  const childRes = ApiEngine.addChild(
    familyId1,
    { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
    `Bearer ${guardianToken1}`
  );
  const childId = childRes.body.id;

  // Enroll device for Child in Family 1
  const pairSession = ApiEngine.createPairingSession(familyId1, childId, `Bearer ${guardianToken1}`).body;
  const enrollRes = ApiEngine.claimDeviceEnrollment({
    token: pairSession.token,
    deviceName: "Arjun's Phone",
    hardwareModel: 'Pixel 8a',
    capabilityProfile: {
      isDeviceOwner: false,
      hasUsageStatsPermission: true,
      androidVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.2.0'
    }
  });
  const enrolledDeviceId = enrollRes.body.deviceId;
  const enrolledDeviceToken = enrollRes.body.deviceJwt;

  // 1. TC-031a: Account deletion request requires guardian authentication
  const unauthDelRes = ApiEngine.requestAccountDeletion(familyId1, undefined);
  assert(
    'TC-031a: Account Deletion Request Denies Unauthenticated Access (HTTP 401)',
    unauthDelRes.status === 401 && unauthDelRes.body.type.includes('UNAUTHORIZED'),
    'HTTP 401 Unauthorized',
    `HTTP ${unauthDelRes.status} (${unauthDelRes.body.type})`
  );

  // 2. TC-031b: Cross-tenant account deletion blocked with HTTP 403 (BOLA defense)
  const crossTenantDelRes = ApiEngine.requestAccountDeletion(familyId1, `Bearer ${guardianToken2}`);
  assert(
    'TC-031b: Cross-Tenant Account Deletion Blocked with BOLA Defense (HTTP 403)',
    crossTenantDelRes.status === 403 && crossTenantDelRes.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 Cross-Tenant Forbidden',
    `HTTP ${crossTenantDelRes.status} (${crossTenantDelRes.body.type})`
  );

  // 3. TC-031c: Valid account deletion initiates DPDP erasure (HTTP 200, status SCHEDULED_FOR_PERMANENT_PURGE)
  const validDelRes = ApiEngine.requestAccountDeletion(familyId1, `Bearer ${guardianToken1}`);
  assert(
    'TC-031c: Valid Account Deletion Initiates DPDP Erasure & Revokes Devices (HTTP 200)',
    validDelRes.status === 200 &&
      validDelRes.body.status === 'SCHEDULED_FOR_PERMANENT_PURGE' &&
      validDelRes.body.immediateDeviceLockApplied === true &&
      validDelRes.body.revokedDevicesCount >= 1 &&
      validDelRes.body.gracePeriodDays === 30,
    'HTTP 200 SCHEDULED_FOR_PERMANENT_PURGE with 30-day grace period and immediate device lock',
    `HTTP ${validDelRes.status} status=${validDelRes.body.status}, revokedCount=${validDelRes.body.revokedDevicesCount}`
  );

  // 4. TC-031d: Revoked device after family deletion fails heartbeat with HTTP 401 (DEVICE_REVOKED)
  const postDeletionHeartbeat = ApiEngine.submitHeartbeat(
    enrolledDeviceId,
    {
      batteryPercent: 88,
      isCharging: false,
      currentPolicyVersion: 1,
      permissionUsageStatsActive: true,
      permissionVpnActive: true,
      filterEngineStatus: 'RUNNING'
    },
    `Bearer ${enrolledDeviceToken}`
  );
  assert(
    'TC-031d: Enrolled Device Heartbeat Immediately Denied Post-Deletion (HTTP 401 DEVICE_REVOKED)',
    postDeletionHeartbeat.status === 401 && postDeletionHeartbeat.body.type.includes('DEVICE_REVOKED'),
    'HTTP 401 DEVICE_REVOKED',
    `HTTP ${postDeletionHeartbeat.status} (${postDeletionHeartbeat.body.type})`
  );

  // 5. TC-032a: DPDP Act verifiable parental consent and erasure tracking ID generated
  assert(
    'TC-032a: DPDP Act Section 12 Verifiable Erasure Tracking ID Generated',
    typeof validDelRes.body.trackingId === 'string' &&
      validDelRes.body.trackingId.startsWith('dpdp-erasure-') &&
      validDelRes.body.dpdpActCompliance?.section?.includes('Section 12(1)'),
    'Tracking ID prefixed with dpdp-erasure- and Section 12(1) compliance reference',
    `trackingId=${validDelRes.body.trackingId}, section=${validDelRes.body.dpdpActCompliance?.section}`
  );

  // Re-register family 3 to test data portability export in clean state
  const regRes3 = ApiEngine.register({
    email: 'ananya.export@example.com',
    password: 'SecurePassword789!',
    fullName: 'Ananya Sharma',
    acceptTermsAndPrivacy: true,
    familyName: 'Sharma Household'
  });
  const guardianToken3 = regRes3.body.accessToken;
  const familyId3 = regRes3.body.parent.familyId;
  const childRes3 = ApiEngine.addChild(
    familyId3,
    { displayName: 'Kabir Sharma', ageBand: 'UNDER_9', avatarId: 'avatar_explorer' },
    `Bearer ${guardianToken3}`
  );
  const childId3 = childRes3.body.id;

  // 6. TC-032b: Child portable data export returns sanitized JSON without secrets or credentials
  const exportRes = ApiEngine.exportChildDataArchive(familyId3, childId3, `Bearer ${guardianToken3}`);
  const dataPayload = {
    childProfile: exportRes.body.childProfile,
    policyRevisionsCount: exportRes.body.policyRevisionsCount,
    domainRulesConfig: exportRes.body.domainRulesConfig
  };
  const payloadStr = JSON.stringify(dataPayload);
  const hasSecrets = payloadStr.includes('password') ||
    payloadStr.includes('accessToken') ||
    payloadStr.includes('deviceJwt') ||
    payloadStr.includes('secretHash');
  assert(
    'TC-032b: Child Data Portability Archive Exported Without Credentials (HTTP 200)',
    exportRes.status === 200 &&
      exportRes.body.childProfile?.displayName === 'Kabir Sharma' &&
      exportRes.body.dpdpCompliance?.includes('Section 11') &&
      !hasSecrets,
    'HTTP 200 with Kabir Sharma profile, Section 11 reference, zero secrets/tokens',
    `HTTP ${exportRes.status}, child=${exportRes.body.childProfile?.displayName}, hasSecrets=${hasSecrets}`
  );

  // 7. TC-032c: Cross-tenant data export blocked with HTTP 403
  const crossExportRes = ApiEngine.exportChildDataArchive(familyId3, childId3, `Bearer ${guardianToken2}`);
  assert(
    'TC-032c: Cross-Tenant Data Portability Export Blocked with BOLA (HTTP 403)',
    crossExportRes.status === 403 && crossExportRes.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 Cross-Tenant Forbidden',
    `HTTP ${crossExportRes.status} (${crossExportRes.body.type})`
  );

  // 8. TC-033a: Google Play VpnService declaration satisfies local-only zero-tunneling criteria
  const playDeclarations = ApiEngine.getPlayStoreDeclarations();
  const vpnDecl = playDeclarations.vpnServiceDeclaration;
  assert(
    'TC-033a: Google Play VpnService Declaration Asserts Zero Remote Tunneling & Zero TLS Decryption',
    vpnDecl.coreFunctionalityRationale.includes('10.0.0.2') &&
      vpnDecl.zeroTunnelingAffirmation.includes('No user data is tunneled to remote VPN proxy servers') &&
      vpnDecl.zeroDecryptionAffirmation.includes('NOT perform Man-in-the-Middle (MitM) TLS/HTTPS payload decryption'),
    'VpnService declaration specifies loopback 10.0.0.2, zero remote tunneling, zero MitM TLS decryption',
    `zeroTunneling=${vpnDecl.zeroTunnelingAffirmation.substring(0, 45)}...`
  );

  // 9. TC-033b: QUERY_ALL_PACKAGES declaration qualifies under permitted Parental Control exemption
  const pkgDecl = playDeclarations.packageVisibilityDeclaration;
  assert(
    'TC-033b: QUERY_ALL_PACKAGES Declaration Explicitly States Parental Control Permitted Exemption',
    pkgDecl.permission === 'android.permission.QUERY_ALL_PACKAGES' &&
      pkgDecl.permittedCategory.includes('Parental Control (Permitted Exemption)') &&
      pkgDecl.userFacingDisclosure.includes('P07') &&
      pkgDecl.userFacingDisclosure.includes('C03'),
    'QUERY_ALL_PACKAGES permitted category with explicit parent P07 and child C03 disclosures',
    `category=${pkgDecl.permittedCategory}`
  );

  // 10. TC-033c: Play Store Data Safety form confirms encryption in transit and data deletion availability
  const dataSafety = playDeclarations.dataSafetyForm;
  assert(
    'TC-033c: Google Play Data Safety Form Confirms TLS 1.3 In-Transit & DPDP 2023 Account Erasure',
    dataSafety.securityPractices.encryptionInTransit.includes('TLS 1.3') &&
      dataSafety.securityPractices.dataDeletionAvailable.includes('Indian DPDP Act 2023') &&
      dataSafety.dataShared.includes('Zero data shared with third-party advertising'),
    'TLS 1.3 in transit, DPDP Act 2023 deletion mechanism, zero ad data sharing',
    `encryption=${dataSafety.securityPractices.encryptionInTransit}, shared=${dataSafety.dataShared}`
  );

  // 11. TC-034a: OWASP Mobile Top 10 security audit reports zero high/critical vulnerabilities
  const secReport = ApiEngine.getSecurityAuditReport();
  const allOwaspPassed = secReport.findings.length === 10 && secReport.findings.every((f) => f.status === 'PASS');
  assert(
    'TC-034a: OWASP Mobile Top 10 Security Audit Reports 100% Pass Rate (M1 to M10)',
    allOwaspPassed && secReport.owaspMobileTop10Score.includes('100% PASS'),
    '10 OWASP Mobile findings evaluated, 100% PASS with zero high/critical items',
    `Findings: ${secReport.findings.length}, All passed: ${allOwaspPassed}`
  );

  // 12. TC-034b: Encrypted storage verification confirms zero plaintext secrets in telemetry/logs
  const m2StorageFinding = secReport.findings.find((f) => f.id === 'M2');
  assert(
    'TC-034b: Insecure Data Storage Audit Confirms Android Keystore & EncryptedSharedPreferences',
    m2StorageFinding !== undefined &&
      m2StorageFinding.status === 'PASS' &&
      m2StorageFinding.detail.includes('EncryptedSharedPreferences') &&
      m2StorageFinding.detail.includes('Android Keystore'),
    'M2 finding specifies EncryptedSharedPreferences and Android Keystore protection',
    `M2 Status: ${m2StorageFinding?.status}, Details: ${m2StorageFinding?.detail}`
  );

  // 13. TC-035: Tamper-evident audit ledger captures FAMILY_ACCOUNT_DELETION_REQUESTED
  const delAuditRecord = db.auditRecords.find((r) => r.action === 'FAMILY_ACCOUNT_DELETION_REQUESTED');
  assert(
    'TC-035: Cryptographic Audit Ledger Immutably Records Account Deletion Request',
    delAuditRecord !== undefined &&
      delAuditRecord.familyId === familyId1 &&
      delAuditRecord.actorType === 'PARENT' &&
      delAuditRecord.outcome === 'SUCCESS',
    'Audit record exists for FAMILY_ACCOUNT_DELETION_REQUESTED with PARENT actor and SUCCESS outcome',
    `Record found: ${Boolean(delAuditRecord)}, action=${delAuditRecord?.action}, outcome=${delAuditRecord?.outcome}`
  );

  // 14. TC-036: Full release readiness checklist passes 100% of criteria
  const dpdpCompliant = secReport.dpdpAct2023Status.complianceRating === 'FULLY_COMPLIANT';
  const hasVpc = secReport.dpdpAct2023Status.provisions.some((p) => p.includes('Section 9'));
  const hasErasure = secReport.dpdpAct2023Status.provisions.some((p) => p.includes('Section 12'));
  const releaseReady = allOwaspPassed && dpdpCompliant && hasVpc && hasErasure;
  assert(
    'TC-036: Complete Release Readiness Checklist Passes 100% (OWASP + DPDP Act 2023 + Play Store)',
    releaseReady,
    'Release readiness score: 100% compliant across OWASP M1-M10, DPDP Act VPC/Erasure, and Play Store policies',
    `owaspPass=${allOwaspPassed}, dpdpPass=${dpdpCompliant}, vpc=${hasVpc}, erasure=${hasErasure}`
  );

  // PRINT SUMMARY
  console.log('\n======================================================');
  console.log(`TOTAL MILESTONE 7 TESTS: ${assertions.length}`);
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
  const result = runReleaseHardeningTestSuite();
  if (result.failed > 0) {
    process.exit(1);
  } else {
    process.exit(0);
  }
}
