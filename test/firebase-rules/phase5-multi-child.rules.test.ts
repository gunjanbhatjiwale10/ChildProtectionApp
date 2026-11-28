import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collection,
  doc,
  getDoc,
  getDocs,
  limit,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  startAfter,
  Timestamp,
  updateDoc,
  writeBatch,
  type DocumentData,
  type Query,
  type QueryDocumentSnapshot,
  type QuerySnapshot,
} from 'firebase/firestore';
import {
  ACTORS,
  IDS,
  createRulesTestEnv,
  getDb,
  makeCategoryLimits,
  makeChildDoc,
  seedBaselineFixtures,
} from './setup';

describe('FamilyGuard v3.1 Phase 5 — Multi-Child Cloud Lifecycle, Archive & Paginated Roster Sync', () => {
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
  // EMU-CHILD-001: Atomic Multi-Child Cloud Create & Validation
  // ---------------------------------------------------------------------------
  describe('EMU-CHILD-001: Atomic multi-child create with validated ageBand and zero guardianPinHash', () => {
    it('ALLOWS verified owner to atomically create child profile + initial policy v1 across all valid age bands', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const now = Timestamp.now();

      const batch = writeBatch(parentADb);
      batch.set(doc(parentADb, 'families', IDS.famA, 'children', 'child_a3_teen'), {
        ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Meera', '16_PLUS', '', now),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(parentADb, 'families', IDS.famA, 'policies', 'child_a3_teen_v1'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: 'child_a3_teen',
        version: 1,
        summary: 'Initial child profile (16_PLUS, 240m/day)',
        publishedByActor: 'PARENT_ANDROID',
        rollbackFromVersion: 0,
        dailyTotalLimitMinutes: 240,
        instantLockActive: false,
        bedtimeEnabled: true,
        bedtimeWeekdayStart: '23:00',
        bedtimeWeekdayEnd: '06:30',
        bedtimeWeekendStart: '23:30',
        bedtimeWeekendEnd: '08:30',
        categoryLimits: makeCategoryLimits(),
        appRules: [],
        blockedDomains: [],
        allowedDomains: [],
        vpnFilterEnabled: true,
        createdAt: serverTimestamp(),
      });

      await assertSucceeds(batch.commit());

      const childSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', IDS.famA, 'children', 'child_a3_teen'))
      );
      expect(childSnap.exists()).toBe(true);
      expect(childSnap.data()?.ageBand).toBe('16_PLUS');
      expect(childSnap.data()?.status).toBe('ACTIVE');
      expect('guardianPinHash' in (childSnap.data() as Record<string, unknown>)).toBe(false);

      const polSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', IDS.famA, 'policies', 'child_a3_teen_v1'))
      );
      expect(polSnap.exists()).toBe(true);
      expect(polSnap.data()?.childId).toBe('child_a3_teen');
    });

    it('DENIES invalid ageBand, cross-family child creation, and bound Child creation', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const parentBDb = getDb(testEnv, ACTORS.parentB);
      const childADb = getDb(testEnv, ACTORS.activeChildA);
      const now = Timestamp.now();

      // Invalid ageBand rejected
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'children', 'child_bad_band'), {
          ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'BadBand', 'INVALID_BAND', '', now),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // Cross-family guardian rejected
      await assertFails(
        setDoc(doc(parentBDb, 'families', IDS.famA, 'children', 'child_hijack_b'), {
          ...makeChildDoc(IDS.famA, ACTORS.parentB.uid, 'Hijack', '9_TO_12', '', now),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // Bound Child device rejected
      await assertFails(
        setDoc(doc(childADb, 'families', IDS.famA, 'children', 'child_from_device'), {
          ...makeChildDoc(IDS.famA, ACTORS.activeChildA.uid, 'Rogue', '9_TO_12', '', now),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-CHILD-002: Explicit Archive / Restore Lifecycle Preserving Devices & Policies
  // ---------------------------------------------------------------------------
  describe('EMU-CHILD-002: Child archive/restore transitions preserve devices and policy history', () => {
    it('ALLOWS verified owner to archive and restore child profile without erasing devices or policy revisions', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const childRef = doc(parentADb, 'families', IDS.famA, 'children', IDS.childA1);

      // Archive child_a1
      await assertSucceeds(
        updateDoc(childRef, {
          status: 'ARCHIVED',
          updatedAt: serverTimestamp(),
        })
      );
      const archivedSnap = await assertSucceeds(getDoc(childRef));
      expect(archivedSnap.data()?.status).toBe('ARCHIVED');

      // Bound device and historical policy revision remain intact
      const devSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', IDS.famA, 'devices', IDS.devA1))
      );
      expect(devSnap.exists()).toBe(true);
      expect(devSnap.data()?.childId).toBe(IDS.childA1);

      const polSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', IDS.famA, 'policies', IDS.policyA1))
      );
      expect(polSnap.exists()).toBe(true);

      // Restore child_a1 back to ACTIVE
      await assertSucceeds(
        updateDoc(childRef, {
          status: 'ACTIVE',
          updatedAt: serverTimestamp(),
        })
      );
      const restoredSnap = await assertSucceeds(getDoc(childRef));
      expect(restoredSnap.data()?.status).toBe('ACTIVE');
    });

    it('DENIES invalid status values and DENIES bound Child from archiving/restoring', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const childADb = getDb(testEnv, ACTORS.activeChildA);

      await assertFails(
        updateDoc(doc(parentADb, 'families', IDS.famA, 'children', IDS.childA1), {
          status: 'DELETED',
          updatedAt: serverTimestamp(),
        })
      );

      await assertFails(
        updateDoc(doc(childADb, 'families', IDS.famA, 'children', IDS.childA1), {
          status: 'ARCHIVED',
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-CHILD-003: Paginated Roster Listing & Strict Tenant/Role Isolation
  // ---------------------------------------------------------------------------
  describe('EMU-CHILD-003: Paginated children roster listing for owner + strict isolation', () => {
    it('ALLOWS verified owner to paginate across all children in multi-page roster without drops or duplicates', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const now = Timestamp.now();

      // Add 3 more children to Family A (total 5: Aarav, Diya, Ishaan, Kavya, Reyansh)
      const extras = [
        { id: 'child_a3', name: 'Ishaan', band: 'UNDER_9' },
        { id: 'child_a4', name: 'Kavya', band: '13_TO_15' },
        { id: 'child_a5', name: 'Reyansh', band: '16_PLUS' },
      ];
      for (const extra of extras) {
        await assertSucceeds(
          setDoc(doc(parentADb, 'families', IDS.famA, 'children', extra.id), {
            ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, extra.name, extra.band, '', now),
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          })
        );
      }

      // Paginate 2 per page using orderBy('displayName') + startAfter
      const collectedIds: string[] = [];
      let cursor: QueryDocumentSnapshot<DocumentData> | null = null;
      let pageCount = 0;

      while (pageCount < 10) {
        const q: Query<DocumentData> = cursor
          ? query(
              collection(parentADb, 'families', IDS.famA, 'children'),
              orderBy('displayName'),
              startAfter(cursor),
              limit(2)
            )
          : query(
              collection(parentADb, 'families', IDS.famA, 'children'),
              orderBy('displayName'),
              limit(2)
            );
        const snap: QuerySnapshot<DocumentData> = await assertSucceeds(getDocs(q));
        if (snap.empty) break;
        pageCount++;
        for (const d of snap.docs) {
          collectedIds.push(d.id);
        }
        if (snap.docs.length < 2) break;
        cursor = snap.docs[snap.docs.length - 1];
      }

      expect(pageCount).toBe(3); // 2 + 2 + 1 = 5 children
      expect(collectedIds).toHaveLength(5);
      expect(new Set(collectedIds).size).toBe(5);
      expect(collectedIds).toEqual([
        IDS.childA1, // Aarav
        IDS.childA2, // Diya
        'child_a3', // Ishaan
        'child_a4', // Kavya
        'child_a5', // Reyansh
      ]);
    });

    it('DENIES list on families/{famA}/children to bound Child, unauthenticated, unverified, and cross-family Parent B', async () => {
      const childADb = getDb(testEnv, ACTORS.activeChildA);
      const unauthDb = getDb(testEnv);
      const unverifiedDb = getDb(testEnv, ACTORS.unverifiedParent);
      const parentBDb = getDb(testEnv, ACTORS.parentB);

      await assertFails(getDocs(collection(childADb, 'families', IDS.famA, 'children')));
      await assertFails(getDocs(collection(unauthDb, 'families', IDS.famA, 'children')));
      await assertFails(getDocs(collection(unverifiedDb, 'families', IDS.famA, 'children')));
      await assertFails(getDocs(collection(parentBDb, 'families', IDS.famA, 'children')));
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-CHILD-004: Policy Version Monotonicity & Metadata Update Safety
  // ---------------------------------------------------------------------------
  describe('EMU-CHILD-004: Policy version monotonicity on multi-child updates', () => {
    it('ALLOWS metadata rename at same policyVersion and DENIES policyVersion downgrade', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const childRef = doc(parentADb, 'families', IDS.famA, 'children', IDS.childA1);

      // Rename without changing policyVersion (v1 -> v1) succeeds
      await assertSucceeds(
        updateDoc(childRef, {
          displayName: 'Aarav Renamed',
          ageBand: '13_TO_15',
          updatedAt: serverTimestamp(),
        })
      );

      // Increment policyVersion v1 -> v3 succeeds
      await assertSucceeds(
        updateDoc(childRef, {
          dailyTotalLimitMinutes: 150,
          policyVersion: 3,
          updatedAt: serverTimestamp(),
        })
      );

      // Downgrading policyVersion v3 -> v2 MUST FAIL
      await assertFails(
        updateDoc(childRef, {
          dailyTotalLimitMinutes: 180,
          policyVersion: 2,
          updatedAt: serverTimestamp(),
        })
      );
    });
  });
});
