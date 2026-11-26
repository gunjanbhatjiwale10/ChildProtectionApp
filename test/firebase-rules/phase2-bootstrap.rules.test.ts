import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collection,
  deleteDoc,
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
} from 'firebase/firestore';
import {
  ACTORS,
  createRulesTestEnv,
  getDb,
  IDS,
  makeCategoryLimits,
  makeChildDoc,
  makeFamilyDoc,
  SECRETS,
  seedBaselineFixtures,
  sha256Hex,
} from './setup';

let testEnv: RulesTestEnvironment;

function makePolicyV1Doc(familyId: string, ownerUid: string, childId: string, ageBand: string) {
  return {
    familyId,
    ownerUid,
    childId,
    version: 1,
    summary: `Initial ${ageBand} policy`,
    publishedByActor: 'PARENT_ANDROID',
    rollbackFromVersion: 0,
    policyChecksum: sha256Hex(`pol-${familyId}-${childId}-${ageBand}`),
    policySignature: 'test-ecdsa-sig',
    policyAlgorithm: 'ECDSA_P256',
    schemaVersion: 31,
    dailyTotalLimitMinutes: 120,
    instantLockActive: false,
    bedtimeEnabled: true,
    bedtimeWeekdayStart: '21:00',
    bedtimeWeekdayEnd: '07:00',
    bedtimeWeekendStart: '22:30',
    bedtimeWeekendEnd: '08:00',
    categoryLimits: makeCategoryLimits(),
    appRules: [],
    blockedDomains: [],
    allowedDomains: [],
    vpnFilterEnabled: true,
    createdAt: serverTimestamp(),
  };
}

