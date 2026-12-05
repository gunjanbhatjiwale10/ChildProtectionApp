/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Platform Admin Operations Console (Pilot Code Generator, User Activity Assist & Support Triage).
 */
import React, { useEffect, useMemo, useState } from 'react';
import {
  User,
  signInWithEmailAndPassword,
  signInWithPopup,
} from 'firebase/auth';
import {
  Timestamp,
  collection,
  doc,
  getDocs,
  limit,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
} from 'firebase/firestore';
import {
  Activity,
  AlertTriangle,
  Check,
  CheckCircle2,
  Clock,
  Copy,
  Download,
  FileSpreadsheet,
  KeyRound,
  MessageSquare,
  Plus,
  QrCode,
  RefreshCw,
  Search,
  Shield,
  ShieldAlert,
  Smartphone,
  Ticket,
  Trash2,
  Users,
} from 'lucide-react';
import {
  OperationType,
  PILOT_MAX_CUMULATIVE_SLOTS,
  PlatformAdminRole,
  auth,
  computePilotInviteHash,
  db,
  derivePilotInviteDocId,
  googleProvider,
  handleFirestoreError,
} from '../firebase';
import { SupportTriageConsole } from './SupportTriageConsole';
import { LiveAuthDiagnosticCard } from './LiveAuthDiagnosticCard';

type AdminSubTab = 'pilot_codes' | 'activity_assist' | 'support_triage';

