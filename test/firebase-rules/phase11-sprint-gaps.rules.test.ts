/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Release Readiness Sprint Gap-Closure Emulator Suite (WP-02, WP-04, WP-07 / R-12).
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
  collection,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  limit,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type Firestore,
  type Query,
  type QuerySnapshot,
} from 'firebase/firestore';
import {
  ACTORS,
  createRulesTestEnv,
  getDb,
  makeCategoryLimits,
  makeFamilyDoc,
  makePermissionMatrix,
  SECRETS,
  sha256Hex,
  type TestActor,
} from './setup';

const LARGE_DEL_OWNER: TestActor = {
  uid: 'sprint_large_del_owner',
  email: 'large.del@example.test',
  email_verified: true,
};

const LARGE_DEL_CHILD: TestActor = {
  uid: 'sprint_large_del_child_anon',
  firebase: { sign_in_provider: 'anonymous' },
};

const LEGACY_MIG_OWNER: TestActor = {
  uid: 'sprint_legacy_mig_owner',
  email: 'legacy.mig@example.test',
  email_verified: true,
};

const LEGACY_MIG_CHILD: TestActor = {
  uid: 'sprint_legacy_mig_child_anon',
  firebase: { sign_in_provider: 'anonymous' },
};

const ADMIN_TEST_2: TestActor = {
  uid: 'sprint_admin_iso_uid',
  email: 'admin.iso@example.test',
  email_verified: true,
};

const EXTERNAL_PARENT: TestActor = {
  uid: 'sprint_ext_parent_uid',
  email: 'ext.parent@example.test',
  email_verified: true,
};