function buildFullAtomicBootstrapBatch(
  db: Firestore,
  opts: {
    uid: string;
    familyId: string;
    childId?: string;
    childName?: string;
    ageBand: string;
    invId: string;
    invCodeHash: string;
  }
) {
  const childId = opts.childId ?? 'child-primary-01';
  const policyId = `pol_${childId}_v1`;
  const now = Timestamp.now();
  const batch = writeBatch(db);

  batch.update(doc(db, 'pilotInvitations', opts.invId), {
    status: 'CLAIMED',
    claimProof: opts.invCodeHash,
    claimedByUid: opts.uid,
    claimedFamilyId: opts.familyId,
    claimedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(db, 'guardianFamilyIndex', opts.uid), {
    ownerUid: opts.uid,
    familyId: opts.familyId,
    bootstrapMode: 'PILOT_ENROLLMENT',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(
    doc(db, 'families', opts.familyId),
    makeFamilyDoc(opts.uid, `Family ${opts.uid}`, SECRETS.pinHashA, SECRETS.hmacA, now, {
      pilotInvitationId: opts.invId,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
      consentTimestamp: serverTimestamp(),
    })
  );

  batch.set(doc(db, 'families', opts.familyId, 'members', opts.uid), {
    familyId: opts.familyId,
    ownerUid: opts.uid,
    uid: opts.uid,
    displayName: 'Primary Guardian',
    role: 'PRIMARY_GUARDIAN',
    status: 'ACTIVE',
    invitedBy: opts.uid,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(db, 'families', opts.familyId, 'children', childId), {
    ...makeChildDoc(
      opts.familyId,
      opts.uid,
      opts.childName ?? 'Aarav',
      opts.ageBand,
      SECRETS.pinHashA,
      now
    ),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(
    doc(db, 'families', opts.familyId, 'policies', policyId),
    makePolicyV1Doc(opts.familyId, opts.uid, childId, opts.ageBand)
  );

  return batch;
}

beforeAll(async () => {
  testEnv = await createRulesTestEnv();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await seedBaselineFixtures(testEnv);
});

afterAll(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

describe('Phase 2 — Atomic Family Bootstrap & Owner Uniqueness (Real Emulator)', () => {
  it('EMU-BOOT-001: Single 6-document atomic bootstrap commit creates index, family, primary member, child, policy v1, and claims pilot invitation together', async () => {
    const uid = 'atomic_parent_01';
    const fid = `fam_${sha256Hex(`FG31_FAM:${uid}`).slice(0, 20)}`;
    const db = getDb(testEnv, { uid, email: 'atomic1@example.test', email_verified: true });

    await assertSucceeds(
      buildFullAtomicBootstrapBatch(db, {
        uid,
        familyId: fid,
        ageBand: '13_TO_15',
        invId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    const idxSnap = await assertSucceeds(getDoc(doc(db, 'guardianFamilyIndex', uid)));
    const famSnap = await assertSucceeds(getDoc(doc(db, 'families', fid)));
    const memSnap = await assertSucceeds(getDoc(doc(db, 'families', fid, 'members', uid)));
    const childSnap = await assertSucceeds(getDoc(doc(db, 'families', fid, 'children', 'child-primary-01')));
    const polSnap = await assertSucceeds(getDoc(doc(db, 'families', fid, 'policies', 'pol_child-primary-01_v1')));
    const invSnap = await assertSucceeds(getDoc(doc(db, 'pilotInvitations', IDS.invAvail1)));

    expect(idxSnap.data()?.familyId).toBe(fid);
    expect(famSnap.data()?.ownerUid).toBe(uid);
    expect(memSnap.data()?.role).toBe('PRIMARY_GUARDIAN');
    expect(childSnap.data()?.ageBand).toBe('13_TO_15');
    expect(polSnap.data()?.version).toBe(1);
    expect(invSnap.data()?.status).toBe('CLAIMED');
    expect(invSnap.data()?.claimedFamilyId).toBe(fid);
  });

  it('EMU-BOOT-002: Failure in child payload (invalid ageBand) rolls back ENTIRE atomic bootstrap leaving zero partial docs and invitation still AVAILABLE', async () => {
    const uid = 'atomic_rollback_parent';
    const fid = `fam_${sha256Hex(`FG31_FAM:${uid}`).slice(0, 20)}`;
    const db = getDb(testEnv, { uid, email: 'rollback@example.test', email_verified: true });

    await assertFails(
      buildFullAtomicBootstrapBatch(db, {
        uid,
        familyId: fid,
        ageBand: 'INVALID_AGE_BAND',
        invId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      expect((await getDoc(doc(adminDb, 'guardianFamilyIndex', uid))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'families', fid))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'families', fid, 'members', uid))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'families', fid, 'children', 'child-primary-01'))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail1))).data()?.status).toBe('AVAILABLE');
    });
  });

  it('EMU-BOOT-003: Creating a family without guardianFamilyIndex or without PRIMARY_GUARDIAN member is denied', async () => {
    const uid = 'orphan_parent_uid';
    const fid = 'fam_orphan_attempt';
    const db = getDb(testEnv, { uid, email: 'orphan@example.test', email_verified: true });
    const now = Timestamp.now();

    // Missing guardianFamilyIndex
    const noIndexBatch = writeBatch(db);
    noIndexBatch.update(doc(db, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: uid,
      claimedFamilyId: fid,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    noIndexBatch.set(
      doc(db, 'families', fid),
      makeFamilyDoc(uid, 'No Index Family', SECRETS.pinHashA, SECRETS.hmacA, now, {
        pilotInvitationId: IDS.invAvail1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    noIndexBatch.set(doc(db, 'families', fid, 'members', uid), {
      familyId: fid,
      ownerUid: uid,
      uid,
      displayName: 'Orphan',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: uid,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(noIndexBatch.commit());

    // Missing PRIMARY_GUARDIAN member
    const noMemberBatch = writeBatch(db);
    noMemberBatch.update(doc(db, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: uid,
      claimedFamilyId: fid,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    noMemberBatch.set(doc(db, 'guardianFamilyIndex', uid), {
      ownerUid: uid,
      familyId: fid,
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    noMemberBatch.set(
      doc(db, 'families', fid),
      makeFamilyDoc(uid, 'No Member Family', SECRETS.pinHashA, SECRETS.hmacA, now, {
        pilotInvitationId: IDS.invAvail1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    await assertFails(noMemberBatch.commit());
  });

  it('EMU-OWNER-002: Existing family owner is denied creating a second family or consuming a second pilot invitation', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);

    await assertFails(
      buildFullAtomicBootstrapBatch(parentA, {
        uid: ACTORS.parentA.uid,
        familyId: 'fam_alpha_second_attempt',
        ageBand: '9_TO_12',
        invId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    // Second invitation remains unconsumed (AVAILABLE)
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      expect((await getDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail1))).data()?.status).toBe('AVAILABLE');
      expect((await getDoc(doc(adminDb, 'families', 'fam_alpha_second_attempt'))).exists()).toBe(false);
    });
  });

  it('EMU-OWNER-CONCURRENT: Two genuinely overlapping concurrent family creations by the SAME parent UID yield strictly 1 winner and preserve the second invitation', async () => {
    const uid = 'same_owner_race_uid';
    const db1 = getDb(testEnv, { uid, email: 'same.race@example.test', email_verified: true });
    const db2 = getDb(testEnv, { uid, email: 'same.race@example.test', email_verified: true });

    const attempt1 = buildFullAtomicBootstrapBatch(db1, {
      uid,
      familyId: 'fam_same_race_1',
      ageBand: 'UNDER_9',
      invId: IDS.invAvail1,
      invCodeHash: SECRETS.invCode1Hash,
    }).commit();

    const attempt2 = buildFullAtomicBootstrapBatch(db2, {
      uid,
      familyId: 'fam_same_race_2',
      ageBand: '16_PLUS',
      invId: IDS.invAvail2,
      invCodeHash: SECRETS.invCode2Hash,
    }).commit();

    const results = await Promise.allSettled([attempt1, attempt2]);
    const succeeded = results.filter((r) => r.status === 'fulfilled');
    const rejected = results.filter((r) => r.status === 'rejected');

    expect(succeeded).toHaveLength(1);
    expect(rejected).toHaveLength(1);

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      const idx = await getDoc(doc(adminDb, 'guardianFamilyIndex', uid));
      expect(idx.exists()).toBe(true);
      const winningFid = idx.data()?.familyId;
      expect(['fam_same_race_1', 'fam_same_race_2']).toContain(winningFid);

      const inv1 = (await getDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail1))).data()?.status;
      const inv2 = (await getDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail2))).data()?.status;
      expect([inv1, inv2].sort()).toEqual(['AVAILABLE', 'CLAIMED']);
    });
  });

  it('EMU-INDEX-SECURITY: Cross-UID index access, collection list, familyId mutation, and live-family index deletion are denied; atomic family+index delete succeeds', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const parentB = getDb(testEnv, ACTORS.parentB);

    // Cross-UID get denied
    await assertFails(getDoc(doc(parentA, 'guardianFamilyIndex', ACTORS.parentB.uid)));
    // Collection list denied
    await assertFails(getDocs(collection(parentA, 'guardianFamilyIndex')));
    // Cross-UID create denied
    await assertFails(
      setDoc(doc(parentB, 'guardianFamilyIndex', 'spoofed_other_uid'), {
        ownerUid: 'spoofed_other_uid',
        familyId: 'fam_spoof',
        bootstrapMode: 'GRANDFATHERED_V30',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    // Update (mutating familyId) strictly denied (immutable)
    await assertFails(
      updateDoc(doc(parentA, 'guardianFamilyIndex', ACTORS.parentA.uid), {
        familyId: 'fam_mutated',
        updatedAt: serverTimestamp(),
      })
    );
    // Deleting index while family still exists is denied
    await assertFails(deleteDoc(doc(parentA, 'guardianFamilyIndex', ACTORS.parentA.uid)));

    // Atomic delete of family + guardianFamilyIndex succeeds
    const closeBatch = writeBatch(parentA);
    closeBatch.delete(doc(parentA, 'families', IDS.famA));
    closeBatch.delete(doc(parentA, 'guardianFamilyIndex', ACTORS.parentA.uid));
    await assertSucceeds(closeBatch.commit());
  });

  it.each([
    ['EMU-AGE-001', 'UNDER_9'],
    ['EMU-AGE-002', '9_TO_12'],
    ['EMU-AGE-003', '13_TO_15'],
    ['EMU-AGE-004', '16_PLUS'],
  ])('%s: Atomic bootstrap persists exact selected ageBand %s without coercion', async (_id, band) => {
    const uid = `age_parent_${band.toLowerCase()}`;
    const fid = `fam_${sha256Hex(`FG31_FAM:${uid}`).slice(0, 20)}`;
    const db = getDb(testEnv, { uid, email: `${uid}@example.test`, email_verified: true });

    await assertSucceeds(
      buildFullAtomicBootstrapBatch(db, {
        uid,
        familyId: fid,
        ageBand: band,
        invId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    const childSnap = await assertSucceeds(getDoc(doc(db, 'families', fid, 'children', 'child-primary-01')));
    expect(childSnap.data()?.ageBand).toBe(band);
  });

  it('EMU-GRANDFATHER-001: Single pre-existing v3.0 family owner can create GRANDFATHERED_V30 index once without invite, cannot hijack other family or create second family', async () => {
    const v30Uid = 'legacy_v30_single_owner';
    const v30Fid = 'fam_legacy_v30_001';
    const now = Timestamp.now();

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      await setDoc(
        doc(adminDb, 'families', v30Fid),
        makeFamilyDoc(v30Uid, 'Legacy v3.0 Family', SECRETS.pinHashA, SECRETS.hmacA, now)
      );
    });

    const v30Db = getDb(testEnv, { uid: v30Uid, email: 'legacy@example.test', email_verified: true });

    // Cannot grandfather another user's family
    await assertFails(
      setDoc(doc(v30Db, 'guardianFamilyIndex', v30Uid), {
        ownerUid: v30Uid,
        familyId: IDS.famA,
        bootstrapMode: 'GRANDFATHERED_V30',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Legitimate single-family grandfathering succeeds once
    await assertSucceeds(
      setDoc(doc(v30Db, 'guardianFamilyIndex', v30Uid), {
        ownerUid: v30Uid,
        familyId: v30Fid,
        bootstrapMode: 'GRANDFATHERED_V30',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // After indexing, creating a second family with a valid pilot invitation is strictly denied
    await assertFails(
      buildFullAtomicBootstrapBatch(v30Db, {
        uid: v30Uid,
        familyId: 'fam_legacy_second_forbidden',
        ageBand: '9_TO_12',
        invId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );
  });

  it('EMU-GRANDFATHER-002: Multi-family legacy anomaly returns >1 rows on limit(2) owner query so clients halt instead of auto-selecting', async () => {
    const anomalyUid = 'legacy_multi_anomaly_uid';
    const now = Timestamp.now();

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      await setDoc(
        doc(adminDb, 'families', 'fam_legacy_dup_1'),
        makeFamilyDoc(anomalyUid, 'Legacy Dup One', SECRETS.pinHashA, SECRETS.hmacA, now)
      );
      await setDoc(
        doc(adminDb, 'families', 'fam_legacy_dup_2'),
        makeFamilyDoc(anomalyUid, 'Legacy Dup Two', SECRETS.pinHashA, SECRETS.hmacA, now)
      );
    });

    const anomalyDb = getDb(testEnv, { uid: anomalyUid, email: 'anomaly@example.test', email_verified: true });
    const indexSnap = await assertSucceeds(getDoc(doc(anomalyDb, 'guardianFamilyIndex', anomalyUid)));
    expect(indexSnap.exists()).toBe(false);

    const legacySnap = await assertSucceeds(
      getDocs(query(collection(anomalyDb, 'families'), where('ownerUid', '==', anomalyUid), limit(2)))
    );
    expect(legacySnap.size).toBe(2);
  });
});
