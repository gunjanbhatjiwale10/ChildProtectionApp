import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  doc,
  getDoc,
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
  makeDeviceDoc,
  seedBaselineFixtures,
  sha256Hex,
} from './setup';

describe('FamilyGuard v3.1 Phase 6 — Secure QR Pairing, Abuse Controls & Revocation Defense', () => {
  let testEnv: RulesTestEnvironment;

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

  // ---------------------------------------------------------------------------
  // EMU-PAIR-P6-001: Hardened Pairing Session Creation Rules
  // ---------------------------------------------------------------------------
  describe('EMU-PAIR-P6-001: Pairing session creation rejects numericCodeHash, weak protocol, >20m TTL, and missing/archived child', () => {
    it('ALLOWS verified owner to create a 15-min 256-bit FGCHILD31 session without numericCodeHash for an active child', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const future15m = Timestamp.fromMillis(Date.now() + 15 * 60_000);
      const freshHash = sha256Hex('FG30_PAIR:sess_p6_ok:' + 'b'.repeat(64));

      await assertSucceeds(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_ok'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          childName: 'Aarav',
          claimCodeHash: freshHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD31',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future15m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });

    it('DENIES creating a session with non-empty numericCodeHash, FGCHILD21 protocol, excessive TTL, or non-existent/archived child', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const future15m = Timestamp.fromMillis(Date.now() + 15 * 60_000);
      const future60m = Timestamp.fromMillis(Date.now() + 60 * 60_000);
      const freshHash = sha256Hex('FG30_PAIR:sess_p6_bad:' + 'c'.repeat(64));

      // 1. Non-empty numericCodeHash denied
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_num'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          childName: 'Aarav',
          claimCodeHash: freshHash,
          numericCodeHash: SECRETS.pairNumericHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD31',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future15m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // 2. Legacy weak FGCHILD21 protocol denied
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_v21'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          childName: 'Aarav',
          claimCodeHash: freshHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD21',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future15m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // 3. TTL > 20 minutes denied
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_long_ttl'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          childName: 'Aarav',
          claimCodeHash: freshHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD31',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future60m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // 4. Non-existent childId denied
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_no_child'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: 'child_does_not_exist',
          childName: 'Ghost',
          claimCodeHash: freshHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD31',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future15m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // 5. Archived childId denied
      await assertSucceeds(
        updateDoc(doc(parentADb, 'families', IDS.famA, 'children', IDS.childA2), {
          status: 'ARCHIVED',
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', 'sess_p6_archived'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA2,
          childName: 'Diya',
          claimCodeHash: freshHash,
          claimProof: '',
          status: 'OPEN',
          pairingProtocol: 'FGCHILD31',
          createdByUid: ACTORS.parentA.uid,
          claimedByDeviceUid: '',
          claimedDeviceId: '',
          expiresAt: future15m,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PAIR-P6-002: Numeric Cloud Claim Strictly Denied Even on Legacy Docs
  // ---------------------------------------------------------------------------
  describe('EMU-PAIR-P6-002: 6-digit numericCodeHash claim strictly denied on cloud pairingSessions', () => {
    it('DENIES claiming an OPEN session using numericCodeHash while ALLOWING 256-bit claimCodeHash', async () => {
      const childAnon = getDb(testEnv, {
        uid: 'p6_child_uid_1',
        firebase: { sign_in_provider: 'anonymous' },
      });
      const now = Timestamp.now();

      const buildClaim = (claimProof: string, deviceId: string) => {
        const batch = writeBatch(childAnon);
        batch.update(doc(childAnon, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
          status: 'CLAIMED',
          claimProof,
          claimedByDeviceUid: 'p6_child_uid_1',
          claimedDeviceId: deviceId,
          claimedAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
        batch.set(doc(childAnon, 'families', IDS.famA, 'deviceAuth', 'p6_child_uid_1'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          deviceId,
          deviceAuthUid: 'p6_child_uid_1',
          pairingSessionId: IDS.sessOpenA1,
          status: 'ACTIVE',
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
        batch.set(doc(childAnon, 'families', IDS.famA, 'devices', deviceId), {
          ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, 'p6_child_uid_1', 'ACTIVE', now),
          lastSeenAt: serverTimestamp(),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
        return batch.commit();
      };

      // Even though sessOpenA1 fixture carries legacy numericCodeHash, claim MUST FAIL
      await assertFails(buildClaim(SECRETS.pairNumericHash, 'dev_p6_numeric'));

      // 256-bit high-entropy claimCodeHash MUST SUCCEED atomically
      await assertSucceeds(buildClaim(SECRETS.pairSecretHash, 'dev_p6_256bit'));

      // Bound child immediately reads own child profile, denied sibling, family root, and guardianSecurity
      const ownChild = await assertSucceeds(
        getDoc(doc(childAnon, 'families', IDS.famA, 'children', IDS.childA1))
      );
      expect(ownChild.exists()).toBe(true);
      await assertFails(getDoc(doc(childAnon, 'families', IDS.famA, 'children', IDS.childA2)));
      await assertFails(getDoc(doc(childAnon, 'families', IDS.famA)));
      await assertFails(getDoc(doc(childAnon, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid)));
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PAIR-P6-003: Atomic 3-Way Binding Integrity & Anti-Hijack Defenses
  // ---------------------------------------------------------------------------
  describe('EMU-PAIR-P6-003: Partial claims, deviceId mismatch, and existing/revoked binding reuse are denied', () => {
    it('DENIES partial claim missing devices doc, missing deviceAuth doc, or reusing revoked/existing deviceAuth or deviceId', async () => {
      const now = Timestamp.now();

      // 1. Partial batch: pairingSession + deviceAuth WITHOUT devices/{id} -> DENIED
      const partial1 = getDb(testEnv, {
        uid: 'p6_partial_uid_1',
        firebase: { sign_in_provider: 'anonymous' },
      });
      const b1 = writeBatch(partial1);
      b1.update(doc(partial1, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
        status: 'CLAIMED',
        claimProof: SECRETS.pairSecretHash,
        claimedByDeviceUid: 'p6_partial_uid_1',
        claimedDeviceId: 'dev_partial_missing',
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      b1.set(doc(partial1, 'families', IDS.famA, 'deviceAuth', 'p6_partial_uid_1'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        deviceId: 'dev_partial_missing',
        deviceAuthUid: 'p6_partial_uid_1',
        pairingSessionId: IDS.sessOpenA1,
        status: 'ACTIVE',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await assertFails(b1.commit());

      // 2. Existing/revoked Child UID attempting to claim a fresh OPEN session without new deviceAuth -> DENIED
      const revokedChild = getDb(testEnv, ACTORS.revokedChildA);
      const b2 = writeBatch(revokedChild);
      b2.update(doc(revokedChild, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
        status: 'CLAIMED',
        claimProof: SECRETS.pairSecretHash,
        claimedByDeviceUid: ACTORS.revokedChildA.uid,
        claimedDeviceId: 'dev_hijack_revoked',
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      b2.set(doc(revokedChild, 'families', IDS.famA, 'devices', 'dev_hijack_revoked'), {
        ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, ACTORS.revokedChildA.uid, 'ACTIVE', now),
        lastSeenAt: serverTimestamp(),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await assertFails(b2.commit());

      // 3. Fresh anonymous UID attempting to overwrite an already-existing devices/{devA1} -> DENIED
      const collider = getDb(testEnv, {
        uid: 'p6_collider_uid',
        firebase: { sign_in_provider: 'anonymous' },
      });
      const b3 = writeBatch(collider);
      b3.update(doc(collider, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1), {
        status: 'CLAIMED',
        claimProof: SECRETS.pairSecretHash,
        claimedByDeviceUid: 'p6_collider_uid',
        claimedDeviceId: IDS.devA1,
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      b3.set(doc(collider, 'families', IDS.famA, 'deviceAuth', 'p6_collider_uid'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        deviceId: IDS.devA1,
        deviceAuthUid: 'p6_collider_uid',
        pairingSessionId: IDS.sessOpenA1,
        status: 'ACTIVE',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      b3.set(doc(collider, 'families', IDS.famA, 'devices', IDS.devA1), {
        ...makeDeviceDoc(IDS.famA, ACTORS.parentA.uid, IDS.childA1, 'p6_collider_uid', 'ACTIVE', now),
        lastSeenAt: serverTimestamp(),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await assertFails(b3.commit());
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PAIR-P6-004: 3-Way Overlapping Concurrency Race on Single OPEN Session
  // ---------------------------------------------------------------------------
  describe('EMU-PAIR-P6-004: Three overlapping concurrent QR claims yield strictly one winner', () => {
    it('commits strictly 1 of 3 simultaneous anonymous Child claims with consistent 3-way binding', async () => {
      const now = Timestamp.now();
      const racers = [
        { uid: 'p6_racer_1', devId: 'dev_p6_racer_1' },
        { uid: 'p6_racer_2', devId: 'dev_p6_racer_2' },
        { uid: 'p6_racer_3', devId: 'dev_p6_racer_3' },
      ];

      const attempt = (uid: string, deviceId: string) => {
        const db = getDb(testEnv, { uid, firebase: { sign_in_provider: 'anonymous' } });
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
        return batch.commit().then(() => ({ uid, deviceId }));
      };

      const settled = await Promise.allSettled(racers.map((r) => attempt(r.uid, r.devId)));
      const winners = settled.filter(
        (r): r is PromiseFulfilledResult<{ uid: string; deviceId: string }> => r.status === 'fulfilled'
      );
      const losers = settled.filter((r) => r.status === 'rejected');

      expect(winners).toHaveLength(1);
      expect(losers).toHaveLength(2);

      // Verify consistent 3-way state for the single winner
      const winner = winners[0].value;
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const sessionSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', IDS.famA, 'pairingSessions', IDS.sessOpenA1))
      );
      expect(sessionSnap.data()?.status).toBe('CLAIMED');
      expect(sessionSnap.data()?.claimedByDeviceUid).toBe(winner.uid);
      expect(sessionSnap.data()?.claimedDeviceId).toBe(winner.deviceId);
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PAIR-P6-005: Synchronous Revocation Immediately Cuts Off Cloud Access
  // ---------------------------------------------------------------------------
  describe('EMU-PAIR-P6-005: Synchronous parent revocation immediately denies Child reads and writes', () => {
    it('allows active Child before revocation and immediately DENIES all Child reads/writes after parent revokes device', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const childADb = getDb(testEnv, ACTORS.activeChildA);

      // Before revocation: active Child reads own child doc and writes heartbeat
      await assertSucceeds(getDoc(doc(childADb, 'families', IDS.famA, 'children', IDS.childA1)));
      await assertSucceeds(
        updateDoc(doc(childADb, 'families', IDS.famA, 'devices', IDS.devA1), {
          batteryPercent: 77,
          lastSeenAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // Parent revokes device + deviceAuth atomically
      const revokeBatch = writeBatch(parentADb);
      revokeBatch.update(doc(parentADb, 'families', IDS.famA, 'devices', IDS.devA1), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      revokeBatch.update(doc(parentADb, 'families', IDS.famA, 'deviceAuth', ACTORS.activeChildA.uid), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      });
      await assertSucceeds(revokeBatch.commit());

      // Immediately after revocation: Child is DENIED child read, heartbeat update, telemetry write, and syncCursor write
      await assertFails(getDoc(doc(childADb, 'families', IDS.famA, 'children', IDS.childA1)));
      await assertFails(
        updateDoc(doc(childADb, 'families', IDS.famA, 'devices', IDS.devA1), {
          batteryPercent: 76,
          lastSeenAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(
        setDoc(doc(childADb, 'families', IDS.famA, 'telemetry', 'tel_after_revoke'), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          deviceId: IDS.devA1,
          dateKey: '2026-11-26',
          todayUsedMinutes: 15,
          dnsBlockedCount: 2,
          enforcedPolicyVersion: 1,
          topApps: [],
          createdAt: serverTimestamp(),
        })
      );
      await assertFails(
        setDoc(doc(childADb, 'families', IDS.famA, 'syncCursors', IDS.devA1), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          deviceId: IDS.devA1,
          role: 'CHILD',
          childId: IDS.childA1,
          lastReconciledPolicyVersion: 1,
          lastPolicyChecksum: 'a'.repeat(64),
          lastAckedEventId: 'evt_1',
          pendingOutboxCount: 0,
          transportMode: 'CLOUD',
          lastSyncAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });
  });
});