interface PilotInvitationDoc {
  id: string;
  codeHash: string;
  claimProof: string;
  status: 'AVAILABLE' | 'CLAIMED' | 'REVOKED' | 'EXPIRED';
  invitationVersion: number;
  slotNumber?: number;
  cohortLabel?: string;
  claimedByUid: string;
  claimedFamilyId: string;
  expiresAt?: Timestamp;
  claimedAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface GeneratedPilotCode {
  slotNumber: number;
  docId: string;
  plaintextCode: string;
  cohortLabel: string;
  expiresAtIso: string;
}

interface FamilySummary {
  id: string;
  familyName: string;
  ownerUid: string;
  status: string;
  workspaceType: string;
  planTier: string;
  schemaVersion?: number;
  pilotInvitationId?: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface ChildActivityDoc {
  id: string;
  displayName: string;
  ageBand: string;
  status: string;
  policyVersion: number;
  instantLockActive: boolean;
  dailyTotalLimitMinutes: number;
  hasLegacyPinField: boolean;
  updatedAt?: Timestamp;
}

interface DeviceActivityDoc {
  id: string;
  deviceLabel: string;
  deviceName: string;
  childId: string;
  status: string;
  connectivity: string;
  batteryPercent: number;
  enforcedPolicyVersion: number;
  receivedPolicyVersion: number;
  permissions?: Record<string, string>;
  lastSeenAt?: Timestamp;
}

interface PairingSessionDoc {
  id: string;
  childId: string;
  childName: string;
  status: string;
  pairingProtocol: string;
  claimedDeviceId: string;
  expiresAt?: Timestamp;
  createdAt?: Timestamp;
}

interface AuditLogDoc {
  id: string;
  severity: string;
  action: string;
  actorType: string;
  details: string;
  createdAt?: Timestamp;
}

interface AdminOperationsConsoleProps {
  user: User | null;
  isPlatformAdmin: boolean;
  adminRole: PlatformAdminRole | null;
}

const PILOT_CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

function generateRandomPilotCode(): string {
  const bytes = new Uint8Array(12);
  window.crypto.getRandomValues(bytes);
  let raw = '';
  for (let i = 0; i < 12; i += 1) {
    raw += PILOT_CODE_ALPHABET[bytes[i] & 31];
  }
  return `FG31-${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}`;
}

function formatTs(ts?: Timestamp): string {
  if (!ts) return '—';
  try {
    return ts.toDate().toLocaleString(undefined, {
      month: 'short',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return '—';
  }
}

function csvEscape(value: unknown): string {
  const str = String(value ?? '');
  if (/[",\n\r]/.test(str)) return `"${str.replace(/"/g, '""')}"`;
  return str;
}

export const AdminOperationsConsole: React.FC<AdminOperationsConsoleProps> = ({
  user,
  isPlatformAdmin,
  adminRole,
}) => {
  const [activeTab, setActiveTab] = useState<AdminSubTab>('pilot_codes');
  const [toast, setToast] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  // Admin sign-in state (if not signed in yet)
  const [loginEmail, setLoginEmail] = useState('');
  const [loginPassword, setLoginPassword] = useState('');
  const [loginError, setLoginError] = useState<string | null>(null);
  const [loginBusy, setLoginBusy] = useState(false);

  // Pilot invitations state
  const [invitations, setInvitations] = useState<PilotInvitationDoc[]>([]);
  const [inviteFilter, setInviteFilter] = useState<'ALL' | 'AVAILABLE' | 'CLAIMED' | 'REVOKED' | 'EXPIRED'>('ALL');
  const [genCount, setGenCount] = useState<number>(1);
  const [genCohort, setGenCohort] = useState<string>('pilot-wave-1');
  const [genTtlDays, setGenTtlDays] = useState<number>(90);
  const [genBusy, setGenBusy] = useState(false);
  const [genError, setGenError] = useState<string | null>(null);
  const [newlyGenerated, setNewlyGenerated] = useState<GeneratedPilotCode[]>([]);
  const [retireBusyId, setRetireBusyId] = useState<string | null>(null);

  // User Activity Assist state
  const [families, setFamilies] = useState<FamilySummary[]>([]);
  const [familiesLoading, setFamiliesLoading] = useState(false);
  const [familySearch, setFamilySearch] = useState('');
  const [selectedFamilyId, setSelectedFamilyId] = useState<string | null>(null);
  const [activityLoading, setActivityLoading] = useState(false);
  const [activityError, setActivityError] = useState<string | null>(null);
  const [childrenDocs, setChildrenDocs] = useState<ChildActivityDoc[]>([]);
  const [deviceDocs, setDeviceDocs] = useState<DeviceActivityDoc[]>([]);
  const [pairingDocs, setPairingDocs] = useState<PairingSessionDoc[]>([]);
  const [auditDocs, setAuditDocs] = useState<AuditLogDoc[]>([]);

  const notify = (msg: string) => {
    setToast(msg);
    window.setTimeout(() => setToast(null), 4000);
  };

  const copyText = async (id: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedId(id);
      window.setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 2000);
    } catch {
      notify('Copy failed — please select and copy manually.');
    }
  };

  // Stream pilotInvitations when verified Platform Admin
  useEffect(() => {
    if (!user || !isPlatformAdmin) {
      setInvitations([]);
      return;
    }
    const unsub = onSnapshot(
      collection(db, 'pilotInvitations'),
      (snap) => {
        const list: PilotInvitationDoc[] = snap.docs
          .map((d) => {
            const data = d.data() as Record<string, unknown>;
            return {
              id: d.id,
              codeHash: String(data.codeHash || ''),
              claimProof: String(data.claimProof || ''),
              status: (data.status as PilotInvitationDoc['status']) || 'AVAILABLE',
              invitationVersion: Number(data.invitationVersion || 1),
              slotNumber: typeof data.slotNumber === 'number' ? data.slotNumber : undefined,
              cohortLabel: typeof data.cohortLabel === 'string' ? data.cohortLabel : 'pilot-wave-1',
              claimedByUid: String(data.claimedByUid || ''),
              claimedFamilyId: String(data.claimedFamilyId || ''),
              expiresAt: data.expiresAt as Timestamp | undefined,
              claimedAt: data.claimedAt as Timestamp | undefined,
              createdAt: data.createdAt as Timestamp | undefined,
              updatedAt: data.updatedAt as Timestamp | undefined,
            };
          })
          .sort((a, b) => (b.slotNumber ?? 0) - (a.slotNumber ?? 0));
        setInvitations(list);
      },
      (err) => {
        setGenError(err.message || 'Unable to stream pilotInvitations.');
        handleFirestoreError(err, OperationType.LIST, 'pilotInvitations');
      }
    );
    return () => unsub();
  }, [user, isPlatformAdmin]);

  // Stream families list for User Activity Assist
  useEffect(() => {
    if (!user || !isPlatformAdmin || activeTab !== 'activity_assist') return;
    setFamiliesLoading(true);
    const unsub = onSnapshot(
      query(collection(db, 'families'), limit(150)),
      (snap) => {
        const list: FamilySummary[] = snap.docs
          .map((d) => {
            const data = d.data() as Record<string, unknown>;
            return {
              id: d.id,
              familyName: String(data.familyName || data.name || 'Unnamed Family'),
              ownerUid: String(data.ownerUid || ''),
              status: String(data.status || 'ACTIVE'),
              workspaceType: String(data.workspaceType || 'LEGACY_V30'),
              planTier: String(data.planTier || 'FREE_STARTER'),
              schemaVersion: typeof data.schemaVersion === 'number' ? data.schemaVersion : undefined,
              pilotInvitationId: typeof data.pilotInvitationId === 'string' ? data.pilotInvitationId : '',
              createdAt: data.createdAt as Timestamp | undefined,
              updatedAt: data.updatedAt as Timestamp | undefined,
            };
          })
          .sort((a, b) => (b.updatedAt?.toMillis() ?? 0) - (a.updatedAt?.toMillis() ?? 0));
        setFamilies(list);
        setFamiliesLoading(false);
        if (!selectedFamilyId && list.length > 0) {
          setSelectedFamilyId(list[0].id);
        }
      },
      (err) => {
        setFamiliesLoading(false);
        setActivityError(err.message || 'Unable to load families list.');
      }
    );
    return () => unsub();
  }, [user, isPlatformAdmin, activeTab]);

  // Load selected family activity drilldown
  const loadFamilyActivity = async (familyId: string) => {
    setActivityLoading(true);
    setActivityError(null);
    try {
      const [childrenSnap, devicesSnap, pairingSnap, auditSnap] = await Promise.all([
        getDocs(query(collection(db, 'families', familyId, 'children'), limit(25))),
        getDocs(query(collection(db, 'families', familyId, 'devices'), limit(25))),
        getDocs(query(collection(db, 'families', familyId, 'pairingSessions'), limit(20))),
        getDocs(query(collection(db, 'families', familyId, 'auditLogs'), limit(30))),
      ]);

      setChildrenDocs(
        childrenSnap.docs.map((d) => {
          const data = d.data() as Record<string, unknown>;
          return {
            id: d.id,
            displayName: String(data.displayName || 'Child'),
            ageBand: String(data.ageBand || '9_TO_12'),
            status: String(data.status || 'ACTIVE'),
            policyVersion: Number(data.policyVersion || 1),
            instantLockActive: Boolean(data.instantLockActive),
            dailyTotalLimitMinutes: Number(data.dailyTotalLimitMinutes || 120),
            hasLegacyPinField: 'guardianPinHash' in data,
            updatedAt: data.updatedAt as Timestamp | undefined,
          };
        })
      );

      setDeviceDocs(
        devicesSnap.docs.map((d) => {
          const data = d.data() as Record<string, unknown>;
          return {
            id: d.id,
            deviceLabel: String(data.deviceLabel || data.deviceName || d.id),
            deviceName: String(data.deviceName || d.id),
            childId: String(data.childId || ''),
            status: String(data.status || 'ACTIVE'),
            connectivity: String(data.connectivity || 'UNKNOWN'),
            batteryPercent: Number(data.batteryPercent ?? -1),
            enforcedPolicyVersion: Number(data.enforcedPolicyVersion || 0),
            receivedPolicyVersion: Number(data.receivedPolicyVersion || 0),
            permissions: (data.permissions as Record<string, string> | undefined) || undefined,
            lastSeenAt: data.lastSeenAt as Timestamp | undefined,
          };
        })
      );

      setPairingDocs(
        pairingSnap.docs
          .map((d) => {
            const data = d.data() as Record<string, unknown>;
            return {
              id: d.id,
              childId: String(data.childId || ''),
              childName: String(data.childName || 'Child'),
              status: String(data.status || 'OPEN'),
              pairingProtocol: String(data.pairingProtocol || 'FGCHILD31'),
              claimedDeviceId: String(data.claimedDeviceId || ''),
              expiresAt: data.expiresAt as Timestamp | undefined,
              createdAt: data.createdAt as Timestamp | undefined,
            };
          })
          .sort((a, b) => (b.createdAt?.toMillis() ?? 0) - (a.createdAt?.toMillis() ?? 0))
      );

      setAuditDocs(
        auditSnap.docs
          .map((d) => {
            const data = d.data() as Record<string, unknown>;
            return {
              id: d.id,
              severity: String(data.severity || 'INFO'),
              action: String(data.action || 'EVENT'),
              actorType: String(data.actorType || 'SYSTEM'),
              details: String(data.details || ''),
              createdAt: data.createdAt as Timestamp | undefined,
            };
          })
          .sort((a, b) => (b.createdAt?.toMillis() ?? 0) - (a.createdAt?.toMillis() ?? 0))
      );
    } catch (err) {
      setActivityError(err instanceof Error ? err.message : 'Unable to load family activity.');
    } finally {
      setActivityLoading(false);
    }
  };

  useEffect(() => {
    if (activeTab === 'activity_assist' && selectedFamilyId && isPlatformAdmin) {
      void loadFamilyActivity(selectedFamilyId);
    }
  }, [activeTab, selectedFamilyId, isPlatformAdmin]);

  const inviteStats = useMemo(() => {
    const now = Date.now();
    let claimed = 0;
    let available = 0;
    let retired = 0;
    let maxSlot = 0;
    for (const inv of invitations) {
      if (typeof inv.slotNumber === 'number' && inv.slotNumber > maxSlot) {
        maxSlot = inv.slotNumber;
      }
      if (inv.status === 'CLAIMED') claimed += 1;
      else if (inv.status === 'REVOKED' || inv.status === 'EXPIRED') retired += 1;
      else if ((inv.expiresAt?.toMillis() ?? Infinity) < now) retired += 1;
      else available += 1;
    }
    const remainingCapacity = Math.max(0, PILOT_MAX_CUMULATIVE_SLOTS - invitations.length);
    return { total: invitations.length, claimed, available, retired, maxSlot, remainingCapacity };
  }, [invitations]);

  const filteredInvitations = useMemo(() => {
    if (inviteFilter === 'ALL') return invitations;
    const now = Date.now();
    return invitations.filter((inv) => {
      const expired =
        inv.status === 'EXPIRED' ||
        (inv.status === 'AVAILABLE' && (inv.expiresAt?.toMillis() ?? Infinity) < now);
      if (inviteFilter === 'EXPIRED') return expired;
      if (inviteFilter === 'AVAILABLE') return inv.status === 'AVAILABLE' && !expired;
      return inv.status === inviteFilter;
    });
  }, [invitations, inviteFilter]);

  const filteredFamilies = useMemo(() => {
    const q = familySearch.trim().toLowerCase();
    if (!q) return families;
    return families.filter(
      (f) =>
        f.id.toLowerCase().includes(q) ||
        f.familyName.toLowerCase().includes(q) ||
        f.ownerUid.toLowerCase().includes(q)
    );
  }, [families, familySearch]);

  const selectedFamily = useMemo(
    () => families.find((f) => f.id === selectedFamilyId) || null,
    [families, selectedFamilyId]
  );

  // Smart diagnostics alerts for selected family
  const activityDiagnostics = useMemo(() => {
    if (!selectedFamily) return [];
    const alerts: Array<{ level: 'error' | 'warn' | 'ok'; title: string; detail: string }> = [];
    const legacyChildren = childrenDocs.filter((c) => c.hasLegacyPinField);
    if (legacyChildren.length > 0) {
      alerts.push({
        level: 'warn',
        title: `Legacy v3.0 child schema detected (${legacyChildren.map((c) => c.displayName).join(', ')})`,
        detail:
          'Older v3.0 child documents still contain a legacy guardianPinHash field. Installing the updated v3.1 APK auto-migrates this field to guardianSecurity/{uid} on next Sync Now.',
      });
    }
    if (childrenDocs.length === 0) {
      alerts.push({
        level: 'error',
        title: 'No Child Profile documents exist in Firestore yet',
        detail:
          'Cloud QR pairing (FGCHILD31) requires an active child document under families/{familyId}/children/{childId}. Ask the parent to Sync Now or add a child profile.',
      });
    }
    const activeDevices = deviceDocs.filter((d) => d.status !== 'REVOKED');
    if (activeDevices.length === 0) {
      alerts.push({
        level: 'warn',
        title: 'No Child device currently bound to Cloud',
        detail:
          'Parent should generate a 15-min FGCHILD31 QR on the Devices tab and scan it in Child Mode on Phone B.',
      });
    } else {
      const degraded = activeDevices.filter((d) => {
        const p = d.permissions;
        if (!p) return false;
        return p.usageAccess !== 'GRANTED' || p.overlay !== 'GRANTED' || p.vpn !== 'GRANTED';
      });
      if (degraded.length > 0) {
        alerts.push({
          level: 'warn',
          title: `Android OS permissions degraded on ${degraded.length} child device(s)`,
          detail:
            'Guide the parent to re-enable Usage Access, Display Over Other Apps, and Local VPN Web Shield in Child Mode → Permissions.',
        });
      }
    }
    if (alerts.length === 0) {
      alerts.push({
        level: 'ok',
        title: 'Family workspace health looks good',
        detail: `${childrenDocs.length} child profile(s), ${activeDevices.length} active child device(s), and ${pairingDocs.length} recorded pairing session(s).`,
      });
    }
    return alerts;
  }, [selectedFamily, childrenDocs, deviceDocs, pairingDocs]);

  const handleGeneratePilotCodes = async () => {
    setGenError(null);
    const count = Math.max(1, Math.min(25, Math.min(genCount, inviteStats.remainingCapacity)));
    if (count < 1) {
      setGenError('All 100 cumulative pilot slots have already been provisioned.');
      return;
    }
    const ttlDays = Math.max(1, Math.min(365, genTtlDays));
    const cohort = genCohort.trim().slice(0, 40) || 'pilot-wave-1';

    // Collect already-used slot numbers so every new slot gets a unique 1..100 slotNumber
    const usedSlots = new Set<number>(
      invitations.map((i) => i.slotNumber).filter((n): n is number => typeof n === 'number')
    );
    const availableSlotNumbers: number[] = [];
    for (let s = 1; s <= PILOT_MAX_CUMULATIVE_SLOTS && availableSlotNumbers.length < count; s += 1) {
      if (!usedSlots.has(s)) availableSlotNumbers.push(s);
    }
    if (availableSlotNumbers.length === 0) {
      setGenError('No unused slot numbers remaining within the 1..100 pilot cap.');
      return;
    }

    setGenBusy(true);
    try {
      const expiresDate = new Date(Date.now() + ttlDays * 24 * 60 * 60 * 1000);
      const expiresTs = Timestamp.fromDate(expiresDate);
      const expiresAtIso = expiresDate.toISOString();
      const createdBatch: GeneratedPilotCode[] = [];

      for (const slotNumber of availableSlotNumbers) {
        const plaintextCode = generateRandomPilotCode();
        const codeHash = await computePilotInviteHash(plaintextCode);
        const docId = await derivePilotInviteDocId(plaintextCode);

        await setDoc(doc(db, 'pilotInvitations', docId), {
          codeHash,
          claimProof: '',
          status: 'AVAILABLE',
          invitationVersion: 1,
          slotNumber,
          cohortLabel: cohort,
          claimedByUid: '',
          claimedFamilyId: '',
          expiresAt: expiresTs,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        createdBatch.push({
          slotNumber,
          docId,
          plaintextCode,
          cohortLabel: cohort,
          expiresAtIso,
        });
      }

      setNewlyGenerated((prev) => [...createdBatch, ...prev]);
      notify(`Generated & seeded ${createdBatch.length} single-use Pilot Invitation Code(s)!`);
    } catch (err) {
      setGenError(
        err instanceof Error
          ? err.message
          : 'Failed to generate pilot code. Verify your email is confirmed and Admin rules are deployed.'
      );
    } finally {
      setGenBusy(false);
    }
  };

  const handleRetireInvite = async (inv: PilotInvitationDoc, target: 'REVOKED' | 'EXPIRED') => {
    setRetireBusyId(inv.id);
    try {
      await updateDoc(doc(db, 'pilotInvitations', inv.id), {
        status: target,
        updatedAt: serverTimestamp(),
      });
      notify(`Slot #${inv.slotNumber ?? '—'} marked ${target}.`);
    } catch (err) {
      setGenError(err instanceof Error ? err.message : 'Unable to update invitation.');
    } finally {
      setRetireBusyId(null);
    }
  };

  const handleDownloadGeneratedCsv = () => {
    if (newlyGenerated.length === 0) return;
    const rows = [
      'slotNumber,docId,plaintextCode,cohortLabel,expiresAtIso',
      ...newlyGenerated.map((g) =>
        [g.slotNumber, g.docId, g.plaintextCode, g.cohortLabel, g.expiresAtIso]
          .map(csvEscape)
          .join(',')
      ),
    ].join('\n');
    const blob = new Blob([`${rows}\n`], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `familyguard-v3.1-pilot-codes-${new Date().toISOString().slice(0, 10)}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleGoogleSignIn = async () => {
    setLoginBusy(true);
    setLoginError(null);
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (err) {
      setLoginError(err instanceof Error ? err.message : 'Google sign-in failed.');
    } finally {
      setLoginBusy(false);
    }
  };

  const handleEmailSignIn = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoginBusy(true);
    setLoginError(null);
    try {
      await signInWithEmailAndPassword(auth, loginEmail.trim(), loginPassword);
    } catch (err) {
      setLoginError(err instanceof Error ? err.message : 'Email sign-in failed.');
    } finally {
      setLoginBusy(false);
    }
  };

  if (!user) {
    return (
      <section className="max-w-lg mx-auto rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
        <div className="space-y-1">
          <div className="inline-flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-indigo-400">
            <Shield className="w-4 h-4" />
            <span>Platform Admin Sign-In</span>
          </div>
          <h1 className="text-xl font-bold text-white">Sign in to open the Admin Console</h1>
          <p className="text-xs text-slate-400 leading-relaxed">
            Generate single-use 100-family Pilot Invitation Codes, inspect enrolled family activity, diagnose child pairing QR issues, and triage support tickets.
          </p>
        </div>

        <button
          type="button"
          disabled={loginBusy}
          onClick={() => void handleGoogleSignIn()}
          className="w-full py-2.5 px-4 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold transition-colors cursor-pointer disabled:opacity-50"
        >
          {loginBusy ? 'Signing in...' : 'Sign In with Google (Admin)'}
        </button>

        <div className="relative flex items-center py-1">
          <div className="flex-grow border-t border-slate-800" />
          <span className="px-3 text-[11px] uppercase tracking-wider text-slate-500">Or Email &amp; Password</span>
          <div className="flex-grow border-t border-slate-800" />
        </div>

        <form onSubmit={(e) => void handleEmailSignIn(e)} className="space-y-3">
          <input
            type="email"
            required
            placeholder="Admin email"
            value={loginEmail}
            onChange={(e) => setLoginEmail(e.target.value)}
            className="w-full rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-sm text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
          />
          <input
            type="password"
            required
            placeholder="Password"
            value={loginPassword}
            onChange={(e) => setLoginPassword(e.target.value)}
            className="w-full rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-sm text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
          />
          <button
            type="submit"
            disabled={loginBusy}
            className="w-full py-2.5 px-4 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold transition-colors cursor-pointer disabled:opacity-50"
          >
            {loginBusy ? 'Signing in...' : 'Sign In'}
          </button>
        </form>

        {loginError && (
          <div className="rounded-lg bg-red-950/50 border border-red-800/70 px-3 py-2 text-xs text-red-200">
            {loginError}
          </div>
        )}
      </section>
    );
  }

  if (!isPlatformAdmin) {
    return (
      <section className="max-w-2xl mx-auto rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
        <div className="flex items-center gap-2 text-amber-300 font-semibold text-sm">
          <ShieldAlert className="w-4 h-4 shrink-0" />
          <span>Verified Platform Admin Access Required</span>
        </div>
        <p className="text-xs text-slate-300 leading-relaxed">
          Signed in as <span className="font-mono text-white">{user.email}</span> (Email Verified:{' '}
          <strong className={user.emailVerified ? 'text-emerald-400' : 'text-amber-300'}>
            {user.emailVerified ? 'YES' : 'NO'}
          </strong>
          ). To access the Admin Console, sign in with the verified platform owner account or add your UID to Firestore{' '}
          <span className="font-mono text-slate-100">platformAdmin/{user.uid}</span> with{' '}
          <span className="font-mono text-slate-100">{`{"active": true, "role": "PLATFORM_OWNER"}`}</span>.
        </p>
        <div className="flex items-center justify-between gap-3 rounded-lg bg-slate-950 border border-slate-800 px-3.5 py-2.5 text-xs">
          <span className="font-mono text-slate-300 truncate">UID: {user.uid}</span>
          <button
            type="button"
            onClick={() => void copyText('uid', user.uid)}
            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-slate-100 font-medium cursor-pointer shrink-0"
          >
            {copiedId === 'uid' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
            <span>{copiedId === 'uid' ? 'Copied' : 'Copy UID'}</span>
          </button>
        </div>
      </section>
    );
  }

  return (
    <div className="space-y-6">
      {toast && (
        <div className="fixed bottom-5 right-5 z-50 rounded-lg bg-slate-900 border border-emerald-500/40 px-4 py-3 text-xs font-medium text-emerald-300 shadow-xl flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4 shrink-0" />
          <span>{toast}</span>
        </div>
      )}

      {/* Admin Header & Sub-Navigation */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
            <span className="font-semibold text-indigo-400">Platform Admin</span>
            <span aria-hidden="true">·</span>
            <span className="text-emerald-400">
              {adminRole === 'PLATFORM_OWNER' ? 'Platform Owner' : 'Support Admin'}
            </span>
            <span aria-hidden="true">·</span>
            <span className="font-mono text-slate-300">{user.email}</span>
          </div>
          <h1 className="text-xl font-bold tracking-tight text-white">
            Pilot Code Generator, User Activity Assist &amp; Support Triage
          </h1>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setActiveTab('pilot_codes')}
            className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
              activeTab === 'pilot_codes'
                ? 'bg-indigo-600 text-white'
                : 'bg-slate-950 border border-slate-800 text-slate-300 hover:bg-slate-800'
            }`}
          >
            <Ticket className="w-3.5 h-3.5" />
            <span>Pilot Code Generator ({inviteStats.total}/100)</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('activity_assist')}
            className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
              activeTab === 'activity_assist'
                ? 'bg-indigo-600 text-white'
                : 'bg-slate-950 border border-slate-800 text-slate-300 hover:bg-slate-800'
            }`}
          >
            <Activity className="w-3.5 h-3.5" />
            <span>User Activity Assist</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('support_triage')}
            className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
              activeTab === 'support_triage'
                ? 'bg-indigo-600 text-white'
                : 'bg-slate-950 border border-slate-800 text-slate-300 hover:bg-slate-800'
            }`}
          >
            <MessageSquare className="w-3.5 h-3.5" />
            <span>Feedback &amp; Diagnostics</span>
          </button>
        </div>
      </section>

      {/* SUB-TAB 1: PILOT CODE GENERATOR & 100-SLOT INVENTORY */}
      {activeTab === 'pilot_codes' && (
        <div className="space-y-6">
          {/* KPIs */}
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Provisioned Slots</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-white">
                {inviteStats.total} / {PILOT_MAX_CUMULATIVE_SLOTS}
              </div>
              <div className="text-xs text-slate-500">
                {inviteStats.remainingCapacity} remaining to mint
              </div>
            </div>
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Available (Unclaimed)</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-indigo-300">
                {inviteStats.available}
              </div>
              <div className="text-xs text-slate-500">Ready for Parent registration</div>
            </div>
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Claimed Families</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-emerald-400">
                {inviteStats.claimed}
              </div>
              <div className="text-xs text-slate-500">Single-use · non-reusable</div>
            </div>
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Retired (Revoked / Expired)</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-slate-400">
                {inviteStats.retired}
              </div>
              <div className="text-xs text-slate-500">Terminal status</div>
            </div>
          </div>

          {/* Generator Form */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h2 className="text-sm font-bold text-white flex items-center gap-2">
                  <KeyRound className="w-4 h-4 text-indigo-400" />
                  <span>Generate Single-Use Pilot Invitation Codes (FG31-XXXX-XXXX-XXXX)</span>
                </h2>
                <p className="text-xs text-slate-400 mt-0.5">
                  Codes are generated locally in your browser with cryptographic randomness. Only the SHA-256 hash is saved to Firestore <span className="font-mono">pilotInvitations</span>—copy or export the plaintext codes below immediately after generating.
                </p>
              </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-4 gap-3 items-end">
              <div>
                <label className="block text-xs font-medium text-slate-400 mb-1">
                  Codes to Generate (1–25)
                </label>
                <input
                  type="number"
                  min={1}
                  max={Math.max(1, Math.min(25, inviteStats.remainingCapacity))}
                  value={genCount}
                  onChange={(e) => setGenCount(Number(e.target.value) || 1)}
                  className="w-full rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-sm text-white font-mono focus:outline-none focus:border-indigo-500"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-400 mb-1">
                  Cohort Label
                </label>
                <input
                  type="text"
                  maxLength={40}
                  value={genCohort}
                  onChange={(e) => setGenCohort(e.target.value)}
                  placeholder="pilot-wave-1"
                  className="w-full rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-sm text-white focus:outline-none focus:border-indigo-500"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-400 mb-1">
                  Valid For (Days)
                </label>
                <input
                  type="number"
                  min={1}
                  max={365}
                  value={genTtlDays}
                  onChange={(e) => setGenTtlDays(Number(e.target.value) || 90)}
                  className="w-full rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-sm text-white font-mono focus:outline-none focus:border-indigo-500"
                />
              </div>
              <button
                type="button"
                disabled={genBusy || inviteStats.remainingCapacity <= 0}
                onClick={() => void handleGeneratePilotCodes()}
                className="inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-semibold transition-colors cursor-pointer disabled:opacity-50"
              >
                <Plus className="w-4 h-4" />
                <span>{genBusy ? 'Generating...' : 'Generate Pilot Code(s)'}</span>
              </button>
            </div>

            {genError && (
              <div className="rounded-lg bg-red-950/50 border border-red-800/70 px-3.5 py-2.5 text-xs text-red-200">
                {genError}
              </div>
            )}

            {/* Newly Generated One-Time Plaintext Codes */}
            {newlyGenerated.length > 0 && (
              <div className="rounded-xl bg-emerald-950/30 border border-emerald-700/50 p-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="space-y-0.5">
                    <div className="text-xs font-bold text-emerald-300 flex items-center gap-1.5">
                      <CheckCircle2 className="w-4 h-4" />
                      <span>Newly Generated Plaintext Codes (Copy or Export Now — Not Stored in Firestore)</span>
                    </div>
                    <p className="text-[11px] text-emerald-200/80">
                      Share one code per new parent family. They enter it in the Android Parent app under Devices → Guardian Cloud Account → Pilot Invitation Code.
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={handleDownloadGeneratedCsv}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Download CSV ({newlyGenerated.length})</span>
                  </button>
                </div>

                <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
                  {newlyGenerated.map((item) => (
                    <div
                      key={item.docId}
                      className="flex items-center justify-between gap-2 rounded-lg bg-slate-950 border border-slate-800 px-3 py-2"
                    >
                      <div>
                        <div className="text-sm font-mono font-bold text-white tracking-wide">
                          {item.plaintextCode}
                        </div>
                        <div className="text-[11px] text-slate-400">
                          Slot #{String(item.slotNumber).padStart(3, '0')} · {item.cohortLabel} · Expires {item.expiresAtIso.slice(0, 10)}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => void copyText(item.docId, item.plaintextCode)}
                        className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer shrink-0"
                      >
                        {copiedId === item.docId ? (
                          <>
                            <Check className="w-3.5 h-3.5" />
                            <span>Copied</span>
                          </>
                        ) : (
                          <>
                            <Copy className="w-3.5 h-3.5" />
                            <span>Copy</span>
                          </>
                        )}
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </section>

          {/* Existing Hashed Slot Registry */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white">Live Pilot Invitation Registry</h3>
                <p className="text-xs text-slate-400">
                  Real-time view of all hash-only pilot slots in Firestore.
                </p>
              </div>
              <div className="flex items-center gap-1 p-1 bg-slate-950 border border-slate-800 rounded-lg">
                {(['ALL', 'AVAILABLE', 'CLAIMED', 'REVOKED', 'EXPIRED'] as const).map((st) => (
                  <button
                    key={st}
                    type="button"
                    onClick={() => setInviteFilter(st)}
                    className={`px-2.5 py-1 rounded text-xs font-medium cursor-pointer ${
                      inviteFilter === st ? 'bg-slate-800 text-white' : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {st}
                  </button>
                ))}
              </div>
            </div>

            {filteredInvitations.length === 0 ? (
              <div className="py-10 text-center text-xs text-slate-500 border-t border-slate-800">
                No pilot invitation records match this filter yet. Use the generator above to mint your first codes.
              </div>
            ) : (
              <div className="overflow-x-auto border-t border-slate-800">
                <table className="w-full text-left text-xs">
                  <thead className="text-slate-400 border-b border-slate-800">
                    <tr>
                      <th className="py-2.5 pr-3 font-medium">Slot</th>
                      <th className="py-2.5 px-3 font-medium">Doc ID</th>
                      <th className="py-2.5 px-3 font-medium">Cohort</th>
                      <th className="py-2.5 px-3 font-medium">Status</th>
                      <th className="py-2.5 px-3 font-medium">Claimed Family</th>
                      <th className="py-2.5 px-3 font-medium">Expires</th>
                      <th className="py-2.5 pl-3 font-medium text-right">Action</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/80">
                    {filteredInvitations.map((inv) => {
                      const isExpired =
                        inv.status === 'EXPIRED' ||
                        (inv.status === 'AVAILABLE' &&
                          (inv.expiresAt?.toMillis() ?? Infinity) < Date.now());
                      const displayStatus = isExpired ? 'EXPIRED' : inv.status;
                      return (
                        <tr key={inv.id} className="hover:bg-slate-800/30">
                          <td className="py-2.5 pr-3 font-mono text-slate-300">
                            {typeof inv.slotNumber === 'number' ? `#${String(inv.slotNumber).padStart(3, '0')}` : '—'}
                          </td>
                          <td className="py-2.5 px-3 font-mono text-slate-200">{inv.id}</td>
                          <td className="py-2.5 px-3 text-slate-400">{inv.cohortLabel || 'pilot-wave-1'}</td>
                          <td className="py-2.5 px-3 font-mono font-semibold">
                            <span
                              className={
                                displayStatus === 'CLAIMED'
                                  ? 'text-emerald-400'
                                  : displayStatus === 'AVAILABLE'
                                  ? 'text-indigo-300'
                                  : 'text-slate-500'
                              }
                            >
                              {displayStatus}
                            </span>
                          </td>
                          <td className="py-2.5 px-3 font-mono text-slate-400">{inv.claimedFamilyId || '—'}</td>
                          <td className="py-2.5 px-3 font-mono text-slate-400">{formatTs(inv.expiresAt)}</td>
                          <td className="py-2.5 pl-3 text-right">
                            {inv.status === 'AVAILABLE' ? (
                              <div className="inline-flex items-center gap-1.5">
                                {isExpired && (
                                  <button
                                    type="button"
                                    disabled={retireBusyId === inv.id}
                                    onClick={() => void handleRetireInvite(inv, 'EXPIRED')}
                                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs cursor-pointer"
                                  >
                                    <Clock className="w-3 h-3" />
                                    <span>Expire</span>
                                  </button>
                                )}
                                <button
                                  type="button"
                                  disabled={retireBusyId === inv.id}
                                  onClick={() => void handleRetireInvite(inv, 'REVOKED')}
                                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-red-600/20 hover:bg-red-600 text-red-300 hover:text-white border border-red-500/30 text-xs cursor-pointer"
                                >
                                  <Trash2 className="w-3 h-3" />
                                  <span>Revoke</span>
                                </button>
                              </div>
                            ) : (
                              <span className="text-slate-600">Terminal</span>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}

      {/* SUB-TAB 2: USER ACTIVITY ASSIST */}
      {activeTab === 'activity_assist' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* Left column: Families Directory */}
          <section className="lg:col-span-4 rounded-xl bg-slate-900 border border-slate-800 p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold text-white flex items-center gap-2">
                <Users className="w-4 h-4 text-indigo-400" />
                <span>Enrolled Families ({families.length})</span>
              </h2>
            </div>

            <div className="relative">
              <Search className="w-3.5 h-3.5 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                value={familySearch}
                onChange={(e) => setFamilySearch(e.target.value)}
                placeholder="Search family name, ID, or owner UID..."
                className="w-full rounded-lg bg-slate-950 border border-slate-800 pl-8 pr-3 py-2 text-xs text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
              />
            </div>

            {familiesLoading ? (
              <div className="py-8 text-center text-xs text-slate-400">Loading families...</div>
            ) : filteredFamilies.length === 0 ? (
              <div className="py-8 text-center text-xs text-slate-500">No matching families found.</div>
            ) : (
              <div className="space-y-2 max-h-[620px] overflow-y-auto pr-1">
                {filteredFamilies.map((fam) => {
                  const selected = fam.id === selectedFamilyId;
                  return (
                    <button
                      key={fam.id}
                      type="button"
                      onClick={() => setSelectedFamilyId(fam.id)}
                      className={`w-full text-left rounded-lg border p-3 transition-colors cursor-pointer space-y-1 ${
                        selected
                          ? 'bg-indigo-600/20 border-indigo-500/60'
                          : 'bg-slate-950 border-slate-800 hover:border-slate-700'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-xs font-bold text-white truncate">{fam.familyName}</span>
                        <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-slate-800 text-slate-300">
                          {fam.workspaceType}
                        </span>
                      </div>
                      <div className="text-[11px] font-mono text-slate-400 truncate">{fam.id}</div>
                      <div className="text-[10px] text-slate-500 flex items-center justify-between">
                        <span>Status: {fam.status}</span>
                        <span>Updated {formatTs(fam.updatedAt)}</span>
                      </div>
                    </button>
                  );
                })}
              </div>
            )}
          </section>

          {/* Right column: Selected Family Activity & Diagnostics Assist */}
          <section className="lg:col-span-8 space-y-4">
            <LiveAuthDiagnosticCard
              familyId={selectedFamily?.id}
              familyName={selectedFamily?.familyName}
              compact
            />
            {!selectedFamily ? (
              <div className="rounded-xl bg-slate-900 border border-slate-800 p-10 text-center text-xs text-slate-400">
                Select a family on the left to inspect child profiles, paired devices, pairing QR sessions, and recent audit activity.
              </div>
            ) : (
              <>
                {/* Family Overview & Refresh */}
                <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-3">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <h3 className="text-base font-bold text-white">{selectedFamily.familyName}</h3>
                      <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400 font-mono mt-0.5">
                        <span>{selectedFamily.id}</span>
                        <span>·</span>
                        <span>Owner UID: {selectedFamily.ownerUid.slice(0, 14)}…</span>
                        <span>·</span>
                        <span>Schema v{selectedFamily.schemaVersion ?? 3}</span>
                      </div>
                    </div>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => void copyText('famId', selectedFamily.id)}
                        className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs cursor-pointer"
                      >
                        {copiedId === 'famId' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                        <span>Copy Family ID</span>
                      </button>
                      <button
                        type="button"
                        disabled={activityLoading}
                        onClick={() => void loadFamilyActivity(selectedFamily.id)}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer disabled:opacity-50"
                      >
                        <RefreshCw className={`w-3.5 h-3.5 ${activityLoading ? 'animate-spin' : ''}`} />
                        <span>Refresh Activity</span>
                      </button>
                    </div>
                  </div>

                  {activityError && (
                    <div className="rounded-lg bg-red-950/50 border border-red-800/70 px-3 py-2 text-xs text-red-200">
                      {activityError}
                    </div>
                  )}

                  {/* Automated Diagnostics Assist Cards */}
                  <div className="space-y-2">
                    {activityDiagnostics.map((diag, idx) => (
                      <div
                        key={idx}
                        className={`rounded-lg border px-3.5 py-2.5 text-xs space-y-0.5 ${
                          diag.level === 'error'
                            ? 'bg-red-950/40 border-red-700/60 text-red-200'
                            : diag.level === 'warn'
                            ? 'bg-amber-950/40 border-amber-700/60 text-amber-200'
                            : 'bg-emerald-950/30 border-emerald-700/50 text-emerald-200'
                        }`}
                      >
                        <div className="font-semibold flex items-center gap-1.5">
                          {diag.level === 'ok' ? (
                            <CheckCircle2 className="w-3.5 h-3.5 shrink-0" />
                          ) : (
                            <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
                          )}
                          <span>{diag.title}</span>
                        </div>
                        <p className="opacity-90 pl-5">{diag.detail}</p>
                      </div>
                    ))}
                  </div>
                </div>

                {/* Children & Devices Grid */}
                <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                  {/* Children */}
                  <div className="rounded-xl bg-slate-900 border border-slate-800 p-4 space-y-3">
                    <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300">
                      Child Profiles ({childrenDocs.length})
                    </h4>
                    {childrenDocs.length === 0 ? (
                      <p className="text-xs text-slate-500">No child profiles recorded in Firestore.</p>
                    ) : (
                      <div className="space-y-2">
                        {childrenDocs.map((c) => (
                          <div key={c.id} className="rounded-lg bg-slate-950 border border-slate-800 p-3 space-y-1 text-xs">
                            <div className="flex items-center justify-between">
                              <span className="font-bold text-white">{c.displayName}</span>
                              <span className="font-mono text-[11px] text-indigo-300">Policy v{c.policyVersion}</span>
                            </div>
                            <div className="text-[11px] text-slate-400 font-mono">{c.id}</div>
                            <div className="text-[11px] text-slate-400">
                              Band: {c.ageBand} · Limit: {c.dailyTotalLimitMinutes}m · Lock:{' '}
                              <span className={c.instantLockActive ? 'text-red-400 font-semibold' : 'text-emerald-400'}>
                                {c.instantLockActive ? 'LOCKED' : 'Normal'}
                              </span>
                            </div>
                            {c.hasLegacyPinField && (
                              <div className="text-[11px] text-amber-300 font-medium">
                                ⚠ Legacy v3.0 guardianPinHash present
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Paired Devices */}
                  <div className="rounded-xl bg-slate-900 border border-slate-800 p-4 space-y-3">
                    <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300 flex items-center gap-1.5">
                      <Smartphone className="w-3.5 h-3.5 text-indigo-400" />
                      <span>Paired Child Devices ({deviceDocs.length})</span>
                    </h4>
                    {deviceDocs.length === 0 ? (
                      <p className="text-xs text-slate-500">No child devices bound yet.</p>
                    ) : (
                      <div className="space-y-2">
                        {deviceDocs.map((d) => (
                          <div key={d.id} className="rounded-lg bg-slate-950 border border-slate-800 p-3 space-y-1 text-xs">
                            <div className="flex items-center justify-between">
                              <span className="font-bold text-white">{d.deviceLabel}</span>
                              <span className={`font-mono text-[11px] ${d.status === 'REVOKED' ? 'text-red-400' : 'text-emerald-400'}`}>
                                {d.status}
                              </span>
                            </div>
                            <div className="text-[11px] text-slate-400">
                              {d.connectivity} · Enforced v{d.enforcedPolicyVersion} (Recv v{d.receivedPolicyVersion}) · Battery {d.batteryPercent >= 0 ? `${d.batteryPercent}%` : '—'}
                            </div>
                            {d.permissions && (
                              <div className="text-[10px] font-mono text-slate-400">
                                Usage:{d.permissions.usageAccess} · Overlay:{d.permissions.overlay} · VPN:{d.permissions.vpn} · Batt:{d.permissions.batteryOptimization}
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </div>

                {/* Pairing QR Sessions */}
                <div className="rounded-xl bg-slate-900 border border-slate-800 p-4 space-y-3">
                  <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300 flex items-center gap-1.5">
                    <QrCode className="w-3.5 h-3.5 text-indigo-400" />
                    <span>Recent FGCHILD31 Pairing QR Sessions ({pairingDocs.length})</span>
                  </h4>
                  {pairingDocs.length === 0 ? (
                    <p className="text-xs text-slate-500">No Cloud pairing QR sessions recorded for this family yet.</p>
                  ) : (
                    <div className="overflow-x-auto">
                      <table className="w-full text-left text-xs">
                        <thead className="text-slate-400 border-b border-slate-800">
                          <tr>
                            <th className="py-2 pr-3 font-medium">Child</th>
                            <th className="py-2 px-3 font-medium">Protocol</th>
                            <th className="py-2 px-3 font-medium">Status</th>
                            <th className="py-2 px-3 font-medium">Created</th>
                            <th className="py-2 pl-3 font-medium">Expires</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-800/80">
                          {pairingDocs.slice(0, 8).map((p) => (
                            <tr key={p.id}>
                              <td className="py-2 pr-3 text-white">{p.childName}</td>
                              <td className="py-2 px-3 font-mono text-slate-300">{p.pairingProtocol}</td>
                              <td className="py-2 px-3 font-mono font-semibold text-indigo-300">{p.status}</td>
                              <td className="py-2 px-3 font-mono text-slate-400">{formatTs(p.createdAt)}</td>
                              <td className="py-2 pl-3 font-mono text-slate-400">{formatTs(p.expiresAt)}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </div>

                {/* Recent Audit Activity */}
                <div className="rounded-xl bg-slate-900 border border-slate-800 p-4 space-y-3">
                  <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300 flex items-center gap-1.5">
                    <FileSpreadsheet className="w-3.5 h-3.5 text-indigo-400" />
                    <span>Recent Family Activity &amp; Audit Trail ({auditDocs.length})</span>
                  </h4>
                  {auditDocs.length === 0 ? (
                    <p className="text-xs text-slate-500">No audit events recorded for this family yet.</p>
                  ) : (
                    <div className="space-y-2 max-h-64 overflow-y-auto pr-1">
                      {auditDocs.slice(0, 15).map((a) => (
                        <div key={a.id} className="rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-xs space-y-0.5">
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-mono font-semibold text-indigo-300">
                              {a.severity} · {a.action} ({a.actorType})
                            </span>
                            <span className="font-mono text-[11px] text-slate-500">{formatTs(a.createdAt)}</span>
                          </div>
                          <p className="text-slate-300">{a.details}</p>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </>
            )}
          </section>
        </div>
      )}

      {/* SUB-TAB 3: SUPPORT FEEDBACK & DIAGNOSTICS TRIAGE */}
      {activeTab === 'support_triage' && (
        <SupportTriageConsole user={user} isPlatformAdmin={isPlatformAdmin} adminRole={adminRole} />
      )}
    </div>
  );
};
