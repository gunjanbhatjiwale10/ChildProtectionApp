import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import {
  assertFails,
  assertSucceeds,
  RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  Query,
  QueryDocumentSnapshot,
  QuerySnapshot,
  Timestamp,
  collection,
  collectionGroup,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  limit,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  startAfter,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  ACTORS,
  IDS,
  SECRETS,
  createRulesTestEnv,
  getDb,
  makeFamilyDoc,
  seedBaselineFixtures,
} from './setup';

/**
 * FamilyGuard™ v3.1 — Phase 9 Real Firebase Emulator Suite Verification:
 * Feedback Privacy, Paginated History, Opt-In Diagnostic Coupling &
 * UID-Only Platform Admin Hardening (Zero Hardcoded Email Bypass).
 */
describe('FamilyGuard v3.1 Phase 9 — Feedback Privacy, Paginated History & UID-Only Platform Admin Hardening', () => {
  let testEnv: RulesTestEnvironment;

  const PLATFORM_OWNER = {
    uid: 'uid_platform_owner_p9',
    email: 'owner.allowlisted@example.test',
    email_verified: true,
  };

  const INVALID_ROLE_ADMIN = {
    uid: 'uid_invalid_role_admin_p9',
    email: 'viewer.admin@example.test',
    email_verified: true,
  };

  const UNVERIFIED_ADMIN = {
    uid: 'uid_unverified_admin_p9',
    email: 'unverified.admin@example.test',
    email_verified: false,
  };

  const CO_GUARDIAN = {
    uid: 'uid_co_guardian_p9',
    email: 'co.p9@example.test',
    email_verified: true,
  };

  const REVOKED_GUARDIAN = {
    uid: 'uid_revoked_guardian_p9',
    email: 'revoked.p9@example.test',
    email_verified: true,
  };

  beforeAll(async () => {
    testEnv = await createRulesTestEnv();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await seedBaselineFixtures(testEnv);

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore();
      const now = Timestamp.now();

      // Allowlisted PLATFORM_OWNER
      await setDoc(doc(adminDb, 'platformAdmin', PLATFORM_OWNER.uid), {
        active: true,
        role: 'PLATFORM_OWNER',
        displayName: 'Verified Owner',
        createdAt: now,
      });

      // Active doc with invalid/unknown role (must be DENIED)
      await setDoc(doc(adminDb, 'platformAdmin', INVALID_ROLE_ADMIN.uid), {
        active: true,
        role: 'VIEWER',
        displayName: 'Invalid Role',
        createdAt: now,
      });

      // Active SUPPORT_ADMIN doc belonging to an unverified email user (must be DENIED)
      await setDoc(doc(adminDb, 'platformAdmin', UNVERIFIED_ADMIN.uid), {
        active: true,
        role: 'SUPPORT_ADMIN',
        displayName: 'Unverified Email Admin',
        createdAt: now,
      });

      // Active secondary GUARDIAN & REVOKED guardian in Family A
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

      await setDoc(doc(adminDb, 'families', IDS.famA, 'members', REVOKED_GUARDIAN.uid), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        uid: REVOKED_GUARDIAN.uid,
        role: 'GUARDIAN',
        status: 'REVOKED',
        invitedBy: ACTORS.parentA.uid,
        createdAt: now,
        updatedAt: now,
      });
    });
  });

  afterAll(async () => {
    await testEnv.cleanup();
  });

  it('EMU-ADMIN-001: Hardcoded owner email WITHOUT platformAdmin/{uid} allowlist doc is strictly DENIED all Support Triage, inventory, and admin bootstrap operations', async () => {
    const emailProbeDb = getDb(testEnv, ACTORS.hardcodedEmailProbe);

    // 1. Cross-family collectionGroup reads DENIED
    await assertFails(getDocs(collectionGroup(emailProbeDb, 'feedback')));
    await assertFails(getDocs(collectionGroup(emailProbeDb, 'diagnosticReports')));

    // 2. Direct cross-family feedback triage update DENIED
    await assertFails(
      updateDoc(doc(emailProbeDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
        status: 'UNDER_REVIEW',
        triageNote: 'Email bypass probe',
        updatedAt: serverTimestamp(),
      })
    );

    // 3. Pilot inventory list & retirement DENIED
    await assertFails(getDocs(collection(emailProbeDb, 'pilotInvitations')));
    await assertFails(
      updateDoc(doc(emailProbeDb, 'pilotInvitations', IDS.invAvail1), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      })
    );

    // 4. ADMIN_BOOTSTRAP family create without pilot invitation DENIED
    const batch = writeBatch(emailProbeDb);
    batch.set(doc(emailProbeDb, 'guardianFamilyIndex', ACTORS.hardcodedEmailProbe.uid), {
      ownerUid: ACTORS.hardcodedEmailProbe.uid,
      familyId: 'fam_email_bypass_probe',
      bootstrapMode: 'ADMIN_BOOTSTRAP',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    batch.set(
      doc(emailProbeDb, 'families', 'fam_email_bypass_probe'),
      makeFamilyDoc(
        ACTORS.hardcodedEmailProbe.uid,
        'Bypass Family',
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
    batch.set(
      doc(emailProbeDb, 'families', 'fam_email_bypass_probe', 'members', ACTORS.hardcodedEmailProbe.uid),
      {
        familyId: 'fam_email_bypass_probe',
        ownerUid: ACTORS.hardcodedEmailProbe.uid,
        uid: ACTORS.hardcodedEmailProbe.uid,
        role: 'PRIMARY_GUARDIAN',
        status: 'ACTIVE',
        invitedBy: ACTORS.hardcodedEmailProbe.uid,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      }
    );
    await assertFails(batch.commit());
  });

  it('EMU-ADMIN-002: Allowlisted active PLATFORM_OWNER & SUPPORT_ADMIN succeed on cross-family triage; inactive, invalid-role, and unverified-email admins are DENIED', async () => {
    const ownerAdminDb = getDb(testEnv, PLATFORM_OWNER);
    const supportAdminDb = getDb(testEnv, ACTORS.platformAdmin);
    const inactiveDb = getDb(testEnv, ACTORS.inactiveAdmin);
    const invalidRoleDb = getDb(testEnv, INVALID_ROLE_ADMIN);
    const unverifiedAdminDb = getDb(testEnv, UNVERIFIED_ADMIN);

    // PLATFORM_OWNER and SUPPORT_ADMIN succeed on cross-family collectionGroup reads
    const ownerFbSnap = await assertSucceeds(getDocs(collectionGroup(ownerAdminDb, 'feedback')));
    expect(ownerFbSnap.size).toBeGreaterThanOrEqual(2);
    const supportDiagSnap = await assertSucceeds(getDocs(collectionGroup(supportAdminDb, 'diagnosticReports')));
    expect(supportDiagSnap.size).toBeGreaterThanOrEqual(2);

    // PLATFORM_OWNER can triage feedback and append SUPPORT_ADMIN audit log
    await assertSucceeds(
      updateDoc(doc(ownerAdminDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
        status: 'IN_PROGRESS',
        triageNote: 'Reproduced on Pixel 8; fix scheduled.',
        updatedAt: serverTimestamp(),
      })
    );
    await assertSucceeds(
      setDoc(doc(ownerAdminDb, 'families', IDS.famA, 'auditLogs', 'audit_sup_p9_1'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        actorType: 'SUPPORT_ADMIN',
        actorUid: PLATFORM_OWNER.uid,
        action: 'FEEDBACK_TRIAGE_UPDATED',
        severity: 'INFO',
        target: IDS.feedbackA1,
        details: 'Status moved to IN_PROGRESS.',
        createdAt: serverTimestamp(),
      })
    );

    // Inactive, invalid-role (VIEWER), and unverified-email admins are ALL DENIED
    for (const deniedDb of [inactiveDb, invalidRoleDb, unverifiedAdminDb]) {
      await assertFails(getDocs(collectionGroup(deniedDb, 'feedback')));
      await assertFails(getDocs(collectionGroup(deniedDb, 'diagnosticReports')));
      await assertFails(
        updateDoc(doc(deniedDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1), {
          status: 'RESOLVED',
          updatedAt: serverTimestamp(),
        })
      );
      await assertFails(getDocs(collection(deniedDb, 'pilotInvitations')));
    }
  });

  it('EMU-ADMIN-003: Client SDK writes and list on /platformAdmin/* are strictly DENIED for every actor including PLATFORM_OWNER and SUPPORT_ADMIN', async () => {
    const ownerAdminDb = getDb(testEnv, PLATFORM_OWNER);
    const supportAdminDb = getDb(testEnv, ACTORS.platformAdmin);
    const parentDb = getDb(testEnv, ACTORS.parentA);
    const childDb = getDb(testEnv, ACTORS.activeChildA);

    for (const actorDb of [ownerAdminDb, supportAdminDb, parentDb, childDb]) {
      await assertFails(getDocs(collection(actorDb, 'platformAdmin')));
      await assertFails(
        setDoc(doc(actorDb, 'platformAdmin', 'uid_forged_admin'), {
          active: true,
          role: 'PLATFORM_OWNER',
          createdAt: serverTimestamp(),
        })
      );
      await assertFails(
        updateDoc(doc(actorDb, 'platformAdmin', ACTORS.platformAdmin.uid), {
          role: 'PLATFORM_OWNER',
        })
      );
      await assertFails(deleteDoc(doc(actorDb, 'platformAdmin', ACTORS.platformAdmin.uid)));
    }

    // Self-read of own platformAdmin/{uid} works for verified users (returns exists=false for ordinary parent)
    const ownAdminSnap = await assertSucceeds(getDoc(doc(ownerAdminDb, 'platformAdmin', PLATFORM_OWNER.uid)));
    expect(ownAdminSnap.exists()).toBe(true);
    expect(ownAdminSnap.data()?.role).toBe('PLATFORM_OWNER');
    const parentOwnSnap = await assertSucceeds(getDoc(doc(parentDb, 'platformAdmin', ACTORS.parentA.uid)));
    expect(parentOwnSnap.exists()).toBe(false);
  });

  it('EMU-FB-001: Paginated family feedback history works across multi-page cursors while isolating other families, child devices, and revoked guardians', async () => {
    const ownerDb = getDb(testEnv, ACTORS.parentA);
    const coDb = getDb(testEnv, CO_GUARDIAN);
    const revokedDb = getDb(testEnv, REVOKED_GUARDIAN);
    const parentBDb = getDb(testEnv, ACTORS.parentB);
    const childDb = getDb(testEnv, ACTORS.activeChildA);

    // Seed 9 additional feedback docs in Family A (total 10 with baseline feedbackA1) to prove 3-page pagination at limit(4)
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const adminDb = ctx.firestore();
      const baseMs = Date.now() - 60_000;
      for (let i = 1; i <= 9; i++) {
        const ts = Timestamp.fromMillis(baseMs + i * 1_000);
        await setDoc(doc(adminDb, 'families', IDS.famA, 'feedback', `fb_page_${i}`), {
          familyId: IDS.famA,
          ownerUid: ACTORS.parentA.uid,
          submittedByUid: ACTORS.parentA.uid,
          category: 'USABILITY',
          description: `Paginated feedback item #${i}`,
          appVersion: '3.1.0',
          buildNumber: '7',
          platform: 'ANDROID_PARENT',
          osVersion: 'Android 14',
          diagnosticsOptIn: false,
          status: 'SUBMITTED',
          triageNote: '',
          createdAt: ts,
          updatedAt: ts,
        });
      }
    });

    // Primary Owner paginates across all 10 Family A feedback docs using limit(4) + startAfter
    const collectedIds: string[] = [];
    let lastDoc: QueryDocumentSnapshot | null = null;
    let pages = 0;
    while (pages < 10) {
      const q: Query = lastDoc
        ? query(
            collection(ownerDb, 'families', IDS.famA, 'feedback'),
            where('ownerUid', '==', ACTORS.parentA.uid),
            where('familyId', '==', IDS.famA),
            orderBy('createdAt', 'desc'),
            startAfter(lastDoc),
            limit(4)
          )
        : query(
            collection(ownerDb, 'families', IDS.famA, 'feedback'),
            where('ownerUid', '==', ACTORS.parentA.uid),
            where('familyId', '==', IDS.famA),
            orderBy('createdAt', 'desc'),
            limit(4)
          );
      const snap: QuerySnapshot = await assertSucceeds(getDocs(q));
      if (snap.empty) break;
      pages += 1;
      snap.docs.forEach((d) => collectedIds.push(d.id));
      lastDoc = snap.docs[snap.docs.length - 1];
      if (snap.docs.length < 4) break;
    }
    expect(pages).toBe(3);
    expect(collectedIds).toHaveLength(10);

    // Active secondary GUARDIAN can read Family A feedback and submit new feedback with ownerUid=parentA & submittedByUid=coGuardian
    await assertSucceeds(getDoc(doc(coDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1)));
    await assertSucceeds(
      setDoc(doc(coDb, 'families', IDS.famA, 'feedback', 'fb_co_guardian_optout'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: CO_GUARDIAN.uid,
        category: 'FEATURE_REQUEST',
        description: 'Secondary guardian feedback without diagnostics.',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'WEB_CONSOLE',
        osVersion: 'Linux',
        diagnosticsOptIn: false,
        status: 'SUBMITTED',
        triageNote: '',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // Revoked guardian, Parent B, and Child A are strictly DENIED reading Family A feedback & diagnostics
    for (const blockedDb of [revokedDb, parentBDb, childDb]) {
      await assertFails(getDoc(doc(blockedDb, 'families', IDS.famA, 'feedback', IDS.feedbackA1)));
      await assertFails(getDoc(doc(blockedDb, 'families', IDS.famA, 'diagnosticReports', IDS.diagA1)));
      await assertFails(
        getDocs(
          query(
            collection(blockedDb, 'families', IDS.famA, 'feedback'),
            where('familyId', '==', IDS.famA)
          )
        )
      );
    }
  });

  it('EMU-FB-002: Enforces strict opt-in diagnostic coupling (zero report when opt-in false, atomic coupling when opt-in true) and anti-tampering on triage updates', async () => {
    const ownerDb = getDb(testEnv, ACTORS.parentA);
    const supportAdminDb = getDb(testEnv, ACTORS.platformAdmin);
    const future90d = Timestamp.fromMillis(Date.now() + 90 * 86_400_000);

    // 1. diagnosticsOptIn: false with non-empty diagnosticReportId is DENIED
    await assertFails(
      setDoc(doc(ownerDb, 'families', IDS.famA, 'feedback', 'fb_bad_optout_ref'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: ACTORS.parentA.uid,
        category: 'BUG_REPORT',
        description: 'Cannot attach diagnosticReportId when opt-in is false.',
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'WEB_CONSOLE',
        osVersion: 'Web',
        diagnosticsOptIn: false,
        diagnosticReportId: 'diag_smuggled',
        status: 'SUBMITTED',
        triageNote: '',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      })
    );

    // 2. Standalone diagnosticReports create WITHOUT opt-in feedback is DENIED
    await assertFails(
      setDoc(doc(ownerDb, 'families', IDS.famA, 'diagnosticReports', 'diag_orphan_p9'), {
        familyId: IDS.famA,
        ownerUid: ACTORS.parentA.uid,
        submittedByUid: ACTORS.parentA.uid,
        feedbackId: 'fb_nonexistent',
        consentVersion: 'v3.1-diag-optin-90d',
        dataCategories: ['APP_VERSION'],
        sanitizedPayload: { appVersion: '3.1.0', buildNumber: '7', errorCode: 'NONE' },
        retentionUntil: future90d,
        deletionStatus: 'ACTIVE',
        createdAt: serverTimestamp(),
      })
    );

    // 3. Atomic opt-in feedback + matching sanitized diagnostic report SUCCEEDS
    const optInBatch = writeBatch(ownerDb);
    optInBatch.set(doc(ownerDb, 'families', IDS.famA, 'feedback', 'fb_optin_atomic_p9'), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      submittedByUid: ACTORS.parentA.uid,
      category: 'BUG_REPORT',
      description: 'Atomic opt-in feedback with verified scrubbed diagnostic preview.',
      appVersion: '3.1.0',
      buildNumber: '7',
      platform: 'ANDROID_PARENT',
      osVersion: 'Android 14',
      deviceModelCoarse: 'Google Pixel',
      diagnosticsOptIn: true,
      diagnosticReportId: 'diag_optin_atomic_p9',
      status: 'SUBMITTED',
      triageNote: '',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    optInBatch.set(doc(ownerDb, 'families', IDS.famA, 'diagnosticReports', 'diag_optin_atomic_p9'), {
      familyId: IDS.famA,
      ownerUid: ACTORS.parentA.uid,
      submittedByUid: ACTORS.parentA.uid,
      feedbackId: 'fb_optin_atomic_p9',
      consentVersion: 'v3.1-diag-optin-90d',
      dataCategories: ['APP_VERSION', 'SYNC_AND_CONNECTIVITY'],
      sanitizedPayload: {
        appVersion: '3.1.0',
        buildNumber: '7',
        osVersion: 'Android 14',
        deviceModelCoarse: 'Google Pixel',
        syncState: 'IN_SYNC',
        connectivityState: 'HYBRID_ONLINE',
        policyVersionNumber: 1,
        errorCode: 'NONE',
        scrubbedStackTrace: '',
        capturedAtIso: '2026-11-27T10:15:00Z',
      },
      retentionUntil: future90d,
      deletionStatus: 'ACTIVE',
      createdAt: serverTimestamp(),
    });
    await assertSucceeds(optInBatch.commit());

    // 4. Parent CANNOT self-resolve own feedback
    await assertFails(
      updateDoc(doc(ownerDb, 'families', IDS.famA, 'feedback', 'fb_optin_atomic_p9'), {
        status: 'RESOLVED',
        updatedAt: serverTimestamp(),
      })
    );

    // 5. Support Admin CANNOT tamper with parent's description or diagnosticsOptIn during triage
    await assertFails(
      updateDoc(doc(supportAdminDb, 'families', IDS.famA, 'feedback', 'fb_optin_atomic_p9'), {
        status: 'UNDER_REVIEW',
        description: 'Tampered parent text',
        updatedAt: serverTimestamp(),
      })
    );
    await assertFails(
      updateDoc(doc(supportAdminDb, 'families', IDS.famA, 'feedback', 'fb_optin_atomic_p9'), {
        status: 'UNDER_REVIEW',
        diagnosticsOptIn: false,
        updatedAt: serverTimestamp(),
      })
    );
  });
});
