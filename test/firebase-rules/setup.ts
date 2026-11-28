import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createHash } from 'node:crypto';
import {
  initializeTestEnvironment,
  type RulesTestEnvironment,
  type TokenOptions,
} from '@firebase/rules-unit-testing';
import {
  doc,
  setDoc,
  Timestamp,
  type Firestore,
} from 'firebase/firestore';

export const RULES_PROJECT_ID = 'steam-tine-083d0';
export const TARGET_DATABASE_ID =
  'ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899';

export const ACTORS = {
  parentA: {
    uid: 'parent_a_uid',
    email: 'parent.a@example.test',
    email_verified: true,
  },
  parentB: {
    uid: 'parent_b_uid',
    email: 'parent.b@example.test',
    email_verified: true,
  },
  unverifiedParent: {
    uid: 'parent_unverified_uid',
    email: 'unverified.parent@example.test',
    email_verified: false,
  },
  activeChildA: {
    uid: 'child_a_device_uid',
    firebase: { sign_in_provider: 'anonymous' },
  },
  concurrentChildA: {
    uid: 'child_a_device_race_uid',
    firebase: { sign_in_provider: 'anonymous' },
  },
  revokedChildA: {
    uid: 'child_a_revoked_uid',
    firebase: { sign_in_provider: 'anonymous' },
  },
  platformAdmin: {
    uid: 'support_admin_uid',
    email: 'support.admin@example.test',
    email_verified: true,
  },
  inactiveAdmin: {
    uid: 'inactive_admin_uid',
    email: 'inactive.admin@example.test',
    email_verified: true,
  },
  hardcodedEmailProbe: {
    uid: 'non_allowlisted_owner_probe_uid',
    email: 'gunjan.bhatjiwale@gmail.com',
    email_verified: true,
  },
} as const;

export const IDS = {
  famA: 'fam_alpha',
  famB: 'fam_beta',
  childA1: 'child_a1',
  childA2: 'child_a2',
  childB1: 'child_b1',
  devA1: 'dev_a1',
  devARevoked: 'dev_a_revoked',
  devB1: 'dev_b1',
  policyA1: 'pol_a1_v1',
  sessOpenA1: 'sess_open_a1',
  sessExpiredA1: 'sess_expired_a1',
  sessCancelledA1: 'sess_cancelled_a1',
  sessClaimedA1: 'sess_claimed_a1',
  invAvail1: 'inv_slot_001',
  invAvail2: 'inv_slot_002',
  invClaimed1: 'inv_slot_claimed',
  invExpired1: 'inv_slot_expired',
  feedbackA1: 'fb_alpha_01',
  feedbackB1: 'fb_beta_01',
  diagA1: 'diag_alpha_01',
  diagB1: 'diag_beta_01',
  auditA1: 'audit_alpha_01',
} as const;

export function sha256Hex(input: string): string {
  return createHash('sha256').update(input, 'utf8').digest('hex');
}

export const SECRETS = {
  pinHashA: sha256Hex('test-guardian-pin-alpha'),
  pinHashB: sha256Hex('test-guardian-pin-beta'),
  hmacA: sha256Hex('test-hmac-alpha'),
  hmacB: sha256Hex('test-hmac-beta'),
  invCode1Hash: sha256Hex('FG31_PILOT_INVITE:FG31-TEST-SLOT-0001'),
  invCode2Hash: sha256Hex('FG31_PILOT_INVITE:FG31-TEST-SLOT-0002'),
  invClaimedHash: sha256Hex('FG31_PILOT_INVITE:FG31-TEST-SLOT-USED'),
  invExpiredHash: sha256Hex('FG31_PILOT_INVITE:FG31-TEST-SLOT-EXP1'),
  pairSecretHash: sha256Hex('high-entropy-256bit-qr-claim-secret-a1'),
  pairNumericHash: sha256Hex('123456'),
  wrongSecretHash: sha256Hex('wrong-secret-attempt'),
} as const;

