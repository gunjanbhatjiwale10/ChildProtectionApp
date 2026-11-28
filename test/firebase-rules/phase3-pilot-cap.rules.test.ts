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
  runTransaction,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';
import {
  ACTORS,
  IDS,
  SECRETS,
  createRulesTestEnv,
  getDb,
  makeChildDoc,
  makeFamilyDoc,
  seedBaselineFixtures,
  sha256Hex,
} from './setup';

let testEnv: RulesTestEnvironment;

function deriveSlotInvite(slotNumber: number) {
  const padded = String(slotNumber).padStart(3, '0');
  const rawCode = `FG31-SLOT-0${padded}-PILOT`;
  const normalized = rawCode.replace(/[^A-Z0-9]/g, '');
  const codeHash = sha256Hex(`FG31_PILOT_INVITE:${normalized}`);
  const docId = `inv_${codeHash.slice(0, 24)}`;
  return { slotNumber, rawCode, codeHash, docId };
}

function buildAtomicSlotClaimBatch(
  db: ReturnType<typeof getDb>,
  opts: {
    uid: string;
    familyId: string;
    invDocId: string;
    invCodeHash: string;
    childId?: string;
    displayName?: string;
  }
) {
  const now = Timestamp.now();
  const childId = opts.childId ?? `child_${opts.familyId}`;
  const policyId = `pol_${childId}_v1`;
  const batch = writeBatch(db);

  batch.update(doc(db, 'pilotInvitations', opts.invDocId), {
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
    makeFamilyDoc(opts.uid, `Pilot Family ${opts.familyId}`, SECRETS.pinHashA, SECRETS.hmacA, now, {
      pilotInvitationId: opts.invDocId,
      consentTimestamp: serverTimestamp(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );

  batch.set(doc(db, 'families', opts.familyId, 'members', opts.uid), {
    familyId: opts.familyId,
    ownerUid: opts.uid,
    uid: opts.uid,
    displayName: opts.displayName ?? `Guardian ${opts.uid}`,
    role: 'PRIMARY_GUARDIAN',
    status: 'ACTIVE',
    invitedBy: opts.uid,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(db, 'families', opts.familyId, 'children', childId), {
    ...makeChildDoc(opts.familyId, opts.uid, 'Child One', '9_TO_12', SECRETS.pinHashA, now),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(db, 'families', opts.familyId, 'policies', policyId), {
    familyId: opts.familyId,
    ownerUid: opts.uid,
    childId,
    version: 1,
    summary: 'Initial pilot policy v1',
    publishedByActor: 'PARENT_ANDROID',
    rollbackFromVersion: 0,
    dailyTotalLimitMinutes: 120,
    instantLockActive: false,
    bedtimeEnabled: true,
    bedtimeWeekdayStart: '21:00',
    bedtimeWeekdayEnd: '07:00',
    bedtimeWeekendStart: '22:00',
    bedtimeWeekendEnd: '08:00',
    categoryLimits: { GAMES: 45, SOCIAL: 30, ENTERTAINMENT: 60, EDUCATION: 180 },
    appRules: [],
    blockedDomains: [],
    allowedDomains: [],
    vpnFilterEnabled: true,
    createdAt: serverTimestamp(),
  });

  return batch;
}

describe('Phase 3 — Hard 100-Slot Pilot Inventory & Server-Enforced Quota Boundary (Real Firebase Emulator)', () => {
  beforeAll(async () => {
    testEnv = await createRulesTestEnv();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seedBaselineFixtures(testEnv);
  });

  afterAll(async () => {
    await testEnv.cleanup();
  });

  it('EMU-PILOT-001 (Parent & Admin): Neither ordinary parent nor platformAdmin/Web Console can create or expand pilotInvitations; parent cannot list', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const admin = getDb(testEnv, ACTORS.platformAdmin);
    const future = Timestamp.fromMillis(Date.now() + 30 * 86_400_000);

    const newSlotPayload = {
      codeHash: sha256Hex('FG31_PILOT_INVITE:FG31-SLOT-0101-OVER'),
      claimProof: '',
      status: 'AVAILABLE',
      invitationVersion: 1,
      slotNumber: 100,
      cohortLabel: 'pilot-overcap',
      claimedByUid: '',
      claimedFamilyId: '',
      expiresAt: future,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    };

    // Parent cannot list or create
    await assertFails(getDocs(collection(parentA, 'pilotInvitations')));
    await assertFails(setDoc(doc(parentA, 'pilotInvitations', 'inv_parent_mint'), newSlotPayload));

    // Platform Admin / Web Console can list existing inventory, but CANNOT create slot #101 or any new slot
    const listSnap = await assertSucceeds(getDocs(collection(admin, 'pilotInvitations')));
    expect(listSnap.size).toBeGreaterThan(0);

    await assertFails(
      setDoc(doc(admin, 'pilotInvitations', 'inv_admin_mint_101'), newSlotPayload)
    );

    const adminBatch = writeBatch(admin);
    adminBatch.set(doc(admin, 'pilotInvitations', 'inv_web_console_101'), newSlotPayload);
    await assertFails(adminBatch.commit());
  });

  it('EMU-PILOT-001-DELETE: Deleting any pilotInvitation (CLAIMED, AVAILABLE, REVOKED, EXPIRED) is strictly denied for all clients including platformAdmin', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const admin = getDb(testEnv, ACTORS.platformAdmin);

    // Neither parent nor admin can delete a claimed slot (prevents erase-and-reuse)
    await assertFails(deleteDoc(doc(parentA, 'pilotInvitations', IDS.invClaimed1)));
    await assertFails(deleteDoc(doc(admin, 'pilotInvitations', IDS.invClaimed1)));

    // Neither parent nor admin can delete available or expired slots
    await assertFails(deleteDoc(doc(admin, 'pilotInvitations', IDS.invAvail1)));
    await assertFails(deleteDoc(doc(admin, 'pilotInvitations', IDS.invExpired1)));
  });

  it(
    'EMU-PILOT-002 & EMU-PILOT-004: Exactly 100 Console-seeded slots can each be claimed once by 100 distinct families; 101st claim and fabricated family are denied',
    async () => {
      // Clear baseline invitations and seed a clean 100-slot fixed inventory via Console-equivalent admin bypass
      await testEnv.clearFirestore();
      const now = Timestamp.now();
      const future90d = Timestamp.fromMillis(Date.now() + 90 * 86_400_000);
      const slots = Array.from({ length: 100 }, (_, idx) => deriveSlotInvite(idx + 1));

      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        const adminDb = ctx.firestore();
        await setDoc(doc(adminDb, 'platformAdmin', ACTORS.platformAdmin.uid), {
          active: true,
          role: 'SUPPORT_ADMIN',
          createdAt: now,
        });
        // Seed exactly 100 slot documents in one batch
        const seedBatch = writeBatch(adminDb);
        for (const s of slots) {
          seedBatch.set(doc(adminDb, 'pilotInvitations', s.docId), {
            codeHash: s.codeHash,
            claimProof: '',
            status: 'AVAILABLE',
            invitationVersion: 1,
            slotNumber: s.slotNumber,
            cohortLabel: 'pilot-fixed-100',
            claimedByUid: '',
            claimedFamilyId: '',
            expiresAt: future90d,
            createdAt: now,
            updatedAt: now,
          });
        }
        await seedBatch.commit();
      });

      // Verify exact inventory count = 100 via allowlisted Support Admin list
      const adminDb = getDb(testEnv, ACTORS.platformAdmin);
      const inventorySnap = await assertSucceeds(getDocs(collection(adminDb, 'pilotInvitations')));
      expect(inventorySnap.size).toBe(100);

      // Claim all 100 distinct slots (processed in chunks of 10 for fast deterministic execution)
      for (let start = 0; start < 100; start += 10) {
        const chunk = slots.slice(start, start + 10);
        await Promise.all(
          chunk.map((slot) => {
            const uid = `pilot_parent_${String(slot.slotNumber).padStart(3, '0')}`;
            const famId = `fam_pilot_${String(slot.slotNumber).padStart(3, '0')}`;
            const pDb = getDb(testEnv, {
              uid,
              email: `${uid}@example.test`,
              email_verified: true,
            });
            return assertSucceeds(
              buildAtomicSlotClaimBatch(pDb, {
                uid,
                familyId: famId,
                invDocId: slot.docId,
                invCodeHash: slot.codeHash,
              }).commit()
            );
          })
        );
      }

      // Confirm all 100 slots are now CLAIMED and zero AVAILABLE remain
      const afterSnap = await assertSucceeds(getDocs(collection(adminDb, 'pilotInvitations')));
      expect(afterSnap.size).toBe(100);
      const claimedCount = afterSnap.docs.filter((d) => d.data().status === 'CLAIMED').length;
      expect(claimedCount).toBe(100);

      // 101st family attempt (A): cannot mint slot 101 even as admin
      const slot101 = deriveSlotInvite(101);
      await assertFails(
        setDoc(doc(adminDb, 'pilotInvitations', slot101.docId), {
          codeHash: slot101.codeHash,
          claimProof: '',
          status: 'AVAILABLE',
          invitationVersion: 1,
          slotNumber: 100,
          cohortLabel: 'pilot-overcap',
          claimedByUid: '',
          claimedFamilyId: '',
          expiresAt: future90d,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // 101st family attempt (B): parent 101 cannot claim non-existent slot 101
      const parent101 = getDb(testEnv, {
        uid: 'pilot_parent_101',
        email: 'pilot_parent_101@example.test',
        email_verified: true,
      });
      await assertFails(
        buildAtomicSlotClaimBatch(parent101, {
          uid: 'pilot_parent_101',
          familyId: 'fam_pilot_101',
          invDocId: slot101.docId,
          invCodeHash: slot101.codeHash,
        }).commit()
      );

      // 101st family attempt (C): parent 101 cannot replay slot 100
      const slot100 = slots[99];
      await assertFails(
        buildAtomicSlotClaimBatch(parent101, {
          uid: 'pilot_parent_101',
          familyId: 'fam_pilot_101',
          invDocId: slot100.docId,
          invCodeHash: slot100.codeHash,
        }).commit()
      );

      // 101st family attempt (D): parent 101 cannot fabricate a family document without an invitation
      const fabBatch = writeBatch(parent101);
      fabBatch.set(doc(parent101, 'guardianFamilyIndex', 'pilot_parent_101'), {
        ownerUid: 'pilot_parent_101',
        familyId: 'fam_fabricated_101',
        bootstrapMode: 'PILOT_ENROLLMENT',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      fabBatch.set(
        doc(parent101, 'families', 'fam_fabricated_101'),
        makeFamilyDoc(
          'pilot_parent_101',
          'Fabricated Family 101',
          SECRETS.pinHashA,
          SECRETS.hmacA,
          Timestamp.now(),
          {
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
            consentTimestamp: serverTimestamp(),
          }
        )
      );
      fabBatch.set(doc(parent101, 'families', 'fam_fabricated_101', 'members', 'pilot_parent_101'), {
        familyId: 'fam_fabricated_101',
        ownerUid: 'pilot_parent_101',
        uid: 'pilot_parent_101',
        displayName: 'Fabricator',
        role: 'PRIMARY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: 'pilot_parent_101',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await assertFails(fabBatch.commit());
    },
    30_000
  );

  it('EMU-PILOT-003: Replay of an already-claimed invitation is denied even with exact codeHash proof', async () => {
    const p1 = getDb(testEnv, { uid: 'p3_first', email: 'p3_first@example.test', email_verified: true });
    const p2 = getDb(testEnv, { uid: 'p3_replay', email: 'p3_replay@example.test', email_verified: true });

    await assertSucceeds(
      buildAtomicSlotClaimBatch(p1, {
        uid: 'p3_first',
        familyId: 'fam_p3_first',
        invDocId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    await assertFails(
      buildAtomicSlotClaimBatch(p2, {
        uid: 'p3_replay',
        familyId: 'fam_p3_replay',
        invDocId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );
  });

  it('EMU-PILOT-005: Two genuinely overlapping concurrent transactions claiming the same invitation yield strictly one winner', async () => {
    const p1 = getDb(testEnv, { uid: 'p3_race_1', email: 'p3_race_1@example.test', email_verified: true });
    const p2 = getDb(testEnv, { uid: 'p3_race_2', email: 'p3_race_2@example.test', email_verified: true });

    const attempt = (db: ReturnType<typeof getDb>, uid: string, famId: string) =>
      runTransaction(db, async (tx) => {
        const invRef = doc(db, 'pilotInvitations', IDS.invAvail2);
        const snap = await tx.get(invRef);
        if (!snap.exists() || snap.data().status !== 'AVAILABLE') {
          throw new Error('ALREADY_CLAIMED');
        }
        tx.update(invRef, {
          status: 'CLAIMED',
          claimProof: SECRETS.invCode2Hash,
          claimedByUid: uid,
          claimedFamilyId: famId,
          claimedAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
        tx.set(doc(db, 'guardianFamilyIndex', uid), {
          ownerUid: uid,
          familyId: famId,
          bootstrapMode: 'PILOT_ENROLLMENT',
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
        tx.set(
          doc(db, 'families', famId),
          makeFamilyDoc(uid, `Race ${uid}`, SECRETS.pinHashA, SECRETS.hmacA, Timestamp.now(), {
            pilotInvitationId: IDS.invAvail2,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
            consentTimestamp: serverTimestamp(),
          })
        );
        tx.set(doc(db, 'families', famId, 'members', uid), {
          familyId: famId,
          ownerUid: uid,
          uid,
          displayName: uid,
          role: 'PRIMARY_GUARDIAN',
          status: 'ACTIVE',
          invitedBy: uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      });

    const results = await Promise.allSettled([
      attempt(p1, 'p3_race_1', 'fam_p3_race_1'),
      attempt(p2, 'p3_race_2', 'fam_p3_race_2'),
    ]);

    const wins = results.filter((r) => r.status === 'fulfilled');
    const losses = results.filter((r) => r.status === 'rejected');
    expect(wins.length).toBe(1);
    expect(losses.length).toBe(1);

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore();
      const inv = (await getDoc(doc(adminDb, 'pilotInvitations', IDS.invAvail2))).data();
      expect(inv?.status).toBe('CLAIMED');
      const winnerUid = inv?.claimedByUid;
      const loserUid = winnerUid === 'p3_race_1' ? 'p3_race_2' : 'p3_race_1';
      expect((await getDoc(doc(adminDb, 'guardianFamilyIndex', winnerUid))).exists()).toBe(true);
      expect((await getDoc(doc(adminDb, 'guardianFamilyIndex', loserUid))).exists()).toBe(false);
    });
  });

  it('EMU-PILOT-REVOKE-EXPIRE: Revoke & expire are admin-only and terminal; expired/revoked slots cannot be claimed or reopened', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const admin = getDb(testEnv, ACTORS.platformAdmin);
    const claimer = getDb(testEnv, { uid: 'p3_revoked_try', email: 'rev@example.test', email_verified: true });

    // Ordinary parent cannot revoke or expire an available invitation
    await assertFails(
      updateDoc(doc(parentA, 'pilotInvitations', IDS.invAvail1), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );

    // Admin revokes AVAILABLE -> REVOKED
    await assertSucceeds(
      updateDoc(doc(admin, 'pilotInvitations', IDS.invAvail1), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );

    // Admin CANNOT reopen REVOKED -> AVAILABLE (fixed-slot terminal policy)
    await assertFails(
      updateDoc(doc(admin, 'pilotInvitations', IDS.invAvail1), {
        status: 'AVAILABLE',
        updatedAt: serverTimestamp(),
      })
    );

    // Parent CANNOT claim a REVOKED invitation
    await assertFails(
      buildAtomicSlotClaimBatch(claimer, {
        uid: 'p3_revoked_try',
        familyId: 'fam_revoked_try',
        invDocId: IDS.invAvail1,
        invCodeHash: SECRETS.invCode1Hash,
      }).commit()
    );

    // Parent CANNOT claim a time-expired invitation even while status == 'AVAILABLE'
    await assertFails(
      buildAtomicSlotClaimBatch(claimer, {
        uid: 'p3_revoked_try',
        familyId: 'fam_expired_try',
        invDocId: IDS.invExpired1,
        invCodeHash: SECRETS.invExpiredHash,
      }).commit()
    );

    // Admin marks expired slot AVAILABLE -> EXPIRED (terminal)
    await assertSucceeds(
      updateDoc(doc(admin, 'pilotInvitations', IDS.invExpired1), {
        status: 'EXPIRED',
        updatedAt: serverTimestamp(),
      })
    );

    // Admin CANNOT modify an already-CLAIMED slot
    await assertFails(
      updateDoc(doc(admin, 'pilotInvitations', IDS.invClaimed1), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('EMU-PILOT-ATOMIC-LINKAGE: Family creation without matching atomic invitation claim is denied; mismatched familyId linkage is denied; grandfathered & admin paths preserved', async () => {
    const parentNoInv = getDb(testEnv, { uid: 'p3_no_inv', email: 'noinv@example.test', email_verified: true });

    // 1. Family doc references AVAILABLE invite WITHOUT claiming it in same batch -> DENIED
    const uncoupledBatch = writeBatch(parentNoInv);
    uncoupledBatch.set(doc(parentNoInv, 'guardianFamilyIndex', 'p3_no_inv'), {
      ownerUid: 'p3_no_inv',
      familyId: 'fam_uncoupled',
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    uncoupledBatch.set(
      doc(parentNoInv, 'families', 'fam_uncoupled'),
      makeFamilyDoc('p3_no_inv', 'Uncoupled Family', SECRETS.pinHashA, SECRETS.hmacA, Timestamp.now(), {
        pilotInvitationId: IDS.invAvail1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    uncoupledBatch.set(doc(parentNoInv, 'families', 'fam_uncoupled', 'members', 'p3_no_inv'), {
      familyId: 'fam_uncoupled',
      ownerUid: 'p3_no_inv',
      uid: 'p3_no_inv',
      displayName: 'Uncoupled',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: 'p3_no_inv',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(uncoupledBatch.commit());

    // 2. Invitation claims claimedFamilyId = fam_X while family created is fam_Y -> DENIED
    const mismatchBatch = writeBatch(parentNoInv);
    mismatchBatch.update(doc(parentNoInv, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: 'p3_no_inv',
      claimedFamilyId: 'fam_mismatch_X',
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    mismatchBatch.set(doc(parentNoInv, 'guardianFamilyIndex', 'p3_no_inv'), {
      ownerUid: 'p3_no_inv',
      familyId: 'fam_mismatch_Y',
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    mismatchBatch.set(
      doc(parentNoInv, 'families', 'fam_mismatch_Y'),
      makeFamilyDoc('p3_no_inv', 'Mismatch Family', SECRETS.pinHashA, SECRETS.hmacA, Timestamp.now(), {
        pilotInvitationId: IDS.invAvail1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
        consentTimestamp: serverTimestamp(),
      })
    );
    mismatchBatch.set(doc(parentNoInv, 'families', 'fam_mismatch_Y', 'members', 'p3_no_inv'), {
      familyId: 'fam_mismatch_Y',
      ownerUid: 'p3_no_inv',
      uid: 'p3_no_inv',
      displayName: 'Mismatch',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: 'p3_no_inv',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(mismatchBatch.commit());

    // 3. Documented grandfathered v3.0 family continues reading/updating without claiming a pilot slot
    const parentA = getDb(testEnv, ACTORS.parentA);
    await assertSucceeds(getDoc(doc(parentA, 'families', IDS.famA)));
    await assertSucceeds(
      updateDoc(doc(parentA, 'families', IDS.famA), {
        familyName: 'Alpha Family Updated',
        updatedAt: serverTimestamp(),
      })
    );

    // 4. Documented admin bootstrap path still works without consuming a pilot slot
    const admin = getDb(testEnv, ACTORS.platformAdmin);
    const adminBootBatch = writeBatch(admin);
    adminBootBatch.set(doc(admin, 'guardianFamilyIndex', ACTORS.platformAdmin.uid), {
      ownerUid: ACTORS.platformAdmin.uid,
      familyId: 'fam_admin_bootstrap',
      bootstrapMode: 'ADMIN_BOOTSTRAP',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    adminBootBatch.set(
      doc(admin, 'families', 'fam_admin_bootstrap'),
      makeFamilyDoc(
        ACTORS.platformAdmin.uid,
        'Admin Bootstrap Family',
        SECRETS.pinHashA,
        SECRETS.hmacA,
        Timestamp.now(),
        {
          workspaceType: 'INTERNAL_TEST',
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
          consentTimestamp: serverTimestamp(),
        }
      )
    );
    adminBootBatch.set(
      doc(admin, 'families', 'fam_admin_bootstrap', 'members', ACTORS.platformAdmin.uid),
      {
        familyId: 'fam_admin_bootstrap',
        ownerUid: ACTORS.platformAdmin.uid,
        uid: ACTORS.platformAdmin.uid,
        displayName: 'Support Admin',
        role: 'PRIMARY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: ACTORS.platformAdmin.uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      }
    );
    await assertSucceeds(adminBootBatch.commit());
  });
});
