import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  limit,
  query,
  serverTimestamp,
  setDoc,
  startAfter,
  updateDoc,
  where,
  writeBatch,
  Query,
  QueryDocumentSnapshot,
  QuerySnapshot,
} from 'firebase/firestore';
import {
  ACTORS,
  IDS,
  createRulesTestEnv,
  getDb,
  seedBaselineFixtures,
  sha256Hex,
} from './setup';

/**
 * FamilyGuard™ v3.1 — Phase 8 Real Firebase Emulator Suite Verification:
 * Complete Family Deletion (CLOSING Lifecycle Lock, Paginated 14-Subcollection
 * Deletion, Post-Delete Verification, Atomic Root & Index Closure) & 90-Day
 * Manual Diagnostic Retention Purge Boundary.
 */
describe('FamilyGuard v3.1 Phase 8 — CLOSING Lifecycle Lock, Paginated Family Deletion & 90-Day Diagnostic Purge', () => {
  let testEnv: RulesTestEnvironment;

  const CO_GUARDIAN = {
    uid: 'uid_co_guardian_p8',
    email: 'co.p8@example.test',
    email_verified: true,
  };

  const READONLY_GUARDIAN = {
    uid: 'uid_ro_guardian_p8',
    email: 'ro.p8@example.test',
    email_verified: true,
  };

  beforeAll(async () => {
    testEnv = await createRulesTestEnv();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seedBaselineFixtures(testEnv);

    // Seed secondary guardians, guardianSecurity vault, guardianInvitations, and multi-page telemetry
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore();
      const now = Timestamp.now();
      const future = Timestamp.fromMillis(Date.now() + 3_600_000);
      const past = Timestamp.fromMillis(Date.now() - 86_400_000);

      await setDoc(doc(adminDb, 'families', IDS.famA, 'members', CO_GUARDIAN.uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        uid: CO_GUARDIAN.uid,
        role: 'GUARDIAN',
        status: 'ACTIVE',
        invitedBy: ACTORS.parentA.uid,
        createdAt: now,
        updatedAt: now,
      });

      await setDoc(doc(adminDb, 'families', IDS.famA, 'members', READONLY_GUARDIAN.uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        uid: READONLY_GUARDIAN.uid,
        role: 'READ_ONLY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: ACTORS.parentA.uid,
        createdAt: now,
        updatedAt: now,
      });

      await setDoc(doc(adminDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        guardianUid: ACTORS.parentA.uid,
        guardianPinHash: `pbkdf2_sha256$120000$${'a'.repeat(32)}$${'b'.repeat(64)}`,
        kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
        migrationVersion: 1,
        createdAt: now,
        updatedAt: now,
      });

      await setDoc(doc(adminDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_p8_1'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        invitedBy: ACTORS.parentA.uid,
        role: 'GUARDIAN',
        inviteCodeHash: sha256Hex('FG31_GINV:ginv_p8_1:secret'),
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: future,
        createdAt: now,
        updatedAt: now,
      });

      // Seed 12 telemetry events (>2 pages at limit 5) to exercise real cursor pagination
      for (let i = 1; i <= 12; i++) {
        await setDoc(doc(adminDb, 'families', IDS.famA, 'telemetry', `tel_p8_${i}`), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          childId: IDS.childA1,
          deviceId: IDS.devA1,
          eventType: 'USAGE_SYNC',
          summary: `Telemetry batch item ${i}`,
          usageMinutes: i,
          createdAt: now,
        });
      }

      // Seed an expired (>90d) diagnostic report AND a PENDING_DELETION diagnostic report
      await setDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', 'diag_expired_p8'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: ACTORS.parentA.uid,
        feedbackId: IDS.feedbackA1,
        consentVersion: 'DIAG-CONSENT-v3.1',
        dataCategories: ['APP_VERSION'],
        sanitizedPayload: { appVersion: '3.1.0', buildNumber: '7', errorCode: 'EXPIRED_90D' },
        retentionUntil: past,
        deletionStatus: 'ACTIVE',
        createdAt: past,
      });

      await setDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', 'diag_pending_p8'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: ACTORS.parentA.uid,
        feedbackId: IDS.feedbackA1,
        consentVersion: 'DIAG-CONSENT-v3.1',
        dataCategories: ['APP_VERSION'],
        sanitizedPayload: { appVersion: '3.1.0', buildNumber: '7', errorCode: 'PENDING_DEL' },
        retentionUntil: future,
        deletionStatus: 'PENDING_DELETION',
        createdAt: now,
      });
    });
  });

  afterAll(async () => {
    await testEnv.cleanup();
  });

  it('EMU-DEL-001: Irreversible CLOSING lock blocks all operational writes across subcollections while permitting Primary Owner checkpoint updates and device revocation', async () => {
    const ownerDb = getDb(testEnv, ACTORS.parentA);
    const coDb = getDb(testEnv, CO_GUARDIAN);
    const childDb = getDb(testEnv, ACTORS.activeChildA);

    // 1. Primary Owner transitions family to CLOSING
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', IDS.famA), {
        status: 'CLOSING',
        closingInitiatedAt: serverTimestamp(),
        deletionCheckpoint: 'REVOKING_DEVICES',
        updatedAt: serverTimestamp(),
      })
    );

    // 2. CLOSING is irreversible — Primary Owner CANNOT revert back to ACTIVE or SUSPENDED
    await assertFails(
      updateDoc(doc(ownerDb, 'families', IDS.famA), {
        status: 'ACTIVE',
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      updateDoc(doc(ownerDb, 'families', IDS.famA), {
        status: 'SUSPENDED',
        updatedAt: serverTimestamp(),
      })
    );

    // 3. Primary Owner CAN advance deletionCheckpoint while CLOSING
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', IDS.famA), {
        deletionCheckpoint: 'DELETING:telemetry:p1',
        updatedAt: serverTimestamp(),
      })
    );

    // 4. Secondary GUARDIAN operational writes are all DENIED while CLOSING
    await assertFails(
      updateDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1), {
        displayName: 'Blocked While Closing',
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(coDb, 'families', IDS.famA, 'feedback', 'fb_blocked_closing'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: CO_GUARDIAN.uid,
        category: 'BUG_REPORT',
        description: 'Should fail while CLOSING',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'ANDROID_PARENT',
        osVersion: 'Android 14',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        triageNote: '',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(coDb, 'families', IDS.famA, 'auditLogs', 'audit_blocked_co'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        actorType: 'GUARDIAN',
        actorUid: CO_GUARDIAN.uid,
        action: 'TEST',
        severity: 'INFO',
        target: 'family',
        details: 'Blocked while CLOSING',
        createdAt: serverTimestamp(),
      })
    );

    // 5. Primary Owner operational creates are ALSO blocked while CLOSING
    await assertFails(
      setDoc(doc(ownerDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_blocked_closing'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        invitedBy: ACTORS.parentA.uid,
        role: 'GUARDIAN',
        inviteCodeHash: sha256Hex('blocked'),
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: Timestamp.fromMillis(Date.now() + 3_600_000),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      updateDoc(doc(ownerDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid), {
        guardianPinHash: `pbkdf2_sha256$120000$${'c'.repeat(32)}$${'d'.repeat(64)}`,
        updatedAt: serverTimestamp(),
      })
    );

    // 6. Bound Child device heartbeats, telemetry, requests, and audit logs are ALL DENIED while CLOSING
    await assertFails(
      updateDoc(doc(childDb, 'families', IDS.famA, 'devices', IDS.devA1), {
        batteryPercent: 42,
        lastSeenAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(childDb, 'families', IDS.famA, 'telemetry', 'tel_blocked_closing'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        deviceId: IDS.devA1,
        eventType: 'USAGE_SYNC',
        summary: 'Blocked while CLOSING',
        usageMinutes: 5,
        createdAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(childDb, 'families', IDS.famA, 'requests', 'req_blocked_closing'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        deviceId: IDS.devA1,
        minutesRequested: 15,
        reason: 'Blocked while CLOSING',
        status: 'PENDING',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // 7. Primary Owner CAN still revoke active devices & deviceAuth while CLOSING
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', IDS.famA, 'devices', IDS.devA1), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertSucceeds(
      updateDoc(doc(ownerDb, 'families', IDS.famA, 'deviceAuth', ACTORS.activeChildA.uid), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );
  });

  it('EMU-DEL-002: Complete 5-stage paginated deletion clears all 14 subcollections, verifies empty, and atomically deletes family root + guardianFamilyIndex', async () => {
    const ownerDb = getDb(testEnv, ACTORS.parentA);
    const famRef = doc(ownerDb, 'families', IDS.famA);

    // Stage 1: CLOSING lock
    await assertSucceeds(
      updateDoc(famRef, {
        status: 'CLOSING',
        closingInitiatedAt: serverTimestamp(),
        deletionCheckpoint: 'REVOKING_DEVICES',
        updatedAt: serverTimestamp(),
      })
    );

    // Stage 2: Paginated device & deviceAuth revocation (pageSize 5)
    for (const revSub of ['devices', 'deviceAuth'] as const) {
      let lastDoc: QueryDocumentSnapshot | null = null;
      let more = true;
      while (more) {
        const q: Query = lastDoc
          ? query(
              collection(ownerDb, 'families', IDS.famA, revSub),
              where('ownerUid', '==', ACTORS.parentA.uid),
              where('familyId', '==', IDS.famA),
              startAfter(lastDoc),
              limit(5)
            )
          : query(
              collection(ownerDb, 'families', IDS.famA, revSub),
              where('ownerUid', '==', ACTORS.parentA.uid),
              where('familyId', '==', IDS.famA),
              limit(5)
            );
        const snap: QuerySnapshot = await assertSucceeds(getDocs(q));
        if (snap.empty) break;
        const batch = writeBatch(ownerDb);
        let ops = 0;
        for (const d of snap.docs) {
          if (d.data().status !== 'REVOKED') {
            batch.update(
              d.ref,
              revSub === 'devices'
                ? { status: 'REVOKED', revokedAt: serverTimestamp(), updatedAt: serverTimestamp() }
                : { status: 'REVOKED', updatedAt: serverTimestamp() }
            );
            ops++;
          }
        }
        if (ops > 0) await assertSucceeds(batch.commit());
        lastDoc = snap.docs[snap.docs.length - 1];
        more = snap.docs.length === 5;
      }
    }

    // Stage 3: Paginated deletion (pageSize = 5 to prove multi-page loop on 12+ telemetry docs)
    const listableSubcollections = [
      'syncCursors',
      'pairingSessions',
      'telemetry',
      'requests',
      'policies',
      'devices',
      'deviceAuth',
      'children',
      'diagnosticReports',
      'feedback',
      'guardianInvitations',
      'auditLogs',
      'members',
    ] as const;

    let telemetryPages = 0;
    for (const sub of listableSubcollections) {
      let guard = 0;
      while (guard < 20) {
        guard++;
        const snap = await assertSucceeds(
          getDocs(
            query(
              collection(ownerDb, 'families', IDS.famA, sub),
              where('ownerUid', '==', ACTORS.parentA.uid),
              where('familyId', '==', IDS.famA),
              limit(5)
            )
          )
        );
        if (snap.empty) break;
        if (sub === 'telemetry') telemetryPages++;
        const batch = writeBatch(ownerDb);
        snap.docs.forEach((d) => batch.delete(d.ref));
        await assertSucceeds(batch.commit());
        if (snap.docs.length < 5) break;
      }
    }
    expect(telemetryPages).toBeGreaterThanOrEqual(3);

    // Stage 3b: Deterministic delete of non-listable guardianSecurity/{ownerUid}
    const secRef = doc(ownerDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid);
    await assertSucceeds(deleteDoc(secRef));

    // Stage 4: Post-delete verification across all 14 subcollections
    for (const sub of listableSubcollections) {
      const checkSnap = await assertSucceeds(
        getDocs(
          query(
            collection(ownerDb, 'families', IDS.famA, sub),
            where('ownerUid', '==', ACTORS.parentA.uid),
            where('familyId', '==', IDS.famA),
            limit(1)
          )
        )
      );
      expect(checkSnap.empty).toBe(true);
    }
    const secCheck = await assertSucceeds(getDoc(secRef));
    expect(secCheck.exists()).toBe(false);

    // Stage 5: Atomic delete of family root + guardianFamilyIndex/{ownerUid}
    const rootBatch = writeBatch(ownerDb);
    rootBatch.delete(famRef);
    rootBatch.delete(doc(ownerDb, 'guardianFamilyIndex', ACTORS.parentA.uid));
    await assertSucceeds(rootBatch.commit());

    // Authoritative admin-bypass verification: zero orphaned documents anywhere in Family A
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore();
      expect((await getDoc(doc(adminDb, 'families', IDS.famA))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'guardianFamilyIndex', ACTORS.parentA.uid))).exists()).toBe(false);
      expect((await getDoc(doc(adminDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid))).exists()).toBe(false);
      for (const sub of listableSubcollections) {
        const remaining = await getDocs(collection(adminDb, 'families', IDS.famA, sub));
        expect(remaining.size, `Expected 0 orphans in ${sub}`).toBe(0);
      }
      // Family B must remain completely untouched
      expect((await getDoc(doc(adminDb, 'families', IDS.famB))).exists()).toBe(true);
    });
  });

  it('EMU-DEL-003: DENIES non-owners (GUARDIAN, READ_ONLY_GUARDIAN, Child, Cross-Family Parent B) from initiating CLOSING or deleting family data', async () => {
    const coDb = getDb(testEnv, CO_GUARDIAN);
    const roDb = getDb(testEnv, READONLY_GUARDIAN);
    const childDb = getDb(testEnv, ACTORS.activeChildA);
    const parentBDb = getDb(testEnv, ACTORS.parentB);

    for (const actorDb of [coDb, roDb, childDb, parentBDb]) {
      await assertFails(
        updateDoc(doc(actorDb, 'families', IDS.famA), {
          status: 'CLOSING',
          closingInitiatedAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(deleteDoc(doc(actorDb, 'families', IDS.famA)));
      await assertFails(deleteDoc(doc(actorDb, 'guardianFamilyIndex', ACTORS.parentA.uid)));
      await assertFails(deleteDoc(doc(actorDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid)));
      await assertFails(deleteDoc(doc(actorDb, 'families', IDS.famA, 'children', IDS.childA1)));
      await assertFails(deleteDoc(doc(actorDb, 'families', IDS.famA, 'auditLogs', IDS.auditA1)));
    }
  });

  it('EMU-DEL-004: 90-day diagnostic purge boundary allows Primary Owner anytime, DENIES Platform Admin on active unexpired reports, and ALLOWS Platform Admin on expired or PENDING_DELETION reports', async () => {
    const ownerDb = getDb(testEnv, ACTORS.parentA);
    const adminDb = getDb(testEnv, ACTORS.platformAdmin);
    const coDb = getDb(testEnv, CO_GUARDIAN);
    const childDb = getDb(testEnv, ACTORS.activeChildA);

    // Secondary guardian & Child device strictly DENIED deleting any diagnostic report
    await assertFails(deleteDoc(doc(coDb, 'families', IDS.famA, 'diagnosticReports', 'diag_expired_p8')));
    await assertFails(deleteDoc(doc(childDb, 'families', IDS.famA, 'diagnosticReports', 'diag_expired_p8')));

    // Platform Admin strictly DENIED deleting an ACTIVE, unexpired (<90d) diagnostic report (IDS.diagA1)
    await assertFails(deleteDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', IDS.diagA1)));

    // Platform Admin ALLOWED deleting expired (>=90d) diagnostic report (manual purge runbook)
    await assertSucceeds(deleteDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', 'diag_expired_p8')));

    // Platform Admin ALLOWED deleting explicitly flagged PENDING_DELETION report
    await assertSucceeds(deleteDoc(doc(adminDb, 'families', IDS.famA, 'diagnosticReports', 'diag_pending_p8')));

    // Primary Owner ALLOWED withdrawing/deleting own unexpired ACTIVE diagnostic report anytime
    await assertSucceeds(deleteDoc(doc(ownerDb, 'families', IDS.famA, 'diagnosticReports', IDS.diagA1)));
  });
});
