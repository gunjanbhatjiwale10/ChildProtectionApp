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
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  writeBatch,
  type Firestore,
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

const PBKDF2_TEST_HASH = `pbkdf2_sha256$120000$${'a1b2c3d4e5f60718293a4b5c6d7e8f90'}$${sha256Hex('pbkdf2-derived-verifier-alpha')}`;

describe('FamilyGuard v3.1 Phase 4 — Guardian PIN Verifier Isolation & Safe Legacy Migration', () => {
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
  // EMU-PIN-001: Guardian Security Vault Strict Isolation
  // ---------------------------------------------------------------------------
  describe('EMU-PIN-001: guardianSecurity/{guardianUid} strict isolation', () => {
    it('DENIES active bound Child device get and list on guardianSecurity vault', async () => {
      const childDb = getDb(testEnv, ACTORS.activeChildA);
      await assertFails(
        getDoc(doc(childDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid))
      );
      await assertFails(
        getDocs(collection(childDb, 'families', IDS.famA, 'guardianSecurity'))
      );
    });

    it('DENIES unauthenticated and cross-family guardian reads/writes on guardianSecurity vault', async () => {
      const anonDb = getDb(testEnv);
      const parentBDb = getDb(testEnv, ACTORS.parentB);
      const targetRefAnon = doc(anonDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid);
      const targetRefB = doc(parentBDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid);

      await assertFails(getDoc(targetRefAnon));
      await assertFails(getDocs(collection(anonDb, 'families', IDS.famA, 'guardianSecurity')));
      await assertFails(getDoc(targetRefB));
      await assertFails(getDocs(collection(parentBDb, 'families', IDS.famA, 'guardianSecurity')));
      await assertFails(
        updateDoc(targetRefB, {
          guardianPinHash: PBKDF2_TEST_HASH,
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(deleteDoc(targetRefB));
    });

    it('DENIES unverified guardian email from accessing or creating guardianSecurity docs', async () => {
      const unverifiedDb = getDb(testEnv, ACTORS.unverifiedParent);
      await assertFails(
        getDoc(doc(unverifiedDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid))
      );
      await assertFails(
        setDoc(doc(unverifiedDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.unverifiedParent.uid), {
          familyId: IDS.famA,
          ownerUid: ACTORS.unverifiedParent.uid,
          guardianUid: ACTORS.unverifiedParent.uid,
          guardianPinHash: PBKDF2_TEST_HASH,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PIN-002: Zero guardianPinHash on Child-Readable Documents
  // ---------------------------------------------------------------------------
  describe('EMU-PIN-002: Child-readable documents never contain guardianPinHash', () => {
    it('ALLOWS bound Child to read own child profile and confirms guardianPinHash is absent', async () => {
      const childDb = getDb(testEnv, ACTORS.activeChildA);
      const snap = await assertSucceeds(
        getDoc(doc(childDb, 'families', IDS.famA, 'children', IDS.childA1))
      );
      expect(snap.exists()).toBe(true);
      const data = snap.data() as Record<string, unknown>;
      expect('guardianPinHash' in data).toBe(false);
      expect(data.guardianPinHash).toBeUndefined();
    });

    it('DENIES Parent owner from creating a Child profile with guardianPinHash', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const now = Timestamp.now();
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'children', 'child_pin_forbidden'), {
          ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Rohan', '9_TO_12', '', now),
          guardianPinHash: PBKDF2_TEST_HASH,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });

    it('DENIES Parent owner from updating a Child profile to inject guardianPinHash', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      await assertFails(
        updateDoc(doc(parentADb, 'families', IDS.famA, 'children', IDS.childA1), {
          guardianPinHash: PBKDF2_TEST_HASH,
          updatedAt: serverTimestamp(),
        })
      );
    });

    it('DENIES bound Child from writing to own Child profile', async () => {
      const childDb = getDb(testEnv, ACTORS.activeChildA);
      await assertFails(
        updateDoc(doc(childDb, 'families', IDS.famA, 'children', IDS.childA1), {
          dailyTotalLimitMinutes: 720,
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PIN-003: Owner Vault Read/Rotate/Validation & Non-Listability
  // ---------------------------------------------------------------------------
  describe('EMU-PIN-003: Verified family owner manages own guardianSecurity/{uid}', () => {
    it('ALLOWS verified owner to get and rotate own PBKDF2 guardianPinHash, while DENYING list', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const secRef = doc(parentADb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid);

      const initialSnap = await assertSucceeds(getDoc(secRef));
      expect(initialSnap.exists()).toBe(true);
      expect(initialSnap.data()?.guardianPinHash).toBe(SECRETS.pinHashA);

      // Listing guardianSecurity subcollection is strictly forbidden even for owner
      await assertFails(getDocs(collection(parentADb, 'families', IDS.famA, 'guardianSecurity')));

      // Valid PBKDF2 PIN rotation succeeds
      await assertSucceeds(
        updateDoc(secRef, {
          guardianPinHash: PBKDF2_TEST_HASH,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 2,
          updatedAt: serverTimestamp(),
        })
      );

      const updatedSnap = await assertSucceeds(getDoc(secRef));
      expect(updatedSnap.data()?.guardianPinHash).toBe(PBKDF2_TEST_HASH);
      expect(updatedSnap.data()?.kdfAlgorithm).toBe('PBKDF2_HMAC_SHA256');
    });

    it('DENIES invalid or empty guardianPinHash verifiers and wrong-UID vault docs', async () => {
      const parentADb = getDb(testEnv, ACTORS.parentA);
      const secRef = doc(parentADb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid);

      // Empty or short/plaintext PIN rejected
      await assertFails(
        updateDoc(secRef, {
          guardianPinHash: '',
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(
        updateDoc(secRef, {
          guardianPinHash: '1234',
          updatedAt: serverTimestamp(),
        })
      );
      // Immutable ownerUid / guardianUid tampering rejected
      await assertFails(
        updateDoc(secRef, {
          guardianUid: ACTORS.parentB.uid,
          updatedAt: serverTimestamp(),
        })
      );
      // Creating a guardianSecurity doc under another UID rejected
      await assertFails(
        setDoc(doc(parentADb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentB.uid), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          guardianUid: ACTORS.parentB.uid,
          guardianPinHash: PBKDF2_TEST_HASH,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );
    });
  });

  // ---------------------------------------------------------------------------
  // EMU-PIN-MIGRATION: Safe Two-Step & Atomic Legacy Pre-v3.1 Verifier Migration
  // ---------------------------------------------------------------------------
  describe('EMU-PIN-MIGRATION: Safe idempotent migration from legacy child guardianPinHash', () => {
    it('DENIES stripping legacy child.guardianPinHash BEFORE guardianSecurity/{uid} exists, then SUCCEEDS via two-step migration', async () => {
      const legacyFamId = 'fam_legacy_v30';
      const legacyChildId = 'child_legacy_01';
      const now = Timestamp.now();

      // Seed legacy pre-v3.1 family + child WITH guardianPinHash and NO guardianSecurity doc
      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        const adminDb = ctx.firestore() as unknown as Firestore;
        await setDoc(
          doc(adminDb, 'families', legacyFamId),
          makeFamilyDoc(ACTORS.parentA.uid, 'Legacy Family', SECRETS.pinHashA, SECRETS.hmacA, now)
        );
        await setDoc(doc(adminDb, 'families', legacyFamId, 'children', legacyChildId), {
          ...makeChildDoc(legacyFamId, ACTORS.parentA.uid, 'Legacy Kid', '9_TO_12', '', now),
          guardianPinHash: SECRETS.pinHashA,
        });
      });

      const parentADb = getDb(testEnv, ACTORS.parentA);
      const childRef = doc(parentADb, 'families', legacyFamId, 'children', legacyChildId);
      const secRef = doc(parentADb, 'families', legacyFamId, 'guardianSecurity', ACTORS.parentA.uid);

      // Step 0: Attempting to delete guardianPinHash BEFORE guardianSecurity/{uid} exists MUST FAIL
      await assertFails(
        updateDoc(childRef, {
          guardianPinHash: deleteField(),
          updatedAt: serverTimestamp(),
        })
      );

      // Step 1: Create guardianSecurity/{uid} vault document first
      await assertSucceeds(
        setDoc(secRef, {
          familyId: legacyFamId,
          ownerUid: ACTORS.parentA.uid,
          guardianUid: ACTORS.parentA.uid,
          guardianPinHash: PBKDF2_TEST_HASH,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        })
      );

      // Confirm vault document exists via readback
      const secSnap = await assertSucceeds(getDoc(secRef));
      expect(secSnap.exists()).toBe(true);
      expect(secSnap.data()?.guardianPinHash).toBe(PBKDF2_TEST_HASH);

      // Step 2: Strip legacy guardianPinHash from child profile (narrow migration rule)
      await assertSucceeds(
        updateDoc(childRef, {
          guardianPinHash: deleteField(),
          updatedAt: serverTimestamp(),
        })
      );

      const cleanedSnap = await assertSucceeds(getDoc(childRef));
      const cleanedData = cleanedSnap.data() as Record<string, unknown>;
      expect('guardianPinHash' in cleanedData).toBe(false);

      // Step 3: Subsequent normal policy update continues to succeed cleanly
      await assertSucceeds(
        updateDoc(childRef, {
          dailyTotalLimitMinutes: 90,
          policyVersion: 2,
          updatedAt: serverTimestamp(),
        })
      );

      // Vault verifier remains intact after child policy updates
      const secAfterSnap = await assertSucceeds(getDoc(secRef));
      expect(secAfterSnap.data()?.guardianPinHash).toBe(PBKDF2_TEST_HASH);
    });

    it('ALLOWS atomic writeBatch migration creating guardianSecurity/{uid} and scrubbing child.guardianPinHash together', async () => {
      const atomicFamId = 'fam_legacy_atomic';
      const atomicChildId = 'child_legacy_atomic';
      const now = Timestamp.now();

      await testEnv.withSecurityRulesDisabled(async (ctx) => {
        const adminDb = ctx.firestore() as unknown as Firestore;
        await setDoc(
          doc(adminDb, 'families', atomicFamId),
          makeFamilyDoc(ACTORS.parentA.uid, 'Legacy Atomic Family', SECRETS.pinHashA, SECRETS.hmacA, now)
        );
        await setDoc(doc(adminDb, 'families', atomicFamId, 'children', atomicChildId), {
          ...makeChildDoc(atomicFamId, ACTORS.parentA.uid, 'Atomic Kid', '13_TO_15', '', now),
          guardianPinHash: SECRETS.pinHashA,
        });
      });

      const parentADb = getDb(testEnv, ACTORS.parentA);
      const batch = writeBatch(parentADb);
      batch.set(doc(parentADb, 'families', atomicFamId, 'guardianSecurity', ACTORS.parentA.uid), {
        familyId: atomicFamId,
        ownerUid: ACTORS.parentA.uid,
        guardianUid: ACTORS.parentA.uid,
        guardianPinHash: PBKDF2_TEST_HASH,
        kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
        migrationVersion: 1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.update(doc(parentADb, 'families', atomicFamId, 'children', atomicChildId), {
        guardianPinHash: deleteField(),
        updatedAt: serverTimestamp(),
      });

      await assertSucceeds(batch.commit());

      const cleanedSnap = await assertSucceeds(
        getDoc(doc(parentADb, 'families', atomicFamId, 'children', atomicChildId))
      );
      expect('guardianPinHash' in (cleanedSnap.data() as Record<string, unknown>)).toBe(false);
    });
  });
});