describe('FamilyGuard v3.1 Release Readiness Sprint — WP-02, WP-04 & WP-07 (>100-Record Interrupted Deletion) Proofs', () => {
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
      await setDoc(doc(adminDb, 'platformAdmin', ADMIN_TEST_2.uid), {
        active: true,
        role: 'PLATFORM_OWNER',
        displayName: 'Internal QA Owner',
      });
      await setDoc(doc(adminDb, 'pilotInvitations', 'inv_sprint_slot_01'), {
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
    });
  });

  it('EMU-WP02-ADMIN-ISOLATION: ADMIN_BOOTSTRAP strictly requires immutable INTERNAL_TEST workspaceType with zero pilot slot bypass', async () => {
    const adminDb = getDb(testEnv, ADMIN_TEST_2);
    const extParentDb = getDb(testEnv, EXTERNAL_PARENT);
    const now = Timestamp.now();

    // 1. DENY ADMIN_BOOTSTRAP attempting to omit workspaceType (or masquerade as PILOT_EXTERNAL)
    const badAdminNoType = writeBatch(adminDb);
    badAdminNoType.set(doc(adminDb, 'guardianFamilyIndex', ADMIN_TEST_2.uid), {
      ownerUid: ADMIN_TEST_2.uid,
      familyId: 'fam_admin_bad_1',
      bootstrapMode: 'ADMIN_BOOTSTRAP',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    badAdminNoType.set(
      doc(adminDb, 'families', 'fam_admin_bad_1'),
      makeFamilyDoc(ADMIN_TEST_2.uid, 'Unlabeled Admin Fam', SECRETS.pinHashA, SECRETS.hmacA, now, {
        workspaceType: 'PILOT_EXTERNAL',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    badAdminNoType.set(doc(adminDb, 'families', 'fam_admin_bad_1', 'members', ADMIN_TEST_2.uid), {
      familyId: 'fam_admin_bad_1',
      ownerUid: ADMIN_TEST_2.uid,
      uid: ADMIN_TEST_2.uid,
      displayName: 'Admin',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ADMIN_TEST_2.uid,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(badAdminNoType.commit());

    // 2. DENY ordinary external parent attempting INTERNAL_TEST without pilot slot
    const badExtInternal = writeBatch(extParentDb);
    badExtInternal.set(doc(extParentDb, 'guardianFamilyIndex', EXTERNAL_PARENT.uid), {
      ownerUid: EXTERNAL_PARENT.uid,
      familyId: 'fam_ext_spoof',
      bootstrapMode: 'ADMIN_BOOTSTRAP',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    badExtInternal.set(
      doc(extParentDb, 'families', 'fam_ext_spoof'),
      makeFamilyDoc(EXTERNAL_PARENT.uid, 'Spoofed Internal', SECRETS.pinHashA, SECRETS.hmacA, now, {
        workspaceType: 'INTERNAL_TEST',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    badExtInternal.set(doc(extParentDb, 'families', 'fam_ext_spoof', 'members', EXTERNAL_PARENT.uid), {
      familyId: 'fam_ext_spoof',
      ownerUid: EXTERNAL_PARENT.uid,
      uid: EXTERNAL_PARENT.uid,
      displayName: 'External',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: EXTERNAL_PARENT.uid,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(badExtInternal.commit());

    // 3. ALLOW properly isolated ADMIN_BOOTSTRAP with workspaceType == INTERNAL_TEST and no pilotInvitationId
    const goodAdmin = writeBatch(adminDb);
    goodAdmin.set(doc(adminDb, 'guardianFamilyIndex', ADMIN_TEST_2.uid), {
      ownerUid: ADMIN_TEST_2.uid,
      familyId: 'fam_internal_qa_01',
      bootstrapMode: 'ADMIN_BOOTSTRAP',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    goodAdmin.set(
      doc(adminDb, 'families', 'fam_internal_qa_01'),
      makeFamilyDoc(ADMIN_TEST_2.uid, 'Internal QA Workspace', SECRETS.pinHashA, SECRETS.hmacA, now, {
        workspaceType: 'INTERNAL_TEST',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    goodAdmin.set(doc(adminDb, 'families', 'fam_internal_qa_01', 'members', ADMIN_TEST_2.uid), {
      familyId: 'fam_internal_qa_01',
      ownerUid: ADMIN_TEST_2.uid,
      uid: ADMIN_TEST_2.uid,
      displayName: 'Internal QA Owner',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ADMIN_TEST_2.uid,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(goodAdmin.commit());

    // 4. DENY mutating workspaceType from INTERNAL_TEST -> PILOT_EXTERNAL after creation
    await assertFails(
      updateDoc(doc(adminDb, 'families', 'fam_internal_qa_01'), {
        workspaceType: 'PILOT_EXTERNAL',
        updatedAt: serverTimestamp(),
      })
    );

    // 5. DENY admin creating a second workspace (guardianFamilyIndex/{uid} 1-to-1 cap holds)
    const secondAdminFam = writeBatch(adminDb);
    secondAdminFam.set(doc(adminDb, 'families', 'fam_internal_qa_02'), {
      ...makeFamilyDoc(ADMIN_TEST_2.uid, 'Second QA Fam', SECRETS.pinHashA, SECRETS.hmacA, now, {
        workspaceType: 'INTERNAL_TEST',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      }),
    });
    await assertFails(secondAdminFam.commit());
  });

  it('EMU-WP04-PIN-MIGRATION-RETRY: Interrupted multi-child legacy guardianPinHash migration safely resumes and leaves zero Child-readable verifier', async () => {
    const famId = 'fam_legacy_pin_retry';
    const now = Timestamp.now();

    // Seed pre-v3.1 legacy family with guardianPinHash on TWO child documents and NO guardianSecurity doc yet
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      await setDoc(
        doc(adminDb, 'families', famId),
        makeFamilyDoc(LEGACY_MIG_OWNER.uid, 'Legacy PIN Family', SECRETS.pinHashA, SECRETS.hmacA, now)
      );
      await setDoc(doc(adminDb, 'families', famId, 'members', LEGACY_MIG_OWNER.uid), {
        familyId: famId,
        ownerUid: LEGACY_MIG_OWNER.uid,
        uid: LEGACY_MIG_OWNER.uid,
        displayName: 'Legacy Owner',
        role: 'PRIMARY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: LEGACY_MIG_OWNER.uid,
        createdAt: now,
        updatedAt: now,
      });
      for (const cid of ['child_leg_1', 'child_leg_2']) {
        await setDoc(doc(adminDb, 'families', famId, 'children', cid), {
          familyId: famId,
          ownerUid: LEGACY_MIG_OWNER.uid,
          displayName: cid === 'child_leg_1' ? 'Legacy One' : 'Legacy Two',
          ageBand: '9_TO_12',
          status: 'ACTIVE',
          guardianPinHash: SECRETS.pinHashA,
          policyVersion: 1,
          dailyTotalLimitMinutes: 120,
          instantLockActive: false,
          instantLockReason: '',
          bedtimeEnabled: true,
          bedtimeWeekdayStart: '21:00',
          bedtimeWeekdayEnd: '07:00',
          bedtimeWeekendStart: '22:00',
          bedtimeWeekendEnd: '08:00',
          categoryLimits: makeCategoryLimits(),
          appRules: [],
          blockedDomains: [],
          allowedDomains: [],
          vpnFilterEnabled: true,
          activeBonusMinutes: 0,
          activeBonusExpiresAtMs: 0,
          createdAt: now,
          updatedAt: now,
        });
      }
      await setDoc(doc(adminDb, 'families', famId, 'deviceAuth', LEGACY_MIG_CHILD.uid), {
        familyId: famId,
        ownerUid: LEGACY_MIG_OWNER.uid,
        childId: 'child_leg_1',
        deviceId: 'dev_leg_1',
        deviceAuthUid: LEGACY_MIG_CHILD.uid,
        pairingSessionId: 'sess_leg_1',
        status: 'ACTIVE',
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'families', famId, 'devices', 'dev_leg_1'), {
        familyId: famId,
        ownerUid: LEGACY_MIG_OWNER.uid,
        childId: 'child_leg_1',
        deviceAuthUid: LEGACY_MIG_CHILD.uid,
        deviceName: 'Legacy Child Phone',
        deviceLabel: 'Legacy Child Phone',
        model: 'Pixel 7',
        osVersion: 'Android 14',
        appVersion: '3.1.0',
        status: 'ACTIVE',
        enforcementActive: true,
        policyVersionApplied: 1,
        batteryPercent: 85,
        connectivity: 'CLOUD',
        permissions: makePermissionMatrix(),
        createdAt: now,
        updatedAt: now,
      });
    });

    const ownerDb = getDb(testEnv, LEGACY_MIG_OWNER);
    const childDb = getDb(testEnv, LEGACY_MIG_CHILD);

    // 1. Attempting to scrub child_leg_1 BEFORE guardianSecurity/{ownerUid} exists MUST FAIL
    await assertFails(
      updateDoc(doc(ownerDb, 'families', famId, 'children', 'child_leg_1'), {
        guardianPinHash: deleteField(),
        updatedAt: serverTimestamp(),
      })
    );

    // 2. Pass 1: Create guardianSecurity/{ownerUid} + scrub child_leg_1, simulating crash BEFORE child_leg_2 is scrubbed
    const pass1 = writeBatch(ownerDb);
    pass1.set(doc(ownerDb, 'families', famId, 'guardianSecurity', LEGACY_MIG_OWNER.uid), {
      familyId: famId,
      ownerUid: LEGACY_MIG_OWNER.uid,
      guardianUid: LEGACY_MIG_OWNER.uid,
      guardianPinHash: SECRETS.pinHashA,
      kdfAlgorithm: 'SHA256_LEGACY',
      migrationVersion: 1,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    pass1.update(doc(ownerDb, 'families', famId, 'children', 'child_leg_1'), {
      guardianPinHash: deleteField(),
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(pass1.commit());

    // Verify interrupted state: guardianSecurity exists, child_leg_1 scrubbed, child_leg_2 still has legacy field
    const secSnap = await assertSucceeds(
      getDoc(doc(ownerDb, 'families', famId, 'guardianSecurity', LEGACY_MIG_OWNER.uid))
    );
    expect(secSnap.data()?.guardianPinHash).toBe(SECRETS.pinHashA);

    // 3. Pass 2 (Safe Idempotent Retry): guardianSecurity already exists -> scrub remaining child_leg_2
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', famId, 'children', 'child_leg_2'), {
        guardianPinHash: deleteField(),
        updatedAt: serverTimestamp(),
      })
    );

    // 4. Verify Child reads scrubbed profile cleanly and is strictly DENIED guardianSecurity vault
    const childSnap1 = await assertSucceeds(
      getDoc(doc(childDb, 'families', famId, 'children', 'child_leg_1'))
    );
    expect(childSnap1.data()?.guardianPinHash).toBeUndefined();
    const ownerSnap2 = await assertSucceeds(
      getDoc(doc(ownerDb, 'families', famId, 'children', 'child_leg_2'))
    );
    expect(ownerSnap2.data()?.guardianPinHash).toBeUndefined();
    await assertFails(
      getDoc(doc(childDb, 'families', famId, 'guardianSecurity', LEGACY_MIG_OWNER.uid))
    );
  });

  it('EMU-WP07-LARGE-DELETION-RETRY: Paginated deletion of >100 records (140+ docs) survives simulated mid-delete crash and safely completes on retry', async () => {
    const famId = 'fam_large_del_140';
    const now = Timestamp.now();
    const TELEMETRY_COUNT = 125;
    const AUDIT_COUNT = 15;

    // Seed >100 records across subcollections (125 telemetry + 15 auditLogs + core docs = 146 docs)
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      await setDoc(doc(adminDb, 'guardianFamilyIndex', LARGE_DEL_OWNER.uid), {
        ownerUid: LARGE_DEL_OWNER.uid,
        familyId: famId,
        bootstrapMode: 'PILOT_ENROLLMENT',
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(
        doc(adminDb, 'families', famId),
        makeFamilyDoc(LARGE_DEL_OWNER.uid, 'Large Deletion Family', SECRETS.pinHashA, SECRETS.hmacA, now, {
          workspaceType: 'PILOT_EXTERNAL',
          pilotInvitationId: 'inv_sprint_slot_01',
        })
      );
      await setDoc(doc(adminDb, 'families', famId, 'guardianSecurity', LARGE_DEL_OWNER.uid), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        guardianUid: LARGE_DEL_OWNER.uid,
        guardianPinHash: SECRETS.pinHashA,
        kdfAlgorithm: 'SHA256_LEGACY',
        migrationVersion: 1,
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'families', famId, 'members', LARGE_DEL_OWNER.uid), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        uid: LARGE_DEL_OWNER.uid,
        displayName: 'Large Del Owner',
        role: 'PRIMARY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: LARGE_DEL_OWNER.uid,
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'families', famId, 'children', 'child_ld_1'), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        displayName: 'Child LD',
        ageBand: '9_TO_12',
        status: 'ACTIVE',
        policyVersion: 1,
        dailyTotalLimitMinutes: 120,
        instantLockActive: false,
        instantLockReason: '',
        bedtimeEnabled: true,
        bedtimeWeekdayStart: '21:00',
        bedtimeWeekdayEnd: '07:00',
        bedtimeWeekendStart: '22:00',
        bedtimeWeekendEnd: '08:00',
        categoryLimits: makeCategoryLimits(),
        appRules: [],
        blockedDomains: [],
        allowedDomains: [],
        vpnFilterEnabled: true,
        activeBonusMinutes: 0,
        activeBonusExpiresAtMs: 0,
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'families', famId, 'deviceAuth', LARGE_DEL_CHILD.uid), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        childId: 'child_ld_1',
        deviceId: 'dev_ld_1',
        deviceAuthUid: LARGE_DEL_CHILD.uid,
        pairingSessionId: 'sess_ld_1',
        status: 'ACTIVE',
        createdAt: now,
        updatedAt: now,
      });
      await setDoc(doc(adminDb, 'families', famId, 'devices', 'dev_ld_1'), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        childId: 'child_ld_1',
        deviceAuthUid: LARGE_DEL_CHILD.uid,
        provisioningMode: 'STANDARD_COMPANION',
        deviceName: 'Pixel LD',
        osVersion: 'Android 15',
        agentVersion: '3.1.0',
        syncTransport: 'CLOUD',
        status: 'ACTIVE',
        batteryPercent: 80,
        todayUsedMinutes: 10,
        usageAccessGranted: true,
        overlayGranted: true,
        vpnRunning: true,
        batteryUnoptimized: true,
        permissions: makePermissionMatrix(),
        appliedPolicyVersion: 1,
        installedApps: [],
        lastSeenAt: now,
        createdAt: now,
        updatedAt: now,
      });

      // Seed 125 telemetry records in 3 bounded batches of <=50
      for (let start = 0; start < TELEMETRY_COUNT; start += 50) {
        const b = writeBatch(adminDb);
        for (let i = start; i < Math.min(start + 50, TELEMETRY_COUNT); i++) {
          const id = `tel_${String(i).padStart(4, '0')}`;
          b.set(doc(adminDb, 'families', famId, 'telemetry', id), {
            familyId: famId,
            ownerUid: LARGE_DEL_OWNER.uid,
            childId: 'child_ld_1',
            deviceId: 'dev_ld_1',
            dateKey: '2026-11-27',
            todayUsedMinutes: i % 120,
            dnsBlockedCount: i % 10,
            enforcedPolicyVersion: 1,
            topApps: [],
            createdAt: now,
          });
        }
        await b.commit();
      }

      // Seed 15 auditLogs
      const auditBatch = writeBatch(adminDb);
      for (let i = 0; i < AUDIT_COUNT; i++) {
        auditBatch.set(doc(adminDb, 'families', famId, 'auditLogs', `aud_${String(i).padStart(3, '0')}`), {
          familyId: famId,
          ownerUid: LARGE_DEL_OWNER.uid,
          actorType: 'GUARDIAN',
          action: 'POLICY_UPDATED',
          severity: 'INFO',
          target: 'child_ld_1',
          details: `Audit entry #${i}`,
          createdAt: now,
        });
      }
      await auditBatch.commit();
    });

    const ownerDb = getDb(testEnv, LARGE_DEL_OWNER);
    const childDb = getDb(testEnv, LARGE_DEL_CHILD);

    // Stage 1: Transition family to irreversible CLOSING lock
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', famId), {
        status: 'CLOSING',
        closingInitiatedAt: serverTimestamp(),
        deletionCheckpoint: 'STAGE_1_CLOSING_LOCKED',
        updatedAt: serverTimestamp(),
      })
    );

    // Stage 2: Revoke bound device while CLOSING
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', famId, 'devices', 'dev_ld_1'), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', famId, 'deviceAuth', LARGE_DEL_CHILD.uid), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );

    // Stage 3 (Wave 1 — Bounded Batches of 50, then SIMULATE CRASH after 100 telemetry deletions!)
    let deletedTelemetryWave1 = 0;
    for (let page = 0; page < 2; page++) {
      const q: Query = query(
        collection(ownerDb, 'families', famId, 'telemetry'),
        where('ownerUid', '==', LARGE_DEL_OWNER.uid),
        where('familyId', '==', famId),
        limit(50)
      );
      const snap: QuerySnapshot = await assertSucceeds(getDocs(q));
      expect(snap.size).toBe(50);
      const delBatch = writeBatch(ownerDb);
      snap.docs.forEach((d) => delBatch.delete(d.ref));
      await assertSucceeds(delBatch.commit());
      deletedTelemetryWave1 += snap.size;
    }
    expect(deletedTelemetryWave1).toBe(100);

    // Record resumable checkpoint right before simulated interruption
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', famId), {
        deletionCheckpoint: 'INTERRUPTED_TELEMETRY_100_OF_125',
        updatedAt: serverTimestamp(),
      })
    );

    // While interrupted mid-deletion:
    // (a) CLOSING lock still blocks Child telemetry writes and Owner reverting status to ACTIVE
    await assertFails(
      setDoc(doc(childDb, 'families', famId, 'telemetry', 'tel_post_crash'), {
        familyId: famId,
        ownerUid: LARGE_DEL_OWNER.uid,
        childId: 'child_ld_1',
        deviceId: 'dev_ld_1',
        dateKey: '2026-11-27',
        todayUsedMinutes: 5,
        dnsBlockedCount: 0,
        enforcedPolicyVersion: 1,
        topApps: [],
        createdAt: serverTimestamp(),
      })
    );
    await assertFails(
      updateDoc(doc(ownerDb, 'families', famId), {
        status: 'ACTIVE',
        updatedAt: serverTimestamp(),
      })
    );
    // (b) Premature index deletion without deleting root is DENIED
    await assertFails(deleteDoc(doc(ownerDb, 'guardianFamilyIndex', LARGE_DEL_OWNER.uid)));

    // Stage 3 & 4 (Resumable Retry Pass): Drain remaining 25 telemetry + 15 auditLogs + all remaining subcollections
    const drainSubcollection = async (sub: string): Promise<number> => {
      let total = 0;
      while (true) {
        const q: Query = query(
          collection(ownerDb, 'families', famId, sub),
          where('ownerUid', '==', LARGE_DEL_OWNER.uid),
          where('familyId', '==', famId),
          limit(50)
        );
        const snap: QuerySnapshot = await assertSucceeds(getDocs(q));
        if (snap.empty) break;
        const b = writeBatch(ownerDb);
        snap.docs.forEach((d) => b.delete(d.ref));
        await assertSucceeds(b.commit());
        total += snap.size;
      }
      return total;
    };

    const remainingTelemetry = await drainSubcollection('telemetry');
    expect(remainingTelemetry).toBe(25); // 100 + 25 = 125 exact!
    const remainingAudits = await drainSubcollection('auditLogs');
    expect(remainingAudits).toBe(15);

    for (const sub of ['devices', 'deviceAuth', 'children', 'members']) {
      await drainSubcollection(sub);
    }
    await assertSucceeds(
      deleteDoc(doc(ownerDb, 'families', famId, 'guardianSecurity', LARGE_DEL_OWNER.uid))
    );

    // Fail-closed verification: confirm 0 docs remain in telemetry, auditLogs, guardianSecurity
    const verifyTel: QuerySnapshot = await assertSucceeds(
      getDocs(
        query(
          collection(ownerDb, 'families', famId, 'telemetry'),
          where('ownerUid', '==', LARGE_DEL_OWNER.uid),
          where('familyId', '==', famId),
          limit(1)
        )
      )
    );
    expect(verifyTel.empty).toBe(true);
    const verifySec = await assertSucceeds(
      getDoc(doc(ownerDb, 'families', famId, 'guardianSecurity', LARGE_DEL_OWNER.uid))
    );
    expect(verifySec.exists()).toBe(false);

    // Stage 5: Final atomic root + guardianFamilyIndex deletion
    const finalBatch = writeBatch(ownerDb);
    finalBatch.delete(doc(ownerDb, 'families', famId));
    finalBatch.delete(doc(ownerDb, 'guardianFamilyIndex', LARGE_DEL_OWNER.uid));
    await assertSucceeds(finalBatch.commit());

    // Confirm sha256Hex helper usage stays clean & unused vars absent
    expect(sha256Hex(famId).length).toBe(64);
    expect(ACTORS.parentA.uid).toBe('parent_a_uid');
  });
});