export async function createRulesTestEnv(): Promise<RulesTestEnvironment> {
  const rulesPath = resolve(process.cwd(), 'firestore.rules');
  const rules = readFileSync(rulesPath, 'utf8');
  const emuHost = process.env.FIRESTORE_EMULATOR_HOST ?? '127.0.0.1:8080';
  const [host, portStr] = emuHost.split(':');
  const port = Number(portStr || 8080);

  return initializeTestEnvironment({
    projectId: RULES_PROJECT_ID,
    firestore: {
      host,
      port,
      rules,
    },
  });
}

export interface TestActor {
  readonly uid: string;
  readonly email?: string;
  readonly email_verified?: boolean;
  readonly firebase?: {
    readonly sign_in_provider: 'anonymous' | 'password' | 'custom';
  };
}

export function getDb(
  testEnv: RulesTestEnvironment,
  actor?: TestActor
): Firestore {
  if (!actor) {
    return testEnv.unauthenticatedContext().firestore() as unknown as Firestore;
  }
  const { uid, ...tokenOptions } = actor;
  return testEnv
    .authenticatedContext(uid, tokenOptions as unknown as TokenOptions)
    .firestore() as unknown as Firestore;
}

export function makeCategoryLimits() {
  return {
    GAMES: 45,
    SOCIAL: 30,
    ENTERTAINMENT: 45,
    EDUCATION: 120,
  };
}

export function makePermissionMatrix() {
  return {
    usageAccess: 'GRANTED',
    overlay: 'GRANTED',
    vpn: 'GRANTED',
    batteryOptimization: 'GRANTED',
    accessibility: 'NOT_APPLICABLE',
    deviceAdmin: 'NOT_APPLICABLE',
  };
}

export function makeFamilyDoc(
  ownerUid: string,
  familyName: string,
  pinHash: string,
  hmacSecretHex: string,
  now: Timestamp,
  extra: Record<string, unknown> = {}
) {
  return {
    ownerUid,
    familyName,
    guardianDisplayName: 'Guardian Tester',
    status: 'ACTIVE',
    dpdpConsentAccepted: true,
    dpdpConsentVersion: 'DPDP-2023-v3.1',
    privacyNoticeVersion: 'PN-v3.1',
    consentTimestamp: now,
    guardianPinHash: pinHash,
    syncCode: 'SYNC31',
    hmacSecretHex,
    policyPublicKeySpkiB64: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkeyplaceholder',
    schemaVersion: 31,
    planTier: 'FREE_STARTER',
    createdAt: now,
    updatedAt: now,
    ...extra,
  };
}

export function makeChildDoc(
  familyId: string,
  ownerUid: string,
  displayName: string,
  ageBand: string,
  _pinHash: string,
  now: Timestamp
) {
  // Phase 4: guardianPinHash is intentionally omitted from Child-readable documents
  void _pinHash;
  return {
    familyId,
    ownerUid,
    displayName,
    ageBand,
    avatarId: 'avatar_default',
    status: 'ACTIVE',
    policyVersion: 1,
    dailyTotalLimitMinutes: 120,
    instantLockActive: false,
    instantLockReason: '',
    bedtimeEnabled: false,
    bedtimeWeekdayStart: '21:00',
    bedtimeWeekdayEnd: '07:00',
    bedtimeWeekendStart: '22:30',
    bedtimeWeekendEnd: '08:00',
    categoryLimits: makeCategoryLimits(),
    appRules: [],
    blockedDomains: [],
    allowedDomains: [],
    vpnFilterEnabled: true,
    activeBonusMinutes: 0,
    activeBonusExpiresAtMs: 0,
    policyChecksum: sha256Hex(`checksum-${familyId}-${displayName}`),
    policySignature: 'test-ecdsa-sig',
    policyAlgorithm: 'ECDSA_P256',
    publishedByActor: 'PARENT_ANDROID',
    schemaVersion: 31,
    createdAt: now,
    updatedAt: now,
  };
}

