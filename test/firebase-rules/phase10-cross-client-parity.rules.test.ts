/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 10: Independent Mobile Parent Mode & Cross-Client Single-Schema Parity Suite.
 *
 * REAL FIREBASE EMULATOR SUITE — Runs directly against /firestore.rules.
 */
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collectionGroup,
  doc,
  getDoc,
  getDocs,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type Firestore,
} from 'firebase/firestore';
import {
  ACTORS,
  createRulesTestEnv,
  getDb,
  makeCategoryLimits,
  makePermissionMatrix,
  SECRETS,
  sha256Hex,
  type TestActor,
} from './setup';

const ANDROID_OWNER: TestActor = {
  uid: 'p10_android_owner_uid',
  email: 'android.parent@example.test',
  email_verified: true,
};

const CO_GUARDIAN_WEB: TestActor = {
  uid: 'p10_coguardian_web_uid',
  email: 'coguardian.web@example.test',
  email_verified: true,
};

const CHILD_DEV_ACTOR: TestActor = {
  uid: 'p10_child_anon_uid',
  firebase: { sign_in_provider: 'anonymous' },
};

const SUPPORT_ADMIN: TestActor = {
  uid: 'p10_support_admin_uid',
  email: 'support.p10@example.test',
  email_verified: true,
};

