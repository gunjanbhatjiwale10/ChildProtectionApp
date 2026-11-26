import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collection,
  collectionGroup,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  ACTORS,
  createRulesTestEnv,
  getDb,
  IDS,
  makeChildDoc,
  makeDeviceDoc,
  makeFamilyDoc,
  SECRETS,
  seedBaselineFixtures,
  sha256Hex,
} from './setup';

let testEnv: RulesTestEnvironment;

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

describe('Phase 1 — Baseline Enforced Firestore Rules Invariants (Real Emulator)', () => {
  it('EMU-AUTH-001: Unauthenticated user is denied reads on family, children, invitations, and feedback', async () => {
    const unauth = getDb(testEnv);
    await assertFails(getDoc(doc(unauth, 'families', IDS.famA)));
    await assertFails(getDoc(doc(unauth, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertFails(getDoc(doc(unauth, 'pilotInvitations', IDS.invAvail1)));
    await assertFails(getDoc(doc(unauth, 'families', IDS.famA, 'feedback', IDS.feedbackA1)));
  });

  it('EMU-AUTH-002: Unverified parent cannot create a family or claim a pilot invitation', async () => {
    const unverified = getDb(testEnv, ACTORS.unverifiedParent);
    const batch = writeBatch(unverified);
    batch.set(
      doc(unverified, 'families', 'fam_unverified'),
      makeFamilyDoc(
        ACTORS.unverifiedParent.uid,
        'Unverified Family',
        SECRETS.pinHashA,
        SECRETS.hmacA,
        Timestamp.now(),
        {
          pilotInvitationId: IDS.invAvail1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
          consentTimestamp: serverTimestamp(),
        }
      )
    );
    batch.update(doc(unverified, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: ACTORS.unverifiedParent.uid,
      claimedFamilyId: 'fam_unverified',
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(batch.commit());
  });

  it('EMU-TENANT-001: Family A parent can read own family but is denied reading Family B', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const ownSnap = await assertSucceeds(getDoc(doc(parentA, 'families', IDS.famA)));
    expect(ownSnap.exists()).toBe(true);
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB)));
  });

  it('EMU-TENANT-002: Family A parent is denied reading Family B children, members, feedback, and diagnostics', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'children', IDS.childB1)));
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'members', ACTORS.parentB.uid)));
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'feedback', IDS.feedbackB1)));
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'diagnosticReports', IDS.diagB1)));
    await assertFails(
      getDocs(
        query(
          collection(parentA, 'families', IDS.famB, 'children'),
          where('ownerUid', '==', ACTORS.parentB.uid)
        )
      )
    );
  });

  it('EMU-OWNER-001: Parent cannot mutate immutable family ownerUid', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    await assertFails(
      updateDoc(doc(parentA, 'families', IDS.famA), {
        ownerUid: ACTORS.parentB.uid,
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('EMU-CHILD-003 & Child isolation: Active Child reads own child only; denied sibling, family root, members, feedback, diagnostics', async () => {
    const childA = getDb(testEnv, ACTORS.activeChildA);
    const ownChild = await assertSucceeds(
      getDoc(doc(childA, 'families', IDS.famA, 'children', IDS.childA1))
    );
    expect(ownChild.exists()).toBe(true);

    // Denied sibling child, family root, members, feedback, diagnostics, and list queries
    await assertFails(getDoc(doc(childA, 'families', IDS.famA, 'children', IDS.childA2)));
    await assertFails(getDoc(doc(childA, 'families', IDS.famA)));
    await assertFails(getDoc(doc(childA, 'families', IDS.famA, 'members', ACTORS.parentA.uid)));
    await assertFails(getDoc(doc(childA, 'families', IDS.famA, 'feedback', IDS.feedbackA1)));
    await assertFails(getDoc(doc(childA, 'families', IDS.famA, 'diagnosticReports', IDS.diagA1)));
    await assertFails(getDocs(collection(childA, 'families', IDS.famA, 'children')));
  });

  it('EMU-DEVICE-001: Revoked Child device is denied child policy read and device heartbeat update', async () => {
    const revokedChild = getDb(testEnv, ACTORS.revokedChildA);
    await assertFails(getDoc(doc(revokedChild, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertFails(
      updateDoc(doc(revokedChild, 'families', IDS.famA, 'devices', IDS.devARevoked), {
        batteryPercent: 50,
        lastSeenAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('Policy immutability: Parent cannot update an existing policy revision document', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    await assertFails(
      updateDoc(doc(parentA, 'families', IDS.famA, 'policies', IDS.policyA1), {
        dailyTotalLimitMinutes: 300,
      })
    );
  });

  it('EMU-AUDIT-001: Client cannot modify existing append-only audit log entry; Child cannot delete audit log', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const childA = getDb(testEnv, ACTORS.activeChildA);
    await assertFails(
      updateDoc(doc(parentA, 'families', IDS.famA, 'auditLogs', IDS.auditA1), {
        details: 'Tampered audit log',
      })
    );
    await assertFails(deleteDoc(doc(childA, 'families', IDS.famA, 'auditLogs', IDS.auditA1)));
  });

  it('EMU-CHILD-001: Verified Parent A can create a child in own family but not in Family B', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const now = Timestamp.now();
    await assertSucceeds(
      setDoc(doc(parentA, 'families', IDS.famA, 'children', 'child_a3'), {
        ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Rohan', '16_PLUS', SECRETS.pinHashA, now),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(parentA, 'families', IDS.famB, 'children', 'child_hijack'), {
        ...makeChildDoc(IDS.famB, ACTORS.parentA.uid, 'Hijack', '9_TO_12', SECRETS.pinHashA, now),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('EMU-PILOT-001 (Parent), EMU-PILOT-002 & EMU-PILOT-003: Ordinary parent cannot create/list invitations; single-use claim succeeds once and replay is denied', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const future = Timestamp.fromMillis(Date.now() + 86_400_000);

    // Ordinary parent cannot create or list pilotInvitations
    await assertFails(getDocs(collection(parentA, 'pilotInvitations')));
    await assertFails(
      setDoc(doc(parentA, 'pilotInvitations', 'inv_forged_parent'), {
        codeHash: sha256Hex('forged'),
        claimProof: '',
        status: 'AVAILABLE',
        invitationVersion: 1,
        claimedByUid: '',
        claimedFamilyId: '',
        expiresAt: future,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Valid atomic single-use claim succeeds once (Phase 2: includes guardianFamilyIndex + PRIMARY_GUARDIAN member)
    const claimer = getDb(testEnv, {
      uid: 'pilot_new_parent_1',
      email: 'pilot1@example.test',
      email_verified: true,
    });
    const batch = writeBatch(claimer);
    batch.update(doc(claimer, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: 'pilot_new_parent_1',
      claimedFamilyId: 'fam_pilot_01',
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(claimer, 'guardianFamilyIndex', 'pilot_new_parent_1'), {
      ownerUid: 'pilot_new_parent_1',
      familyId: 'fam_pilot_01',
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(
      doc(claimer, 'families', 'fam_pilot_01'),
      makeFamilyDoc(
        'pilot_new_parent_1',
        'Pilot One Family',
        SECRETS.pinHashA,
        SECRETS.hmacA,
        Timestamp.now(),
        {
          pilotInvitationId: IDS.invAvail1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
          consentTimestamp: serverTimestamp(),
        }
      )
    );
    batch.set(doc(claimer, 'families', 'fam_pilot_01', 'members', 'pilot_new_parent_1'), {
      familyId: 'fam_pilot_01',
      ownerUid: 'pilot_new_parent_1',
      uid: 'pilot_new_parent_1',
      displayName: 'Pilot One',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: 'pilot_new_parent_1',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(batch.commit());

    // Replay of same invitation by another parent is denied
    const replayer = getDb(testEnv, {
      uid: 'pilot_replay_parent',
      email: 'replay@example.test',
      email_verified: true,
    });
    const replayBatch = writeBatch(replayer);
    replayBatch.update(doc(replayer, 'pilotInvitations', IDS.invAvail1), {
      status: 'CLAIMED',
      claimProof: SECRETS.invCode1Hash,
      claimedByUid: 'pilot_replay_parent',
      claimedFamilyId: 'fam_replay_01',
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    replayBatch.set(doc(replayer, 'guardianFamilyIndex', 'pilot_replay_parent'), {
      ownerUid: 'pilot_replay_parent',
      familyId: 'fam_replay_01',
      bootstrapMode: 'PILOT_ENROLLMENT',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    replayBatch.set(
      doc(replayer, 'families', 'fam_replay_01'),
      makeFamilyDoc(
        'pilot_replay_parent',
        'Replay Family',
        SECRETS.pinHashA,
        SECRETS.hmacA,
        Timestamp.now(),
        {
          pilotInvitationId: IDS.invAvail1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
          consentTimestamp: serverTimestamp(),
        }
      )
    );
    replayBatch.set(doc(replayer, 'families', 'fam_replay_01', 'members', 'pilot_replay_parent'), {
      familyId: 'fam_replay_01',
      ownerUid: 'pilot_replay_parent',
      uid: 'pilot_replay_parent',
      displayName: 'Replayer',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: 'pilot_replay_parent',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(replayBatch.commit());
  });

  it('EMU-PILOT-005: Two genuinely overlapping concurrent transactions claiming the same invitation yield exactly one winner', async () => {
    const p1 = getDb(testEnv, { uid: 'race_parent_1', email: 'r1@example.test', email_verified: true });
    const p2 = getDb(testEnv, { uid: 'race_parent_2', email: 'r2@example.test', email_verified: true });

    const attemptClaim = (db: typeof p1, uid: string, famId: string) =>
      runTransaction(db, async (tx) => {
        const invRef = doc(db, 'pilotInvitations', IDS.invAvail2);
        const snap = await tx.get(invRef);
        if (!snap.exists() || snap.data().status !== 'AVAILABLE') {
          throw new Error('NOT_AVAILABLE');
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
          makeFamilyDoc(uid, `Family ${uid}`, SECRETS.pinHashA, SECRETS.hmacA, Timestamp.now(), {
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
          displayName: `Guardian ${uid}`,
          role: 'PRIMARY_GUARDIAN',
          status: 'ACTIVE',
          invitedBy: uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      });

    const results = await Promise.allSettled([
      attemptClaim(p1, 'race_parent_1', 'fam_race_1'),
      attemptClaim(p2, 'race_parent_2', 'fam_race_2'),
    ]);
    const succeeded = results.filter((r) => r.status === 'fulfilled');
    const rejected = results.filter((r) => r.status === 'rejected');
    expect(succeeded).toHaveLength(1);
    expect(rejected).toHaveLength(1);
  });

  it('EMU-PAIR-001, 002, 003, 005: Valid QR claim succeeds atomically; wrong secret, expired, cancelled, replayed, and tampered claims are denied', async () => {
    const newChild = getDb(testEnv, {
      uid: 'fresh_child_anon_uid',
      firebase: { sign_in_provider: 'anonymous' },
    });
    const now = Timestamp.now();

    const buildClaimBatch = (
      db: typeof newChild,
      uid: string,
      sessionId: string,
      deviceId: string,
      claimProof: string,
      overrideChildId: string = IDS.childA1
    ) => {
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', IDS.famA, 'pairingSessions', sessionId), {
        status: 'CLAIMED',
        claimProof,
        claimedByDeviceUid: uid,
        claimedDeviceId: deviceId,
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', IDS.famA, 'deviceAuth', uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: overrideChildId,
        deviceId,
        deviceAuthUid: uid,
        pairingSessionId: sessionId,
        status: 'ACTIVE',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', IDS.famA, 'devices', deviceId), {
        ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, overrideChildId, uid, 'ACTIVE', now),
        lastSeenAt: serverTimestamp(),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      return batch;
    };

    // EMU-PAIR-002: Wrong secret denied
    await assertFails(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessOpenA1, 'dev_wrong', SECRETS.wrongSecretHash).commit()
    );
    // EMU-PAIR-003: Expired & cancelled & already-claimed sessions denied
    await assertFails(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessExpiredA1, 'dev_exp', SECRETS.pairSecretHash).commit()
    );
    await assertFails(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessCancelledA1, 'dev_can', SECRETS.pairSecretHash).commit()
    );
    await assertFails(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessClaimedA1, 'dev_rep', SECRETS.pairSecretHash).commit()
    );
    // EMU-PAIR-005: Mismatched childId denied
    await assertFails(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessOpenA1, 'dev_tamper', SECRETS.pairSecretHash, IDS.childA2).commit()
    );

    // EMU-PAIR-001: Valid QR claim succeeds atomically
    await assertSucceeds(
      buildClaimBatch(newChild, 'fresh_child_anon_uid', IDS.sessOpenA1, 'dev_fresh_1', SECRETS.pairSecretHash).commit()
    );

    // EMU-PAIR-003: Replay after claim denied
    const secondChild = getDb(testEnv, ACTORS.concurrentChildA);
    await assertFails(
      buildClaimBatch(secondChild, ACTORS.concurrentChildA.uid, IDS.sessOpenA1, 'dev_fresh_2', SECRETS.pairSecretHash).commit()
    );
  });

  it('EMU-PAIR-004: Two overlapping concurrent QR claims against the same OPEN session produce exactly one winner', async () => {
    const c1 = getDb(testEnv, { uid: 'race_child_1', firebase: { sign_in_provider: 'anonymous' } });
    const c2 = getDb(testEnv, { uid: 'race_child_2', firebase: { sign_in_provider: 'anonymous' } });
    const now = Timestamp.now();

    const attemptPair = (db: typeof c1, uid: string, deviceId: string) => {
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
        status: 'CLAIMED',
        claimProof: SECRETS.pairSecretHash,
        claimedByDeviceUid: uid,
        claimedDeviceId: deviceId,
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', IDS.famA, 'deviceAuth', uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        deviceId,
        deviceAuthUid: uid,
        pairingSessionId: IDS.sessOpenA1,
        status: 'ACTIVE',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', IDS.famA, 'devices', deviceId), {
        ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, uid, 'ACTIVE', now),
        lastSeenAt: serverTimestamp(),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      return batch.commit();
    };

    const results = await Promise.allSettled([
      attemptPair(c1, 'race_child_1', 'dev_race_1'),
      attemptPair(c2, 'race_child_2', 'dev_race_2'),
    ]);
    const succeeded = results.filter((r) => r.status === 'fulfilled');
    const rejected = results.filter((r) => r.status === 'rejected');
    expect(succeeded).toHaveLength(1);
    expect(rejected).toHaveLength(1);
  });

  it('EMU-FEEDBACK-001, 002, 003 & EMU-DIAG-003: Feedback & diagnostics ownership enforced; parent cannot self-triage', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);

    // EMU-FEEDBACK-001: Parent submits own feedback
    await assertSucceeds(
      setDoc(doc(parentA, 'families', IDS.famA, 'feedback', 'fb_alpha_02'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: ACTORS.parentA.uid,
        category: 'FEATURE_REQUEST',
        description: 'Would love weekly summary export in PDF format.',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'ANDROID_PARENT',
        osVersion: 'Android 14',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // EMU-FEEDBACK-002 & EMU-DIAG-003: Cross-family feedback and diagnostics denied
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'feedback', IDS.feedbackB1)));
    await assertFails(getDoc(doc(parentA, 'families', IDS.famB, 'diagnosticReports', IDS.diagB1)));

    // EMU-FEEDBACK-003: Parent cannot update triage status or triageNote
    await assertFails(
      updateDoc(doc(parentA, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
        status: 'RESOLVED',
        triageNote: 'Self-resolved attempt',
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('EMU-ADMIN-001, 002, 003: Allowlisted active platformAdmin can triage via collectionGroup; non-admin, self-assign, and inactive admin are denied', async () => {
    const parentA = getDb(testEnv, ACTORS.parentA);
    const admin = getDb(testEnv, ACTORS.platformAdmin);
    const inactiveAdmin = getDb(testEnv, ACTORS.inactiveAdmin);

    // EMU-ADMIN-001: Non-admin denied collectionGroup feedback & diagnostics
    await assertFails(getDocs(collectionGroup(parentA, 'feedback')));
    await assertFails(getDocs(collectionGroup(parentA, 'diagnosticReports')));

    // EMU-ADMIN-002: Self-assign platformAdmin denied
    await assertFails(
      setDoc(doc(parentA, 'platformAdmin', ACTORS.parentA.uid), {
        active: true,
        role: 'SUPPORT_ADMIN',
      })
    );

    // EMU-ADMIN-003: Inactive allowlisted admin denied triage and collectionGroup read
    await assertFails(getDocs(collectionGroup(inactiveAdmin, 'feedback')));
    await assertFails(
      updateDoc(doc(inactiveAdmin, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
        status: 'UNDER_REVIEW',
        updatedAt: serverTimestamp(),
      })
    );

    // Active allowlisted admin (provisioned via platformAdmin/{uid}, NOT hardcoded email) succeeds
    const allFeedback = await assertSucceeds(getDocs(collectionGroup(admin, 'feedback')));
    expect(allFeedback.size).toBe(2);
    await assertSucceeds(
      updateDoc(doc(admin, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
        status: 'UNDER_REVIEW',
        triageNote: 'Investigating Pixel bedtime timing.',
        updatedAt: serverTimestamp(),
      })
    );
  });
});

describe('Phase 1 — Baseline Rule Defect Probes (Verified Gaps Scheduled for Phases 2–9)', () => {
  it('BASELINE-DEFECT-P3 (EMU-PILOT-001-ADMIN): Current rules still permit client-SDK platformAdmin to mint & delete pilotInvitations (to be locked in Phase 3)', async () => {
    const admin = getDb(testEnv, ACTORS.platformAdmin);
    const future = Timestamp.fromMillis(Date.now() + 86_400_000);
    // Target security posture (Phase 3): client-SDK create MUST be denied.
    // On unchanged baseline rules this FAILS assertFails because allow create: if isPlatformAdmin() is still present.
    await assertFails(
      setDoc(doc(admin, 'pilotInvitations', 'inv_slot_101_unbounded'), {
        codeHash: sha256Hex('FG31_PILOT_INVITE:FG31-OVER-CAP-0101'),
        claimProof: '',
        status: 'AVAILABLE',
        invitationVersion: 1,
        claimedByUid: '',
        claimedFamilyId: '',
        expiresAt: future,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('BASELINE-DEFECT-P4 (EMU-PIN-002): Bound Child can currently read guardianPinHash from children/{childId} (to be isolated in Phase 4)', async () => {
    const childA = getDb(testEnv, ACTORS.activeChildA);
    const snap = await assertSucceeds(
      getDoc(doc(childA, 'families', IDS.famA, 'children', IDS.childA1))
    );
    // Target security posture (Phase 4): guardianPinHash MUST be absent from Child-readable document.
    expect(snap.data()?.guardianPinHash).toBeUndefined();
  });

  it('BASELINE-DEFECT-P6 (EMU-PAIR-NUMERIC): Current rules still accept 6-digit numericCodeHash cloud claim (to be disabled in Phase 6)', async () => {
    const numericChild = getDb(testEnv, {
      uid: 'numeric_probe_child_uid',
      firebase: { sign_in_provider: 'anonymous' },
    });
    const now = Timestamp.now();
    const batch = writeBatch(numericChild);
    batch.update(doc(numericChild, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
      status: 'CLAIMED',
      claimProof: SECRETS.pairNumericHash,
      claimedByDeviceUid: 'numeric_probe_child_uid',
      claimedDeviceId: 'dev_numeric_probe',
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(numericChild, 'families', IDS.famA, 'deviceAuth', 'numeric_probe_child_uid'), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      childId: IDS.childA1,
      deviceId: 'dev_numeric_probe',
      deviceAuthUid: 'numeric_probe_child_uid',
      pairingSessionId: IDS.sessOpenA1,
      status: 'ACTIVE',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(numericChild, 'families', IDS.famA, 'devices', 'dev_numeric_probe'), {
      ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, 'numeric_probe_child_uid', 'ACTIVE', now),
      lastSeenAt: serverTimestamp(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    // Target security posture (Phase 6): 6-digit numeric cloud claim MUST be denied.
    await assertFails(batch.commit());
  });

  it('BASELINE-DEFECT-P9 (EMU-ADMIN-BYPASS): Current rules still allow hardcoded owner email without platformAdmin/{uid} doc (to be removed in Phase 9)', async () => {
    const probe = getDb(testEnv, ACTORS.hardcodedEmailProbe);
    // Target security posture (Phase 9): non-allowlisted UID MUST be denied collectionGroup reads even if email matches.
    await assertFails(getDocs(collectionGroup(probe, 'feedback')));
  });
});
