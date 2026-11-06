import {
  ApiEngine,
  db,
  WebCategory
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

export function runWebProtectionTestSuite() {
  assertions.length = 0;
  db.clear();
  console.log('--- STARTING FAMILYGUARD MILESTONE 6: WEB PROTECTION & POC SELECTION TEST SUITE ---');

  // SETUP: Guardian Rajesh Sharma and family
  const regRes = ApiEngine.register({
    email: 'rajesh.web@example.com',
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
  // TC-023: Domain Rules Auto-Bootstrap & Monotonic Versioning
  // =========================================================================
  const rulesBootRes = ApiEngine.getDomainRules(familyId, childId, `Bearer ${guardianToken}`);
  assert(
    'TC-023a: Initial Domain Rules Auto-Bootstrap (Version 1)',
    rulesBootRes.status === 200 &&
      rulesBootRes.body.version === 1 &&
      rulesBootRes.body.config.blockedCategories.includes('ADULT') &&
      rulesBootRes.body.config.blockedCategories.includes('GAMBLING'),
    'HTTP 200 with version=1 and default safety categories blocked',
    `HTTP ${rulesBootRes.status}, version=${rulesBootRes.body?.version}, categories=${rulesBootRes.body?.config?.blockedCategories?.join(',')}`
  );

  const updateRulesRes = ApiEngine.updateDomainRules(
    familyId,
    childId,
    {
      blockedCategories: ['ADULT', 'GAMBLING', 'STREAMING', 'WEAPONS', 'MALWARE_PHISHING'],
      customBlockedDomains: ['reddit.com', 'discord.com'],
      customAllowedDomains: ['youtube.com', 'wikipedia.org'] // Note: youtube.com allowed despite STREAMING blocked
    },
    `Bearer ${guardianToken}`
  );

  assert(
    'TC-023b: Update Domain Rules Increments Version to 2',
    updateRulesRes.status === 200 && updateRulesRes.body.version === 2,
    'HTTP 200 with version=2',
    `HTTP ${updateRulesRes.status}, version=${updateRulesRes.body?.version}`
  );

  // =========================================================================
  // TC-024: Mandatory Safety Blocks Override Parental Allowlist
  // =========================================================================
  // Attempt to explicitly allow an adult domain in customAllowedDomains
  ApiEngine.updateDomainRules(
    familyId,
    childId,
    {
      customAllowedDomains: ['pornhub.com', 'youtube.com', 'wikipedia.org']
    },
    `Bearer ${guardianToken}`
  );

  // DNS query for pornhub.com (Adult content - Mandatory Safety Block)
  const adultDnsRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: 'pornhub.com' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-024a: Mandatory Adult Block Overrides Parent Allowlist',
    adultDnsRes.status === 200 &&
      adultDnsRes.body.action === 'BLOCKED' &&
      adultDnsRes.body.reason === 'MANDATORY_SAFETY_BLOCK' &&
      adultDnsRes.body.dnsResponseCode === 'NXDOMAIN',
    'Action=BLOCKED, reason=MANDATORY_SAFETY_BLOCK, dnsResponseCode=NXDOMAIN',
    `Action=${adultDnsRes.body?.action}, reason=${adultDnsRes.body?.reason}, dns=${adultDnsRes.body?.dnsResponseCode}`
  );

  // DNS query for bet365.com (Gambling - Mandatory Safety Block)
  const gamblingDnsRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: 'bet365.com' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-024b: Mandatory Gambling Block Enforced with NXDOMAIN',
    gamblingDnsRes.status === 200 &&
      gamblingDnsRes.body.action === 'BLOCKED' &&
      gamblingDnsRes.body.reason === 'MANDATORY_SAFETY_BLOCK' &&
      gamblingDnsRes.body.category === 'GAMBLING',
    'Action=BLOCKED, category=GAMBLING',
    `Action=${gamblingDnsRes.body?.action}, category=${gamblingDnsRes.body?.category}`
  );

  // DNS query for custom blocked domain: reddit.com
  const customBlockDnsRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: 'reddit.com' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-024c: Custom Parent Blocklist Blocks Target Domain',
    customBlockDnsRes.status === 200 &&
      customBlockDnsRes.body.action === 'BLOCKED' &&
      customBlockDnsRes.body.reason === 'PARENT_CUSTOM_BLOCK',
    'Action=BLOCKED with reason=PARENT_CUSTOM_BLOCK',
    `Action=${customBlockDnsRes.body?.action}, reason=${customBlockDnsRes.body?.reason}`
  );

  // DNS query for youtube.com (Category STREAMING is blocked, but youtube.com is in customAllowedDomains)
  const allowlistOverrideRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: 'youtube.com' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-024d: Custom Parent Allowlist Overrides Non-Mandatory Category Rule',
    allowlistOverrideRes.status === 200 &&
      allowlistOverrideRes.body.action === 'ALLOWED' &&
      allowlistOverrideRes.body.reason === 'PARENT_CUSTOM_ALLOW',
    'Action=ALLOWED with reason=PARENT_CUSTOM_ALLOW',
    `Action=${allowlistOverrideRes.body?.action}, reason=${allowlistOverrideRes.body?.reason}`
  );

  // =========================================================================
  // TC-025: Educational Domain Allowed and Direct IP Bypass Resistance
  // =========================================================================
  const eduDnsRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: 'wikipedia.org' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-025a: Safe Educational Site Permitted with NOERROR',
    eduDnsRes.status === 200 &&
      eduDnsRes.body.action === 'ALLOWED' &&
      eduDnsRes.body.dnsResponseCode === 'NOERROR',
    'Action=ALLOWED, dnsResponseCode=NOERROR',
    `Action=${eduDnsRes.body?.action}, dns=${eduDnsRes.body?.dnsResponseCode}`
  );

  // Direct IP navigation: 1.1.1.1
  const directIpRes = ApiEngine.resolveDnsQuery(
    deviceId,
    { domain: '1.1.1.1' },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-025b: Direct Raw IP Navigation Blocked to Prevent DNS Bypass',
    directIpRes.status === 200 &&
      directIpRes.body.action === 'BLOCKED' &&
      directIpRes.body.reason === 'DIRECT_IP_BLOCKED' &&
      directIpRes.body.packetAction === 'SYNTHETIC_RST_DROP',
    'Action=BLOCKED, reason=DIRECT_IP_BLOCKED, packetAction=SYNTHETIC_RST_DROP',
    `Action=${directIpRes.body?.action}, reason=${directIpRes.body?.reason}, packetAction=${directIpRes.body?.packetAction}`
  );

  // =========================================================================
  // TC-026: Zero HTTPS Decryption Legal & Architectural Compliance Notice
  // =========================================================================
  assert(
    'TC-026: Zero HTTPS Decryption Compliance Notice Present in Resolution Response',
    typeof eduDnsRes.body.httpsDecryptionNotice === 'string' &&
      eduDnsRes.body.httpsDecryptionNotice.includes('Zero TLS decryption'),
    'httpsDecryptionNotice explicitly disclaims TLS/HTTPS interception',
    `Notice: "${eduDnsRes.body?.httpsDecryptionNotice}"`
  );

  // =========================================================================
  // TC-027: Cross-Tenant Protection on Domain Rules (BOLA Prevention)
  // =========================================================================
  const foreignReg = ApiEngine.register({
    email: 'foreign.guardian.web@example.com',
    password: 'Password123!',
    fullName: 'Foreign Guardian',
    acceptTermsAndPrivacy: true,
    familyName: 'Foreign Family'
  });
  const foreignToken = foreignReg.body.accessToken;

  const crossTenantGet = ApiEngine.getDomainRules(
    familyId,
    childId,
    `Bearer ${foreignToken}`
  );

  assert(
    'TC-027: Cross-Tenant Domain Rules Access Forbidden (HTTP 403 BOLA Prevention)',
    crossTenantGet.status === 403 && crossTenantGet.body.type.includes('CROSS_TENANT_FORBIDDEN'),
    'HTTP 403 CROSS_TENANT_FORBIDDEN',
    `HTTP ${crossTenantGet.status}`
  );

  // =========================================================================
  // TC-028: Web Filtering Telemetry Ingestion & Guardian Event Ledger
  // =========================================================================
  const logEventRes = ApiEngine.logWebFilterEvent(
    deviceId,
    {
      domain: 'pornhub.com',
      action: 'BLOCKED',
      reason: 'MANDATORY_SAFETY_BLOCK',
      category: 'ADULT',
      filterMode: 'LOCAL_VPN'
    },
    `Bearer ${deviceToken}`
  );

  assert(
    'TC-028a: Device Ingests Web Filtering Block Event with HTTP 201',
    logEventRes.status === 201 && logEventRes.body.domain === 'pornhub.com',
    'HTTP 201 with domain=pornhub.com',
    `HTTP ${logEventRes.status}, eventId=${logEventRes.body?.id}`
  );

  const familyEventsRes = ApiEngine.getFamilyWebEvents(
    familyId,
    `Bearer ${guardianToken}`
  );

  const auditEvents = db.auditRecords.map((a) => a.action);
  assert(
    'TC-028b: Guardian Retrieves Web Filter Telemetry and Audit Records Block Event',
    familyEventsRes.status === 200 &&
      familyEventsRes.body.count >= 1 &&
      auditEvents.includes('WEB_DOMAIN_BLOCKED'),
    'Web events count >= 1 and WEB_DOMAIN_BLOCKED in audit ledger',
    `Event count: ${familyEventsRes.body?.count}, audit includes WEB_DOMAIN_BLOCKED: ${auditEvents.includes('WEB_DOMAIN_BLOCKED')}`
  );

  // =========================================================================
  // TC-029: Empirical Benchmark Protocol Evaluates All 10 POC Criteria
  // =========================================================================
  const benchmarkSuite = ApiEngine.getPocBenchmarkSuite();
  const testIds = benchmarkSuite.map((b) => b.id);
  const allTenEvaluated = [
    'TC-B01', 'TC-B02', 'TC-B03', 'TC-B04', 'TC-B05',
    'TC-B06', 'TC-B07', 'TC-B08', 'TC-B09', 'TC-B10'
  ].every((id) => testIds.includes(id));

  assert(
    'TC-029: Empirical POC Benchmark Suite Evaluates All 10 Criteria (TC-B01 to TC-B10)',
    benchmarkSuite.length === 10 && allTenEvaluated,
    'All 10 benchmark test criteria present (TC-B01 through TC-B10)',
    `Evaluated ${benchmarkSuite.length}/10 test cases: ${testIds.join(', ')}`
  );

  // =========================================================================
  // TC-030: Android DO vs Standard Architecture Selection Verdict
  // =========================================================================
  // Standard Companion mode lacks DPM.setGlobalPrivateDnsModeSpecifiedHost,
  // meaning Local VPN is the only 1-click consumer setup.
  // In Device Owner mode, Private DNS DoT is preferred for 0 battery overhead.
  const tcB08 = benchmarkSuite.find((b) => b.id === 'TC-B08');
  const tcB04 = benchmarkSuite.find((b) => b.id === 'TC-B04');

  assert(
    'TC-030: Empirical Recommendation Distinguishes Standard Mode (VPN) vs Managed Mode (DoT)',
    tcB08 !== undefined &&
      tcB04?.winner === 'PRIVATE_DNS' &&
      tcB08.winner.includes('LOCAL_VPN') &&
      tcB08.winner.includes('PRIVATE_DNS'),
    'Standard Mode recommends Local VPN; Managed Mode recommends Private DNS DoT',
    `TC-B08 verdict: ${tcB08?.winner}, TC-B04 3P coexistence winner: ${tcB04?.winner}`
  );

  // PRINT SUMMARY
  console.log('\n======================================================');
  console.log(`TOTAL MILESTONE 6 TESTS: ${assertions.length}`);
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
  const result = runWebProtectionTestSuite();
  if (result.failed > 0) {
    process.exit(1);
  } else {
    process.exit(0);
  }
}