function buildChildPayload(
  familyId: string,
  ownerUid: string,
  displayName: string,
  ageBand: 'UNDER_9' | '9_TO_12' | '13_TO_15' | '16_PLUS',
  policyVersion: number,
  publishedByActor: 'PARENT_ANDROID' | 'WEB_CONSOLE',
  dailyTotalLimitMinutes: number
) {
  return {
    familyId,
    ownerUid,
    displayName,
    ageBand,
    avatarId: 'avatar_fox',
    status: 'ACTIVE',
    policyVersion,
    dailyTotalLimitMinutes,
    instantLockActive: false,
    instantLockReason: '',
    bedtimeEnabled: true,
    bedtimeWeekdayStart: '21:00',
    bedtimeWeekdayEnd: '07:00',
    bedtimeWeekendStart: '22:00',
    bedtimeWeekendEnd: '08:00',
    categoryLimits: makeCategoryLimits(),
    appRules: [],
    scheduleWindows: [],
    blockedDomains: ['gambling.example.test'],
    allowedDomains: ['khanacademy.org'],
    vpnFilterEnabled: true,
    activeBonusMinutes: 0,
    activeBonusExpiresAtMs: 0,
    policyChecksum: sha256Hex(`${familyId}:${displayName}:v${policyVersion}`),
    policySignature: 'MEUCIQDSigParityPlaceholder',
    policyAlgorithm: publishedByActor === 'PARENT_ANDROID' ? 'ECDSA_P256' : 'HMAC_SHA256',
    publishedByActor,
    schemaVersion: 31,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
}

function buildPolicyRevisionPayload(
  familyId: string,
  ownerUid: string,
  childId: string,
  version: number,
  summary: string,
  publishedByActor: 'PARENT_ANDROID' | 'WEB_CONSOLE',
  dailyTotalLimitMinutes: number
) {
  return {
    familyId,
    ownerUid,
    childId,
    version,
    summary,
    publishedByActor,
    rollbackFromVersion: 0,
    policyChecksum: sha256Hex(`${familyId}:${childId}:v${version}`),
    policySignature: 'MEUCIQDSigParityPlaceholder',
    policyAlgorithm: publishedByActor === 'PARENT_ANDROID' ? 'ECDSA_P256' : 'HMAC_SHA256',
    schemaVersion: 31,
    dailyTotalLimitMinutes,
    instantLockActive: false,
    bedtimeEnabled: true,
    bedtimeWeekdayStart: '21:00',
    bedtimeWeekdayEnd: '07:00',
    bedtimeWeekendStart: '22:00',
    bedtimeWeekendEnd: '08:00',
    categoryLimits: makeCategoryLimits(),
    appRules: [],
    scheduleWindows: [],
    blockedDomains: ['gambling.example.test'],
    allowedDomains: ['khanacademy.org'],
    vpnFilterEnabled: true,
    createdAt: serverTimestamp(),
  };
}

describe('FamilyGuard v3.1 Phase 10 — Independent Mobile Parent Mode & Cross-Client Single-Schema Parity', () => {
  let testEnv: RulesTestEnvironment;

  beforeAll(async () => {
    testEnv = await createRulesTestEnv();
  });

  afterAll(async () => {
    await testEnv.cleanup();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    const now = Timestamp.now();
    const future30d = Timestamp.fromMillis(Date.now() + 30 * 24 * 3_600_000);
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      await setDoc(doc(adminDb, 'pilotInvitations', 'inv_p10_slot_01'), {
        codeHash: SECRETS.invCode1Hash,
        claimProof: '',
        status: 'AVAILABLE',
        invitationVersion: 1,
        slotNumber: 1,
        cohortLabel: 'pilot-wave-1',
        claimedByUid: '',
        claimedFamilyId: '',
        expiresAt: future30d,
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'platformAdmin', SUPPORT_ADMIN.uid), {
        active: true,
        role: 'SUPPORT_ADMIN',
        displayName: 'Pilot Triage Operator',
      });
    });
  });

  async function runAndroidAtomicBootstrap(
    db: Firestore,
    familyId: string,
    childId: string
  ) {
    const batch = writeBatch(db);
    batch.update(doc(db, 'pilotInvitations', 'inv_p10_slot_01'), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: ANDROID_OWNER.uid,
      claimedFamilyId: familyId,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'guardianFamilyIndex', ANDROID_OWNER.uid), {
      ownerUid: ANDROID_OWNER.uid,
      familyId,
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'families', familyId), {
      ownerUid: ANDROID_OWNER.uid,
      familyName: 'Sharma Family',
      guardianDisplayName: 'Priya Sharma',
      status: 'ACTIVE',
      dpdpConsentAccepted: true,
      dpdpConsentVersion: 'DPDP_2023_V31',
      privacyNoticeVersion: 'PRIVACY_V31',
      consentTimestamp: serverTimestamp(),
      pilotInvitationId: 'inv_p10_slot_01',
      syncCode: 'FG31PARITY',
      hmacSecretHex: SECRETS.hmacA,
      policyPublicKeySpkiB64: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEParityPubKey',
      schemaVersion: 31,
      planTier: 'FREE_STARTER',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'families', familyId, 'guardianSecurity', ANDROID_OWNER.uid), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      guardianUid: ANDROID_OWNER.uid,
      guardianPinHash: SECRETS.pinHashA,
      kdfAlgorithm: 'SHA256_LEGACY',
      migrationVersion: 1,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'families', familyId, 'members', ANDROID_OWNER.uid), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      uid: ANDROID_OWNER.uid,
      displayName: 'Priya Sharma',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ANDROID_OWNER.uid,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(
      doc(db, 'families', familyId, 'children', childId),
      buildChildPayload(familyId, ANDROID_OWNER.uid, 'Aarav', '9_TO_12', 1, 'PARENT_ANDROID', 120)
    );
    batch.set(
      doc(db, 'families', familyId, 'policies', `${childId}_v1`),
      buildPolicyRevisionPayload(
        familyId,
        ANDROID_OWNER.uid,
        childId,
        1,
        'Initial Android Parent bootstrap policy',
        'PARENT_ANDROID',
        120
      )
    );
    await assertSucceeds(batch.commit());
  }

  it('EMU-PARITY-001: Android Parent Mode completes full onboarding, FGCHILD31 QR pairing, policy sync, and opt-in feedback with zero Web Console involvement', async () => {
    const androidOwnerDb = getDb(testEnv, ANDROID_OWNER);
    const childDb = getDb(testEnv, CHILD_DEV_ACTOR);
    const familyId = 'fam_p10_android_only';
    const childId = 'child_p10_aarav';

    // 1. Atomic bootstrap directly from Android Parent Mode
    await runAndroidAtomicBootstrap(androidOwnerDb, familyId, childId);

    // 2. Android Parent issues 15m 256-bit FGCHILD31 pairing session (zero numericCodeHash)
    const sessionId = 'sess_p10_fgchild31';
    const secret256 = sha256Hex('p10-256bit-qr-secret');
    const claimCodeHash = sha256Hex(`FG30_PAIR:${sessionId}:${secret256}`);
    const expires15m = Timestamp.fromMillis(Date.now() + 15 * 60_000);
    await assertSucceeds(
      setDoc(doc(androidOwnerDb, 'families', familyId, 'pairingSessions', sessionId), {
        familyId,
        ownerUid: ANDROID_OWNER.uid,
        childId,
        childName: 'Aarav',
        claimCodeHash,
        claimProof: '',
        status: 'OPEN',
        pairingProtocol: 'FGCHILD31',
        createdByUid: ANDROID_OWNER.uid,
        claimedByDeviceUid: '',
        claimedDeviceId: '',
        expiresAt: expires15m,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // 3. Anonymous Child Device claims session atomically and reads its own policy (never guardianSecurity)
    const deviceId = 'dev_p10_child_01';
    const claimBatch = writeBatch(childDb);
    claimBatch.update(doc(childDb, 'families', familyId, 'pairingSessions', sessionId), {
      status: 'CLAIMED',
      claimProof: claimCodeHash,
      claimedByDeviceUid: CHILD_DEV_ACTOR.uid,
      claimedDeviceId: deviceId,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    claimBatch.set(doc(childDb, 'families', familyId, 'deviceAuth', CHILD_DEV_ACTOR.uid), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      childId,
      deviceId,
      deviceAuthUid: CHILD_DEV_ACTOR.uid,
      pairingSessionId: sessionId,
      status: 'ACTIVE',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    claimBatch.set(doc(childDb, 'families', familyId, 'devices', deviceId), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      childId,
      deviceAuthUid: CHILD_DEV_ACTOR.uid,
      provisioningMode: 'STANDARD_COMPANION',
      deviceName: 'Pixel 8a',
      deviceLabel: 'Aarav Phone',
      model: 'Pixel 8a',
      osVersion: 'Android 15',
      agentVersion: '3.1.0',
      syncTransport: 'CLOUD',
      connectivity: 'CLOUD_ONLINE',
      status: 'ACTIVE',
      batteryPercent: 88,
      charging: false,
      todayUsedMinutes: 15,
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
      lastSeenAt: serverTimestamp(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(claimBatch.commit());

    const childPolicySnap = await assertSucceeds(
      getDoc(doc(childDb, 'families', familyId, 'children', childId))
    );
    expect(childPolicySnap.data()?.publishedByActor).toBe('PARENT_ANDROID');
    expect(childPolicySnap.data()?.guardianPinHash).toBeUndefined();
    await assertFails(
      getDoc(doc(childDb, 'families', familyId, 'guardianSecurity', ANDROID_OWNER.uid))
    );

    // 4. Android Parent submits feedback with opt-in diagnostics atomically
    const fbBatch = writeBatch(androidOwnerDb);
    fbBatch.set(doc(androidOwnerDb, 'families', familyId, 'feedback', 'fb_android_01'), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      submittedByUid: ANDROID_OWNER.uid,
      category: 'GENERAL_FEEDBACK',
      description: 'Standalone Android Parent onboarding worked smoothly.',
      appVersion: '3.1.0',
      buildNumber: '7',
      platform: 'ANDROID_PARENT',
      osVersion: 'Android 15',
      deviceModelCoarse: 'Pixel 9',
      diagnosticsOptIn: true,
      diagnosticReportId: 'diag_android_01',
      status: 'SUBMITTED',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    fbBatch.set(
      doc(androidOwnerDb, 'families', familyId, 'diagnosticReports', 'diag_android_01'),
      {
        familyId,
        ownerUid: ANDROID_OWNER.uid,
        submittedByUid: ANDROID_OWNER.uid,
        feedbackId: 'fb_android_01',
        consentVersion: 'DIAG_CONSENT_V31',
        dataCategories: ['APP_VERSION', 'SYNC_AND_CONNECTIVITY'],
        sanitizedPayload: {
          appVersion: '3.1.0',
          buildNumber: '7',
          osVersion: 'Android 15',
          deviceModelCoarse: 'Pixel 9',
          syncState: 'IN_SYNC',
          connectivityState: 'CLOUD_ONLINE',
          policyVersionNumber: 1,
          errorCode: 'NONE',
          scrubbedStackTrace: '',
          capturedAtIso: '2026-11-27T22:30:00Z',
        },
        retentionUntil: Timestamp.fromMillis(Date.now() + 90 * 24 * 3_600_000),
        deletionStatus: 'ACTIVE',
        createdAt: serverTimestamp(),
      }
    );
    await assertSucceeds(fbBatch.commit());
  });

  it('EMU-PARITY-002: Android Parent Mode, Optional Companion Web Console, Co-Guardian, and Support Admin interoperate bidirectionally on the exact same Firestore documents', async () => {
    const ownerClientA = getDb(testEnv, ANDROID_OWNER); // Represents Android Parent Mode
    const ownerClientWeb = getDb(testEnv, ANDROID_OWNER); // Represents Optional Companion Web Console (same verified UID)
    const coGuardianDb = getDb(testEnv, CO_GUARDIAN_WEB);
    const supportDb = getDb(testEnv, SUPPORT_ADMIN);

    const familyId = 'fam_p10_bidirectional';
    const child1Id = 'child_p10_one';
    const child2Id = 'child_p10_two';

    // Step 1 (Android): Bootstrap family + Child 1
    await runAndroidAtomicBootstrap(ownerClientA, familyId, child1Id);

    // Step 2 (Web Console): Resolve exact same family via guardianFamilyIndex/{uid}
    const idxSnap = await assertSucceeds(
      getDoc(doc(ownerClientWeb, 'guardianFamilyIndex', ANDROID_OWNER.uid))
    );
    expect(idxSnap.data()?.familyId).toBe(familyId);

    // Step 3 (Web Console): Add Child 2 atomically + update Child 1 policy to v2 + archive Child 2
    const webAddChildBatch = writeBatch(ownerClientWeb);
    webAddChildBatch.set(
      doc(ownerClientWeb, 'families', familyId, 'children', child2Id),
      buildChildPayload(familyId, ANDROID_OWNER.uid, 'Diya', '13_TO_15', 1, 'WEB_CONSOLE', 150)
    );
    webAddChildBatch.set(
      doc(ownerClientWeb, 'families', familyId, 'policies', `${child2Id}_v1`),
      buildPolicyRevisionPayload(
        familyId,
        ANDROID_OWNER.uid,
        child2Id,
        1,
        'Added from Optional Companion Web Console',
        'WEB_CONSOLE',
        150
      )
    );
    await assertSucceeds(webAddChildBatch.commit());

    const webPolicyV2Batch = writeBatch(ownerClientWeb);
    webPolicyV2Batch.update(doc(ownerClientWeb, 'families', familyId, 'children', child1Id), {
      policyVersion: 2,
      dailyTotalLimitMinutes: 90,
      policyAlgorithm: 'HMAC_SHA256',
      publishedByActor: 'WEB_CONSOLE',
      updatedAt: serverTimestamp(),
    });
    webPolicyV2Batch.set(
      doc(ownerClientWeb, 'families', familyId, 'policies', `${child1Id}_v2`),
      buildPolicyRevisionPayload(
        familyId,
        ANDROID_OWNER.uid,
        child1Id,
        2,
        'Weekday limit reduced from Web Console',
        'WEB_CONSOLE',
        90
      )
    );
    await assertSucceeds(webPolicyV2Batch.commit());

    await assertSucceeds(
      updateDoc(doc(ownerClientWeb, 'families', familyId, 'children', child2Id), {
        status: 'ARCHIVED',
        updatedAt: serverTimestamp(),
      })
    );

    // Step 4 (Android): Observe Web Console changes on exact same paths, restore Child 2, bump Child 1 to v3
    const child1FromAndroid = await assertSucceeds(
      getDoc(doc(ownerClientA, 'families', familyId, 'children', child1Id))
    );
    expect(child1FromAndroid.data()?.policyVersion).toBe(2);
    expect(child1FromAndroid.data()?.dailyTotalLimitMinutes).toBe(90);
    expect(child1FromAndroid.data()?.publishedByActor).toBe('WEB_CONSOLE');

    const child2FromAndroid = await assertSucceeds(
      getDoc(doc(ownerClientA, 'families', familyId, 'children', child2Id))
    );
    expect(child2FromAndroid.data()?.status).toBe('ARCHIVED');

    await assertSucceeds(
      updateDoc(doc(ownerClientA, 'families', familyId, 'children', child2Id), {
        status: 'ACTIVE',
        updatedAt: serverTimestamp(),
      })
    );

    const androidV3Batch = writeBatch(ownerClientA);
    androidV3Batch.update(doc(ownerClientA, 'families', familyId, 'children', child1Id), {
      policyVersion: 3,
      dailyTotalLimitMinutes: 105,
      policyAlgorithm: 'ECDSA_P256',
      publishedByActor: 'PARENT_ANDROID',
      updatedAt: serverTimestamp(),
    });
    androidV3Batch.set(
      doc(ownerClientA, 'families', familyId, 'policies', `${child1Id}_v3`),
      buildPolicyRevisionPayload(
        familyId,
        ANDROID_OWNER.uid,
        child1Id,
        3,
        'Restored limit from Android Parent Mode',
        'PARENT_ANDROID',
        105
      )
    );
    await assertSucceeds(androidV3Batch.commit());

    // Step 5 (Android issues FGGUARD1 invite -> Co-Guardian accepts via Web Console -> submits feedback)
    const inviteId = 'ginv_p10_01';
    const inviteSecret = sha256Hex('p10-guardian-invite-secret');
    const inviteHash = sha256Hex(`FG31_GINV:${inviteId}:${inviteSecret}`);
    await assertSucceeds(
      setDoc(doc(ownerClientA, 'families', familyId, 'guardianInvitations', inviteId), {
        familyId,
        ownerUid: ANDROID_OWNER.uid,
        invitedBy: ANDROID_OWNER.uid,
        role: 'GUARDIAN',
        inviteCodeHash: inviteHash,
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: Timestamp.fromMillis(Date.now() + 2 * 24 * 3_600_000),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    const acceptBatch = writeBatch(coGuardianDb);
    acceptBatch.update(doc(coGuardianDb, 'families', familyId, 'guardianInvitations', inviteId), {
      status: 'ACCEPTED',
      claimProof: inviteHash,
      claimedByUid: CO_GUARDIAN_WEB.uid,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    acceptBatch.set(doc(coGuardianDb, 'families', familyId, 'members', CO_GUARDIAN_WEB.uid), {
      familyId,
      ownerUid: ANDROID_OWNER.uid,
      uid: CO_GUARDIAN_WEB.uid,
      displayName: 'Rohan Sharma',
      role: 'GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ANDROID_OWNER.uid,
      invitationId: inviteId,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(acceptBatch.commit());

    // Co-Guardian submits WEB_CONSOLE feedback while Primary Owner submits ANDROID_PARENT feedback
    await assertSucceeds(
      setDoc(doc(coGuardianDb, 'families', familyId, 'feedback', 'fb_web_coguardian'), {
        familyId,
        ownerUid: ANDROID_OWNER.uid,
        submittedByUid: CO_GUARDIAN_WEB.uid,
        category: 'USABILITY',
        description: 'Co-guardian Web Console parity check passed.',
        appVersion: '3.1.0-web',
        buildNumber: '7',
        platform: 'WEB_CONSOLE',
        osVersion: 'Browser',
        deviceModelCoarse: 'Desktop Web',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertSucceeds(
      setDoc(doc(ownerClientA, 'families', familyId, 'feedback', 'fb_android_primary'), {
        familyId,
        ownerUid: ANDROID_OWNER.uid,
        submittedByUid: ANDROID_OWNER.uid,
        category: 'PERFORMANCE',
        description: 'Android Parent Mode saw Web Console updates immediately.',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'ANDROID_PARENT',
        osVersion: 'Android 15',
        deviceModelCoarse: 'Pixel 9',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Step 6 (Support Admin): Triage both ANDROID_PARENT and WEB_CONSOLE tickets through one shared collectionGroup
    const cgSnap = await assertSucceeds(
      getDocs(query(collectionGroup(supportDb, 'feedback'), where('familyId', '==', familyId)))
    );
    const platforms = cgSnap.docs.map((d) => d.data().platform).sort();
    expect(platforms).toEqual(['ANDROID_PARENT', 'WEB_CONSOLE']);

    // Verify Web Console observes Android's Child 1 v3 + restored Child 2
    const child1FromWeb = await assertSucceeds(
      getDoc(doc(ownerClientWeb, 'families', familyId, 'children', child1Id))
    );
    expect(child1FromWeb.data()?.policyVersion).toBe(3);
    expect(child1FromWeb.data()?.dailyTotalLimitMinutes).toBe(105);
    const child2FromWeb = await assertSucceeds(
      getDoc(doc(ownerClientWeb, 'families', familyId, 'children', child2Id))
    );
    expect(child2FromWeb.data()?.status).toBe('ACTIVE');
  });

  it('EMU-PARITY-003: Global default-deny blocks all duplicate/shadow web-only or android-only collections', async () => {
    const ownerDb = getDb(testEnv, ANDROID_OWNER);
    const supportDb = getDb(testEnv, SUPPORT_ADMIN);
    const childDb = getDb(testEnv, CHILD_DEV_ACTOR);
    const familyId = 'fam_p10_shadow_guard';

    await runAndroidAtomicBootstrap(ownerDb, familyId, 'child_p10_guard');

    // Hypothetical duplicate/shadow collections must be universally DENIED
    await assertFails(setDoc(doc(ownerDb, 'webFamilies', familyId), { ownerUid: ANDROID_OWNER.uid }));
    await assertFails(setDoc(doc(ownerDb, 'androidFamilies', familyId), { ownerUid: ANDROID_OWNER.uid }));
    await assertFails(
      setDoc(doc(ownerDb, 'families', familyId, 'webChildren', 'c1'), { familyId })
    );
    await assertFails(
      setDoc(doc(ownerDb, 'families', familyId, 'androidPolicies', 'p1'), { familyId })
    );
    await assertFails(
      setDoc(doc(ownerDb, 'families', familyId, 'parentPins', ANDROID_OWNER.uid), { pin: '1234' })
    );
    await assertFails(getDoc(doc(supportDb, 'webFamilies', familyId)));
    await assertFails(getDoc(doc(childDb, 'families', familyId, 'webChildren', 'c1')));
    await assertFails(getDoc(doc(getDb(testEnv, ACTORS.parentB), 'androidFamilies', familyId)));
  });
});