export function makeDeviceDoc(
  familyId: string,
  ownerUid: string,
  childId: string,
  deviceAuthUid: string,
  status: 'ACTIVE' | 'DEGRADED' | 'REVOKED',
  now: Timestamp
) {
  return {
    familyId,
    ownerUid,
    childId,
    deviceAuthUid,
    provisioningMode: 'STANDARD_COMPANION',
    deviceName: `Phone ${childId}`,
    osVersion: 'Android 14',
    agentVersion: 'v3.1.0',
    syncTransport: 'HYBRID',
    connectivity: 'HYBRID_ONLINE',
    status,
    batteryPercent: 85,
    charging: false,
    todayUsedMinutes: 25,
    usageAccessGranted: true,
    overlayGranted: true,
    vpnRunning: true,
    batteryUnoptimized: true,
    permissions: makePermissionMatrix(),
    privateDnsActive: false,
    privateDnsServer: '',
    appliedPolicyVersion: 1,
    receivedPolicyVersion: 1,
    enforcedPolicyVersion: 1,
    installedApps: [],
    lastSeenAt: now,
    createdAt: now,
    updatedAt: now,
  };
}

/**
 * Seeds isolated multi-tenant fixtures strictly via withSecurityRulesDisabled().
 */
export async function seedBaselineFixtures(testEnv: RulesTestEnvironment): Promise<void> {
  const now = Timestamp.now();
  const future15m = Timestamp.fromMillis(Date.now() + 15 * 60_000);
  const future30d = Timestamp.fromMillis(Date.now() + 30 * 24 * 3_600_000);
  const past15m = Timestamp.fromMillis(Date.now() - 15 * 60_000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore() as unknown as Firestore;

    // Platform Admins (allowlisted active & inactive — NEVER relying on hardcoded email)
    await setDoc(doc(adminDb, 'platformAdmin', ACTORS.platformAdmin.uid), {
      active: true,
      role: 'SUPPORT_ADMIN',
      createdAt: now,
    });
    await setDoc(doc(adminDb, 'platformAdmin', ACTORS.inactiveAdmin.uid), {
      active: false,
      role: 'SUPPORT_ADMIN',
      createdAt: now,
    });

    // Pilot Invitations
    await setDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail1), {
      codeHash: SECRETS.invCode1Hash,
      claimProof: '',
      status: 'AVAILABLE',
      invitationVersion: 1,
      cohortLabel: 'pilot-wave-1',
      claimedByUid: '',
      claimedFamilyId: '',
      expiresAt: future30d,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail2), {
      codeHash: SECRETS.invCode2Hash,
      claimProof: '',
      status: 'AVAILABLE',
      invitationVersion: 1,
      cohortLabel: 'pilot-wave-1',
      claimedByUid: '',
      claimedFamilyId: '',
      expiresAt: future30d,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'pilotInvitations', IDS.invClaimed1), {
      codeHash: SECRETS.invClaimedHash,
      claimProof: SECRETS.invClaimedHash,
      status: 'CLAIMED',
      invitationVersion: 1,
      cohortLabel: 'pilot-wave-1',
      claimedByUid: ACTORS.parentA.uid,
      claimedFamilyId: IDS.famA,
      expiresAt: future30d,
      claimedAt: now,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'pilotInvitations', IDS.invExpired1), {
      codeHash: SECRETS.invExpiredHash,
      claimProof: '',
      status: 'AVAILABLE',
      invitationVersion: 1,
      cohortLabel: 'pilot-wave-1',
      claimedByUid: '',
      claimedFamilyId: '',
      expiresAt: past15m,
      createdAt: past15m,
      updatedAt: past15m,
    });

    // Family A + Ownership Index + Primary Member + Children + Policy + Devices + Pairing + Feedback + Diagnostics + Audit
    await setDoc(doc(adminDb, 'guardianFamilyIndex', ACTORS.parentA.uid), {
      ownerUid: ACTORS.parentA.uid,
      familyId: IDS.famA,
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famA),
      makeFamilyDoc(ACTORS.parentA.uid, 'Alpha Family', SECRETS.pinHashA, SECRETS.hmacA, now, {
        pilotInvitationId: IDS.invClaimed1,
      })
    );
    await setDoc(doc(adminDb, 'families', IDS.famA, 'members', ACTORS.parentA.uid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      uid: ACTORS.parentA.uid,
      displayName: 'Parent Alpha',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ACTORS.parentA.uid,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      guardianUid: ACTORS.parentA.uid,
      guardianPinHash: SECRETS.pinHashA,
      kdfAlgorithm: 'SHA256_LEGACY',
      migrationVersion: 1,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famA, 'children', IDS.childA1),
      makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Aarav', '9_TO_12', SECRETS.pinHashA, now)
    );
    await setDoc(
      doc(adminDb, 'families', IDS.famA, 'children', IDS.childA2),
      makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Diya', '13_TO_15', SECRETS.pinHashA, now)
    );
    await setDoc(doc(adminDb, 'families', IDS.famA, 'policies', IDS.policyA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      version: 1,
      summary: 'Initial policy v1',
      publishedByActor: 'PARENT_ANDROID',
      rollbackFromVersion: 0,
      dailyTotalLimitMinutes: 120,
      instantLockActive: false,
      bedtimeEnabled: false,
      bedtimeWeekdayStart: '21:00',
      bedtimeWeekdayEnd: '07:00',
      bedtimeWeekendStart: '22:30',
      bedtimeWeekendEnd: '08:00',
      categoryLimits: makeCategoryLimits(),
      appRules: [],
      blockedDomains: [],
      allowedDomains: [],
      vpnFilterEnabled: true,
      createdAt: now,
    });

    // Active bound device for childA1
    await setDoc(doc(adminDb, 'families', IDS.famA, 'deviceAuth', ACTORS.activeChildA.uid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      deviceId: IDS.devA1,
      deviceAuthUid: ACTORS.activeChildA.uid,
      pairingSessionId: IDS.sessClaimedA1,
      status: 'ACTIVE',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famA, 'devices', IDS.devA1),
      makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, ACTORS.activeChildA.uid, 'ACTIVE', now)
    );

    // Revoked device for childA1
    await setDoc(doc(adminDb, 'families', IDS.famA, 'deviceAuth', ACTORS.revokedChildA.uid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      deviceId: IDS.devARevoked,
      deviceAuthUid: ACTORS.revokedChildA.uid,
      pairingSessionId: IDS.sessClaimedA1,
      status: 'REVOKED',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famA, 'devices', IDS.devARevoked),
      makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, ACTORS.revokedChildA.uid, 'REVOKED', now)
    );

    // Pairing sessions
    await setDoc(doc(adminDb, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      childName: 'Aarav',
      claimCodeHash: SECRETS.pairSecretHash,
      numericCodeHash: SECRETS.pairNumericHash,
      claimProof: '',
      status: 'OPEN',
      pairingProtocol: 'FGCHILD31',
      createdByUid: ACTORS.parentA.uid,
      claimedByDeviceUid: '',
      claimedDeviceId: '',
      expiresAt: future15m,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'pairingSessions', IDS.sessExpiredA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      childName: 'Aarav',
      claimCodeHash: SECRETS.pairSecretHash,
      claimProof: '',
      status: 'OPEN',
      pairingProtocol: 'FGCHILD31',
      createdByUid: ACTORS.parentA.uid,
      claimedByDeviceUid: '',
      claimedDeviceId: '',
      expiresAt: past15m,
      createdAt: past15m,
      updatedAt: past15m,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'pairingSessions', IDS.sessCancelledA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      childName: 'Aarav',
      claimCodeHash: SECRETS.pairSecretHash,
      claimProof: '',
      status: 'CANCELLED',
      pairingProtocol: 'FGCHILD31',
      createdByUid: ACTORS.parentA.uid,
      claimedByDeviceUid: '',
      claimedDeviceId: '',
      expiresAt: future15m,
      cancelledAt: now,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'pairingSessions', IDS.sessClaimedA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      childName: 'Aarav',
      claimCodeHash: SECRETS.pairSecretHash,
      claimProof: SECRETS.pairSecretHash,
      status: 'CLAIMED',
      pairingProtocol: 'FGCHILD31',
      createdByUid: ACTORS.parentA.uid,
      claimedByDeviceUid: ACTORS.activeChildA.uid,
      claimedDeviceId: IDS.devA1,
      expiresAt: future15m,
      claimedAt: now,
      createdAt: now,
      updatedAt: now,
    });

    // Feedback, Diagnostics & Audit Log in Family A
    await setDoc(doc(adminDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      submittedByUid: ACTORS.parentA.uid,
      category: 'BUG_REPORT',
      description: 'Bedtime screen delay observed on Pixel test phone.',
      appVersion: '3.1.0',
      buildNumber: '7',
      platform: 'ANDROID_PARENT',
      osVersion: 'Android 14',
      deviceModelCoarse: 'Google Pixel',
      diagnosticsOptIn: true,
      diagnosticReportId: IDS.diagA1,
      status: 'SUBMITTED',
      triageNote: '',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', IDS.diagA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      submittedByUid: ACTORS.parentA.uid,
      feedbackId: IDS.feedbackA1,
      consentVersion: 'DIAG-CONSENT-v3.1',
      dataCategories: ['APP_VERSION', 'OS_AND_DEVICE_COARSE'],
      sanitizedPayload: {
        appVersion: '3.1.0',
        buildNumber: '7',
        osVersion: 'Android 14',
        deviceModelCoarse: 'Google Pixel',
        syncState: 'IN_SYNC',
        connectivityState: 'HYBRID_ONLINE',
        policyVersionNumber: 1,
        errorCode: 'NONE',
        scrubbedStackTrace: '',
        capturedAtIso: '2026-11-26T00:00:00Z',
      },
      retentionUntil: future30d,
      deletionStatus: 'ACTIVE',
      createdAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famA, 'auditLogs', IDS.auditA1), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      actorType: 'GUARDIAN',
      action: 'FAMILY_CREATED',
      severity: 'INFO',
      target: IDS.famA,
      details: 'Alpha Family baseline workspace seeded.',
      createdAt: now,
    });

    // Family B (isolated tenant)
    await setDoc(doc(adminDb, 'guardianFamilyIndex', ACTORS.parentB.uid), {
      ownerUid: ACTORS.parentB.uid,
      familyId: IDS.famB,
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famB),
      makeFamilyDoc(ACTORS.parentB.uid, 'Beta Family', SECRETS.pinHashB, SECRETS.hmacB, now)
    );
    await setDoc(doc(adminDb, 'families', IDS.famB, 'members', ACTORS.parentB.uid), {
      familyId: IDS.famB,
      ownerUid: ACTORS.parentB.uid,
      uid: ACTORS.parentB.uid,
      displayName: 'Parent Beta',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ACTORS.parentB.uid,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famB, 'guardianSecurity', ACTORS.parentB.uid), {
      familyId: IDS.famB,
      ownerUid: ACTORS.parentB.uid,
      guardianUid: ACTORS.parentB.uid,
      guardianPinHash: SECRETS.pinHashB,
      kdfAlgorithm: 'SHA256_LEGACY',
      migrationVersion: 1,
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(
      doc(adminDb, 'families', IDS.famB, 'children', IDS.childB1),
      makeChildDoc(IDS.famB, ACTORS.parentB.uid, 'Kabir', 'UNDER_9', SECRETS.pinHashB, now)
    );
    await setDoc(doc(adminDb, 'families', IDS.famB, 'feedback', IDS.feedbackB1), {
      familyId: IDS.famB,
      ownerUid: ACTORS.parentB.uid,
      submittedByUid: ACTORS.parentB.uid,
      category: 'USABILITY',
      description: 'Beta family private feedback entry.',
      appVersion: '3.1.0',
      buildNumber: '7',
      platform: 'ANDROID_PARENT',
      osVersion: 'Android 15',
      diagnosticsOptIn: false,
      status: 'SUBMITTED',
      createdAt: now,
      updatedAt: now,
    });
    await setDoc(doc(adminDb, 'families', IDS.famB, 'diagnosticReports', IDS.diagB1), {
      familyId: IDS.famB,
      ownerUid: ACTORS.parentB.uid,
      submittedByUid: ACTORS.parentB.uid,
      feedbackId: IDS.feedbackB1,
      consentVersion: 'DIAG-CONSENT-v3.1',
      dataCategories: ['APP_VERSION'],
      sanitizedPayload: {
        appVersion: '3.1.0',
        buildNumber: '7',
        osVersion: 'Android 15',
        syncState: 'IN_SYNC',
      },
      retentionUntil: future30d,
      deletionStatus: 'ACTIVE',
      createdAt: now,
    });
  });
}
