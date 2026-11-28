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
  type Firestore,
} from 'firebase/firestore';
import {
  ACTORS,
  createRulesTestEnv,
  getDb,
  IDS,
  makeCategoryLimits,
  makeChildDoc,
  SECRETS,
  seedBaselineFixtures,
  sha256Hex,
  type TestActor,
} from './setup';

const SECONDARY_ACTORS = {
  coGuardian: {
    uid: 'co_guardian_alpha_uid',
    email: 'co.guardian@example.test',
    email_verified: true,
  },
  readOnlyGuardian: {
    uid: 'readonly_guardian_alpha_uid',
    email: 'readonly.guardian@example.test',
    email_verified: true,
  },
  raceGuardian: {
    uid: 'race_guardian_alpha_uid',
    email: 'race.guardian@example.test',
    email_verified: true,
  },
} as const satisfies Record<string, TestActor>;

function inviteClaimHash(inviteId: string, secretHex: string): string {
  return sha256Hex(`FG31_GINV:${inviteId}:${secretHex}`);
}

describe('FamilyGuard v3.1 Phase 7 — Multi-Guardian Membership Lifecycle & RBAC', () => {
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

  async function issueOpenInvite(
    primaryDb: Firestore,
    inviteId: string,
    role: 'GUARDIAN' | 'READ_ONLY_GUARDIAN',
    secretHex: string,
    ttlMs = 72 * 60 * 60 * 1000
  ): Promise<string> {
    const hash = inviteClaimHash(inviteId, secretHex);
    await setDoc(doc(primaryDb, 'families', IDS.famA, 'guardianInvitations', inviteId), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      invitedBy: ACTORS.parentA.uid,
      role,
      inviteCodeHash: hash,
      claimProof: '',
      status: 'OPEN',
      targetEmailHint: 'co-parent@example.test',
      claimedByUid: '',
      expiresAt: Timestamp.fromMillis(Date.now() + ttlMs),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    return hash;
  }

  async function acceptInviteAtomically(
    guardianDb: Firestore,
    guardianUid: string,
    inviteId: string,
    role: 'GUARDIAN' | 'READ_ONLY_GUARDIAN',
    claimProof: string,
    displayName = 'Co-Guardian'
  ): Promise<void> {
    const batch = writeBatch(guardianDb);
    batch.update(doc(guardianDb, 'families', IDS.famA, 'guardianInvitations', inviteId), {
      status: 'ACCEPTED',
      claimProof,
      claimedByUid: guardianUid,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(guardianDb, 'families', IDS.famA, 'members', guardianUid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      uid: guardianUid,
      displayName,
      role,
      status: 'ACTIVE',
      invitedBy: ACTORS.parentA.uid,
      invitationId: inviteId,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await batch.commit();
  }

  it('EMU-GUARD-001: Primary Guardian issues valid GUARDIAN/READ_ONLY invites; rejects PRIMARY_GUARDIAN, >7d TTL, and non-owner issuance', async () => {
    const primaryDb = getDb(testEnv, ACTORS.parentA);
    const parentBDb = getDb(testEnv, ACTORS.parentB);
    const childDb = getDb(testEnv, ACTORS.activeChildA);
    const secret = '1'.repeat(64);

    // Valid GUARDIAN & READ_ONLY_GUARDIAN invitations succeed
    await assertSucceeds(issueOpenInvite(primaryDb, 'ginv_valid_g', 'GUARDIAN', secret));
    await assertSucceeds(issueOpenInvite(primaryDb, 'ginv_valid_ro', 'READ_ONLY_GUARDIAN', secret));

    // Reject PRIMARY_GUARDIAN role in invitation
    await assertFails(
      setDoc(doc(primaryDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_bad_primary'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        invitedBy: ACTORS.parentA.uid,
        role: 'PRIMARY_GUARDIAN',
        inviteCodeHash: inviteClaimHash('ginv_bad_primary', secret),
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: Timestamp.fromMillis(Date.now() + 60 * 60 * 1000),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Reject TTL > 7 days
    await assertFails(
      issueOpenInvite(primaryDb, 'ginv_too_long', 'GUARDIAN', secret, 8 * 24 * 60 * 60 * 1000)
    );

    // Reject non-owner parent B and Child device issuing or reading invitations
    await assertFails(
      setDoc(doc(parentBDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_cross_fam'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        invitedBy: ACTORS.parentB.uid,
        role: 'GUARDIAN',
        inviteCodeHash: inviteClaimHash('ginv_cross_fam', secret),
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: Timestamp.fromMillis(Date.now() + 60 * 60 * 1000),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      getDoc(doc(parentBDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_valid_g'))
    );
    await assertFails(
      getDoc(doc(childDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_valid_g'))
    );
  });

  it('EMU-GUARD-002: Atomic invite acceptance succeeds once; denies wrong proof, expired, revoked, role escalation, unverified email, self-add, and replay', async () => {
    const primaryDb = getDb(testEnv, ACTORS.parentA);
    const coDb = getDb(testEnv, SECONDARY_ACTORS.coGuardian);
    const roDb = getDb(testEnv, SECONDARY_ACTORS.readOnlyGuardian);
    const unverifiedDb = getDb(testEnv, ACTORS.unverifiedParent);
    const secretA = 'a'.repeat(64);
    const secretB = 'b'.repeat(64);
    const secretExp = 'c'.repeat(64);

    const hashA = await issueOpenInvite(primaryDb, 'ginv_accept_a', 'GUARDIAN', secretA);
    const hashB = await issueOpenInvite(primaryDb, 'ginv_revoke_b', 'READ_ONLY_GUARDIAN', secretB);

    // Seed an already-expired invitation via admin context
    const expHash = inviteClaimHash('ginv_expired_c', secretExp);
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore() as unknown as Firestore;
      const past = Timestamp.fromMillis(Date.now() - 60_000);
      await setDoc(doc(adminDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_expired_c'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        invitedBy: ACTORS.parentA.uid,
        role: 'GUARDIAN',
        inviteCodeHash: expHash,
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: past,
        createdAt: past,
        updatedAt: past,
      });
    });

    // 1) Wrong proof hash DENIED
    await assertFails(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_accept_a',
        'GUARDIAN',
        SECRETS.wrongSecretHash
      )
    );

    // 2) Role escalation (READ_ONLY invite accepted as GUARDIAN, or GUARDIAN invite accepted as PRIMARY_GUARDIAN) DENIED
    await assertFails(
      acceptInviteAtomically(
        roDb,
        SECONDARY_ACTORS.readOnlyGuardian.uid,
        'ginv_revoke_b',
        'GUARDIAN',
        hashB
      )
    );
    const escalateBatch = writeBatch(coDb);
    escalateBatch.update(doc(coDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_accept_a'), {
      status: 'ACCEPTED',
      claimProof: hashA,
      claimedByUid: SECONDARY_ACTORS.coGuardian.uid,
      claimedAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    escalateBatch.set(doc(coDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.coGuardian.uid), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      uid: SECONDARY_ACTORS.coGuardian.uid,
      displayName: 'Escalator',
      role: 'PRIMARY_GUARDIAN',
      status: 'ACTIVE',
      invitedBy: ACTORS.parentA.uid,
      invitationId: 'ginv_accept_a',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    await assertFails(escalateBatch.commit());

    // 3) Expired invite DENIED
    await assertFails(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_expired_c',
        'GUARDIAN',
        expHash
      )
    );

    // 4) Revoked invite DENIED
    await assertSucceeds(
      updateDoc(doc(primaryDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_revoke_b'), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      acceptInviteAtomically(
        roDb,
        SECONDARY_ACTORS.readOnlyGuardian.uid,
        'ginv_revoke_b',
        'READ_ONLY_GUARDIAN',
        hashB
      )
    );

    // 5) Unverified email guardian DENIED
    await assertFails(
      acceptInviteAtomically(
        unverifiedDb,
        ACTORS.unverifiedParent.uid,
        'ginv_accept_a',
        'GUARDIAN',
        hashA
      )
    );

    // 6) Direct self-add to members/{uid} without atomic invitation commit DENIED
    await assertFails(
      setDoc(doc(coDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.coGuardian.uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        uid: SECONDARY_ACTORS.coGuardian.uid,
        displayName: 'Unauthorized',
        role: 'GUARDIAN',
        status: 'ACTIVE',
        invitedBy: ACTORS.parentA.uid,
        invitationId: 'ginv_accept_a',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // 7) Legitimate atomic acceptance SUCCEEDS
    await assertSucceeds(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_accept_a',
        'GUARDIAN',
        hashA,
        'Co-Guardian Alpha'
      )
    );

    // 8) Replay of already-ACCEPTED invitation by another verified guardian DENIED
    const raceDb = getDb(testEnv, SECONDARY_ACTORS.raceGuardian);
    await assertFails(
      acceptInviteAtomically(
        raceDb,
        SECONDARY_ACTORS.raceGuardian.uid,
        'ginv_accept_a',
        'GUARDIAN',
        hashA,
        'Replay Attacker'
      )
    );
  });

  it('EMU-GUARD-003: Concurrent acceptance race on the same OPEN invitation yields strictly one winner', async () => {
    const primaryDb = getDb(testEnv, ACTORS.parentA);
    const g1Db = getDb(testEnv, SECONDARY_ACTORS.coGuardian);
    const g2Db = getDb(testEnv, SECONDARY_ACTORS.raceGuardian);
    const secret = 'd'.repeat(64);
    const hash = await issueOpenInvite(primaryDb, 'ginv_race_01', 'GUARDIAN', secret);

    const attempt = async (db: Firestore, uid: string): Promise<'WON' | 'LOST'> => {
      try {
        await runTransaction(db, async (tx) => {
          tx.update(doc(db, 'families', IDS.famA, 'guardianInvitations', 'ginv_race_01'), {
            status: 'ACCEPTED',
            claimProof: hash,
            claimedByUid: uid,
            claimedAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
          tx.set(doc(db, 'families', IDS.famA, 'members', uid), {
            familyId: IDS.famA,
            ownerUid: ACTORS.parentA.uid,
            uid,
            displayName: `Race ${uid}`,
            role: 'GUARDIAN',
            status: 'ACTIVE',
            invitedBy: ACTORS.parentA.uid,
            invitationId: 'ginv_race_01',
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
        });
        return 'WON';
      } catch {
        return 'LOST';
      }
    };

    const results = await Promise.all([
      attempt(g1Db, SECONDARY_ACTORS.coGuardian.uid),
      attempt(g2Db, SECONDARY_ACTORS.raceGuardian.uid),
    ]);

    expect(results.filter((r) => r === 'WON').length).toBe(1);
    expect(results.filter((r) => r === 'LOST').length).toBe(1);
  });

  it('EMU-GUARD-004: Enforces full RBAC matrix across GUARDIAN vs READ_ONLY_GUARDIAN', async () => {
    const primaryDb = getDb(testEnv, ACTORS.parentA);
    const coDb = getDb(testEnv, SECONDARY_ACTORS.coGuardian);
    const roDb = getDb(testEnv, SECONDARY_ACTORS.readOnlyGuardian);

    const hashG = await issueOpenInvite(primaryDb, 'ginv_rbac_g', 'GUARDIAN', 'e'.repeat(64));
    const hashRO = await issueOpenInvite(
      primaryDb,
      'ginv_rbac_ro',
      'READ_ONLY_GUARDIAN',
      'f'.repeat(64)
    );

    await assertSucceeds(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_rbac_g',
        'GUARDIAN',
        hashG,
        'Active Guardian'
      )
    );
    await assertSucceeds(
      acceptInviteAtomically(
        roDb,
        SECONDARY_ACTORS.readOnlyGuardian.uid,
        'ginv_rbac_ro',
        'READ_ONLY_GUARDIAN',
        hashRO,
        'Read-Only Guardian'
      )
    );

    // --- GUARDIAN (Active) ALLOWED operations ---
    await assertSucceeds(getDoc(doc(coDb, 'families', IDS.famA)));
    await assertSucceeds(getDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertSucceeds(getDocs(collection(coDb, 'families', IDS.famA, 'children')));
    await assertSucceeds(getDocs(collection(coDb, 'families', IDS.famA, 'members')));

    // Discover own active membership via collectionGroup
    const cgSnap = await assertSucceeds(
      getDocs(
        query(
          collectionGroup(coDb, 'members'),
          where('uid', '==', SECONDARY_ACTORS.coGuardian.uid),
          where('status', '==', 'ACTIVE')
        )
      )
    );
    expect(cgSnap.size).toBe(1);

    // GUARDIAN creates a new child + policy revision (with ownerUid == Primary Owner)
    const now = Timestamp.now();
    await assertSucceeds(
      setDoc(
        doc(coDb, 'families', IDS.famA, 'children', 'child_by_co_guardian'),
        {
          ...makeChildDoc(IDS.famA, ACTORS.parentA.uid, 'Riya', 'UNDER_9', '', now),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        }
      )
    );
    await assertSucceeds(
      updateDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1), {
        dailyTotalLimitMinutes: 90,
        policyVersion: 2,
        updatedAt: serverTimestamp(),
      })
    );
    await assertSucceeds(
      setDoc(doc(coDb, 'families', IDS.famA, 'policies', 'pol_a1_v2_co'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        childId: IDS.childA1,
        version: 2,
        summary: 'Updated by co-guardian',
        publishedByActor: 'PARENT_ANDROID',
        rollbackFromVersion: 0,
        dailyTotalLimitMinutes: 90,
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
        createdAt: serverTimestamp(),
      })
    );
    // GUARDIAN submits feedback attributed to own UID + appends GUARDIAN audit log
    await assertSucceeds(
      setDoc(doc(coDb, 'families', IDS.famA, 'feedback', 'fb_co_guardian'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: SECONDARY_ACTORS.coGuardian.uid,
        category: 'USABILITY',
        description: 'Co-guardian policy publish works smoothly.',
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
    await assertSucceeds(
      setDoc(doc(coDb, 'families', IDS.famA, 'auditLogs', 'audit_co_01'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        actorType: 'GUARDIAN',
        actorUid: SECONDARY_ACTORS.coGuardian.uid,
        action: 'POLICY_PUBLISHED',
        severity: 'INFO',
        target: IDS.childA1,
        details: 'Co-guardian updated daily limit to 90m.',
        createdAt: serverTimestamp(),
      })
    );

    // --- GUARDIAN (Active) DENIED operations (Primary-only governance & destructive ops) ---
    await assertFails(
      updateDoc(doc(coDb, 'families', IDS.famA), {
        familyName: 'Hijacked Name',
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(deleteDoc(doc(coDb, 'families', IDS.famA)));
    await assertFails(deleteDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertFails(
      getDoc(doc(coDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid))
    );
    await assertFails(
      getDoc(doc(coDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_rbac_g'))
    );
    await assertFails(
      updateDoc(
        doc(coDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.readOnlyGuardian.uid),
        {
          status: 'REVOKED',
          revokedAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        }
      )
    );

    // --- READ_ONLY_GUARDIAN (Active) ALLOWED read operations ---
    await assertSucceeds(getDoc(doc(roDb, 'families', IDS.famA)));
    await assertSucceeds(getDoc(doc(roDb, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertSucceeds(getDocs(collection(roDb, 'families', IDS.famA, 'children')));
    await assertSucceeds(getDoc(doc(roDb, 'families', IDS.famA, 'devices', IDS.devA1)));
    await assertSucceeds(getDoc(doc(roDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1)));
    await assertSucceeds(getDoc(doc(roDb, 'families', IDS.famA, 'auditLogs', IDS.auditA1)));
    await assertSucceeds(getDocs(collection(roDb, 'families', IDS.famA, 'members')));

    // --- READ_ONLY_GUARDIAN (Active) DENIED all writes & owner-only vaults ---
    await assertFails(
      getDoc(doc(roDb, 'families', IDS.famA, 'guardianSecurity', ACTORS.parentA.uid))
    );
    await assertFails(
      getDoc(doc(roDb, 'families', IDS.famA, 'guardianInvitations', 'ginv_rbac_ro'))
    );
    await assertFails(
      updateDoc(doc(roDb, 'families', IDS.famA, 'children', IDS.childA1), {
        dailyTotalLimitMinutes: 60,
        policyVersion: 3,
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(roDb, 'families', IDS.famA, 'feedback', 'fb_readonly_denied'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: SECONDARY_ACTORS.readOnlyGuardian.uid,
        category: 'USABILITY',
        description: 'Read-only guardian should be blocked from writing feedback.',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'WEB_CONSOLE',
        osVersion: 'Web',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      setDoc(doc(roDb, 'families', IDS.famA, 'auditLogs', 'audit_ro_denied'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        actorType: 'GUARDIAN',
        actorUid: SECONDARY_ACTORS.readOnlyGuardian.uid,
        action: 'POLICY_PUBLISHED',
        severity: 'INFO',
        target: IDS.childA1,
        details: 'Read-only guardian cannot append audit logs.',
        createdAt: serverTimestamp(),
      })
    );
  });

  it('EMU-GUARD-005: Primary Guardian role downgrade & revocation immediately cuts off all read/write access and prevents self-rejoin', async () => {
    const primaryDb = getDb(testEnv, ACTORS.parentA);
    const coDb = getDb(testEnv, SECONDARY_ACTORS.coGuardian);

    const hash1 = await issueOpenInvite(primaryDb, 'ginv_life_01', 'GUARDIAN', '7'.repeat(64));
    await assertSucceeds(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_life_01',
        'GUARDIAN',
        hash1,
        'Lifecycle Guardian'
      )
    );

    // Primary downgrades GUARDIAN -> READ_ONLY_GUARDIAN
    await assertSucceeds(
      updateDoc(doc(primaryDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.coGuardian.uid), {
        role: 'READ_ONLY_GUARDIAN',
        updatedAt: serverTimestamp(),
      })
    );

    // Immediately cannot write child policy anymore, but can still read
    await assertSucceeds(getDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertFails(
      updateDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1), {
        dailyTotalLimitMinutes: 75,
        policyVersion: 2,
        updatedAt: serverTimestamp(),
      })
    );

    // Primary revokes the secondary guardian (status -> REVOKED)
    await assertSucceeds(
      updateDoc(doc(primaryDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.coGuardian.uid), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Immediately severed on the VERY NEXT server request (both reads and writes!)
    await assertFails(getDoc(doc(coDb, 'families', IDS.famA)));
    await assertFails(getDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1)));
    await assertFails(getDocs(collection(coDb, 'families', IDS.famA, 'children')));
    await assertFails(getDoc(doc(coDb, 'families', IDS.famA, 'members', SECONDARY_ACTORS.coGuardian.uid)));
    await assertFails(
      updateDoc(doc(coDb, 'families', IDS.famA, 'children', IDS.childA1), {
        dailyTotalLimitMinutes: 45,
        policyVersion: 2,
        updatedAt: serverTimestamp(),
      })
    );

    // Revoked guardian cannot self-rejoin even with a fresh OPEN invitation while REVOKED record exists
    const hash2 = await issueOpenInvite(primaryDb, 'ginv_life_02', 'GUARDIAN', '8'.repeat(64));
    await assertFails(
      acceptInviteAtomically(
        coDb,
        SECONDARY_ACTORS.coGuardian.uid,
        'ginv_life_02',
        'GUARDIAN',
        hash2
      )
    );

    // Primary Guardian cannot be demoted or revoked via members update
    await assertFails(
      updateDoc(doc(primaryDb, 'families', IDS.famA, 'members', ACTORS.parentA.uid), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );
  });
});
