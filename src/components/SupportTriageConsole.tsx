/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Support Feedback Triage & 100-Family Pilot Invitation Console (FR-02, FR-13).
 */
import React, { useEffect, useMemo, useState } from 'react';
import { User } from 'firebase/auth';
import {
  Timestamp,
  collection,
  collectionGroup,
  doc,
  getDocs,
  onSnapshot,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';
import {
  Check,
  CheckCircle2,
  Copy,
  Download,
  FileSpreadsheet,
  KeyRound,
  MessageSquare,
  Plus,
  RefreshCw,
  Search,
  Shield,
  ShieldAlert,
  Ticket,
  Trash2,
  X,
} from 'lucide-react';
import {
  OperationType,
  SanitizedDiagnosticPayload,
  computePilotInviteHash,
  db,
  derivePilotInviteDocId,
  generatePilotInviteCode,
  handleFirestoreError,
  sanitizeFirestoreId,
} from '../firebase';

type FeedbackCategory =
  | 'BUG_REPORT'
  | 'FEATURE_REQUEST'
  | 'USABILITY'
  | 'PERFORMANCE'
  | 'DEVICE_COMPATIBILITY'
  | 'GENERAL_FEEDBACK';

type FeedbackStatus =
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'PLANNED'
  | 'IN_PROGRESS'
  | 'RESOLVED'
  | 'CLOSED';

interface FeedbackRecord {
  id: string;
  familyId: string;
  ownerUid: string;
  submittedByUid: string;
  category: FeedbackCategory;
  description: string;
  appVersion: string;
  buildNumber: string;
  platform: 'ANDROID_PARENT' | 'WEB_CONSOLE';
  osVersion: string;
  deviceModelCoarse?: string;
  diagnosticsOptIn: boolean;
  diagnosticReportId?: string;
  status: FeedbackStatus;
  triageNote?: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface DiagnosticReportRecord {
  id: string;
  familyId: string;
  ownerUid: string;
  submittedByUid: string;
  feedbackId: string;
  consentVersion: string;
  dataCategories: string[];
  sanitizedPayload: SanitizedDiagnosticPayload;
  retentionUntil?: Timestamp;
  deletionStatus: 'ACTIVE' | 'PENDING_DELETION' | 'DELETED';
  createdAt?: Timestamp;
}

interface PilotInvitationRecord {
  id: string;
  codeHash: string;
  claimProof: string;
  status: 'AVAILABLE' | 'CLAIMED' | 'REVOKED' | 'EXPIRED';
  invitationVersion: number;
  cohortLabel?: string;
  claimedByUid: string;
  claimedFamilyId: string;
  expiresAt?: Timestamp;
  claimedAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface NewlyMintedCode {
  docId: string;
  plaintextCode: string;
  cohortLabel: string;
  expiresAtIso: string;
}

interface SupportTriageConsoleProps {
  user: User | null;
  isPlatformAdmin: boolean;
}

const PILOT_MAX_SLOTS = 100;

const FEEDBACK_CATEGORIES: FeedbackCategory[] = [
  'BUG_REPORT',
  'FEATURE_REQUEST',
  'USABILITY',
  'PERFORMANCE',
  'DEVICE_COMPATIBILITY',
  'GENERAL_FEEDBACK',
];

const FEEDBACK_STATUSES: FeedbackStatus[] = [
  'SUBMITTED',
  'UNDER_REVIEW',
  'PLANNED',
  'IN_PROGRESS',
  'RESOLVED',
  'CLOSED',
];

function formatCategoryLabel(cat: string): string {
  return cat
    .toLowerCase()
    .split('_')
    .map((w) => w.charAt(0).toUpperCase() + w.slice(1))
    .join(' ');
}

function formatDate(ts?: Timestamp): string {
  if (!ts) return 'Just now';
  try {
    return ts.toDate().toLocaleString(undefined, {
      year: 'numeric',
      month: 'short',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return 'Recent';
  }
}

function statusTextColor(status: FeedbackStatus): string {
  switch (status) {
    case 'RESOLVED':
    case 'CLOSED':
      return 'text-emerald-400';
    case 'IN_PROGRESS':
    case 'PLANNED':
      return 'text-indigo-300';
    case 'UNDER_REVIEW':
      return 'text-amber-300';
    default:
      return 'text-slate-200';
  }
}

function csvEscape(value: unknown): string {
  const str = String(value ?? '');
  if (/[",\n\r]/.test(str)) {
    return `"${str.replace(/"/g, '""')}"`;
  }
  return str;
}

export const SupportTriageConsole: React.FC<SupportTriageConsoleProps> = ({
  user,
  isPlatformAdmin,
}) => {
  const [subTab, setSubTab] = useState<'feedback' | 'invitations'>('feedback');
  const [feedbackItems, setFeedbackItems] = useState<FeedbackRecord[]>([]);
  const [diagnosticReports, setDiagnosticReports] = useState<DiagnosticReportRecord[]>([]);
  const [invitations, setInvitations] = useState<PilotInvitationRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  // Feedback Filters
  const [searchText, setSearchText] = useState('');
  const [categoryFilter, setCategoryFilter] = useState<'ALL' | FeedbackCategory>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | FeedbackStatus>('ALL');
  const [versionFilter, setVersionFilter] = useState<string>('ALL');
  const [dateWindowDays, setDateWindowDays] = useState<'ALL' | '7' | '30' | '90'>('ALL');
  const [selectedFeedbackId, setSelectedFeedbackId] = useState<string | null>(null);
  const [triageStatusDraft, setTriageStatusDraft] = useState<FeedbackStatus>('UNDER_REVIEW');
  const [triageNoteDraft, setTriageNoteDraft] = useState('');

  // Pilot Invitations Generation
  const [batchCount, setBatchCount] = useState<number>(5);
  const [cohortLabel, setCohortLabel] = useState<string>('pilot-wave-1');
  const [expiryDays, setExpiryDays] = useState<number>(30);
  const [mintedCodes, setMintedCodes] = useState<NewlyMintedCode[]>([]);
  const [inviteStatusFilter, setInviteStatusFilter] = useState<
    'ALL' | 'AVAILABLE' | 'CLAIMED' | 'REVOKED' | 'EXPIRED'
  >('ALL');
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const notify = (message: string) => {
    setToast(message);
    setTimeout(() => setToast((cur) => (cur === message ? null : cur)), 3200);
  };

  useEffect(() => {
    if (!user || !isPlatformAdmin) {
      setLoading(false);
      return;
    }

    setLoading(true);
    setLoadError(null);

    const unsubFeedback = onSnapshot(
      collectionGroup(db, 'feedback'),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<FeedbackRecord, 'id'>),
          }))
          .sort((a, b) => (b.createdAt?.toMillis() ?? 0) - (a.createdAt?.toMillis() ?? 0));
        setFeedbackItems(list);
        setLoading(false);
      },
      (err) => {
        setLoadError(err.message || 'Unable to stream cross-family feedback collection group.');
        setLoading(false);
      }
    );

    const unsubDiagnostics = onSnapshot(
      collectionGroup(db, 'diagnosticReports'),
      (snap) => {
        const list = snap.docs.map((d) => ({
          id: d.id,
          ...(d.data() as Omit<DiagnosticReportRecord, 'id'>),
        }));
        setDiagnosticReports(list);
      },
      () => {
        // Non-fatal if no diagnostic reports exist yet
      }
    );

    const unsubInvites = onSnapshot(
      collection(db, 'pilotInvitations'),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<PilotInvitationRecord, 'id'>),
          }))
          .sort((a, b) => (b.createdAt?.toMillis() ?? 0) - (a.createdAt?.toMillis() ?? 0));
        setInvitations(list);
      },
      (err) => {
        setLoadError(err.message || 'Unable to stream pilot invitations.');
      }
    );

    return () => {
      unsubFeedback();
      unsubDiagnostics();
      unsubInvites();
    };
  }, [user, isPlatformAdmin]);

  const diagnosticByFeedbackId = useMemo(() => {
    const map = new Map<string, DiagnosticReportRecord>();
    for (const report of diagnosticReports) {
      map.set(report.feedbackId, report);
      map.set(report.id, report);
    }
    return map;
  }, [diagnosticReports]);

  const availableVersions = useMemo(() => {
    const set = new Set<string>();
    feedbackItems.forEach((f) => {
      if (f.appVersion) set.add(f.appVersion);
    });
    return Array.from(set).sort();
  }, [feedbackItems]);

  const filteredFeedback = useMemo(() => {
    const q = searchText.trim().toLowerCase();
    const now = Date.now();
    const cutoffMs =
      dateWindowDays === 'ALL' ? 0 : now - Number(dateWindowDays) * 24 * 60 * 60_000;

    return feedbackItems.filter((item) => {
      if (categoryFilter !== 'ALL' && item.category !== categoryFilter) return false;
      if (statusFilter !== 'ALL' && item.status !== statusFilter) return false;
      if (versionFilter !== 'ALL' && item.appVersion !== versionFilter) return false;
      if (cutoffMs > 0 && (item.createdAt?.toMillis() ?? now) < cutoffMs) return false;
      if (q) {
        const hay = `${item.description} ${item.category} ${item.familyId} ${item.appVersion} ${item.osVersion} ${item.deviceModelCoarse || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [feedbackItems, searchText, categoryFilter, statusFilter, versionFilter, dateWindowDays]);

  const selectedFeedback = useMemo(
    () => feedbackItems.find((f) => f.id === selectedFeedbackId) || null,
    [feedbackItems, selectedFeedbackId]
  );

  const selectedDiagnostic = useMemo(() => {
    if (!selectedFeedback) return null;
    if (selectedFeedback.diagnosticReportId) {
      return (
        diagnosticByFeedbackId.get(selectedFeedback.diagnosticReportId) ||
        diagnosticByFeedbackId.get(selectedFeedback.id) ||
        null
      );
    }
    return diagnosticByFeedbackId.get(selectedFeedback.id) || null;
  }, [selectedFeedback, diagnosticByFeedbackId]);

  useEffect(() => {
    if (selectedFeedback) {
      setTriageStatusDraft(selectedFeedback.status);
      setTriageNoteDraft(selectedFeedback.triageNote || '');
    }
  }, [selectedFeedback]);

  // Aggregated trend counts (zero child behavioral surveillance)
  const feedbackMetrics = useMemo(() => {
    const openCount = feedbackItems.filter(
      (f) => f.status !== 'RESOLVED' && f.status !== 'CLOSED'
    ).length;
    const bugCount = feedbackItems.filter((f) => f.category === 'BUG_REPORT').length;
    const withDiagnosticsCount = feedbackItems.filter((f) => f.diagnosticsOptIn).length;
    const resolvedCount = feedbackItems.filter(
      (f) => f.status === 'RESOLVED' || f.status === 'CLOSED'
    ).length;
    return {
      total: feedbackItems.length,
      openCount,
      bugCount,
      withDiagnosticsCount,
      resolvedCount,
    };
  }, [feedbackItems]);

  const categoryBreakdown = useMemo(() => {
    const counts: Record<FeedbackCategory, number> = {
      BUG_REPORT: 0,
      FEATURE_REQUEST: 0,
      USABILITY: 0,
      PERFORMANCE: 0,
      DEVICE_COMPATIBILITY: 0,
      GENERAL_FEEDBACK: 0,
    };
    for (const item of feedbackItems) {
      if (item.category in counts) counts[item.category] += 1;
    }
    return counts;
  }, [feedbackItems]);

  // Pilot invitation slot metrics (active = AVAILABLE + CLAIMED)
  const inviteMetrics = useMemo(() => {
    const nowMs = Date.now();
    let available = 0;
    let claimed = 0;
    let revoked = 0;
    let expired = 0;
    for (const inv of invitations) {
      const isExpired =
        inv.status === 'EXPIRED' ||
        (inv.status === 'AVAILABLE' && (inv.expiresAt?.toMillis() ?? Infinity) < nowMs);
      if (inv.status === 'CLAIMED') claimed += 1;
      else if (inv.status === 'REVOKED') revoked += 1;
      else if (isExpired) expired += 1;
      else available += 1;
    }
    const activeAllocated = available + claimed;
    const remainingCap = Math.max(0, PILOT_MAX_SLOTS - activeAllocated);
    return { available, claimed, revoked, expired, activeAllocated, remainingCap };
  }, [invitations]);

  const filteredInvitations = useMemo(() => {
    const nowMs = Date.now();
    return invitations.filter((inv) => {
      const effectiveStatus =
        inv.status === 'AVAILABLE' && (inv.expiresAt?.toMillis() ?? Infinity) < nowMs
          ? 'EXPIRED'
          : inv.status;
      return inviteStatusFilter === 'ALL' || effectiveStatus === inviteStatusFilter;
    });
  }, [invitations, inviteStatusFilter]);

  const copyText = async (key: string, value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedId(key);
      setTimeout(() => setCopiedId((cur) => (cur === key ? null : cur)), 1500);
    } catch {
      // Clipboard unavailable
    }
  };

  const handleSaveTriage = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !selectedFeedback) return;
    setBusyAction('save_triage');
    const feedbackPath = `families/${selectedFeedback.familyId}/feedback/${selectedFeedback.id}`;
    try {
      const note = triageNoteDraft.trim().slice(0, 500);
      await updateDoc(
        doc(db, 'families', selectedFeedback.familyId, 'feedback', selectedFeedback.id),
        {
          status: triageStatusDraft,
          triageNote: note,
          updatedAt: serverTimestamp(),
        }
      );

      // Write an audited SUPPORT_ADMIN log entry to the family's immutable audit trail
      const logId = sanitizeFirestoreId(
        `sup_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`
      );
      await setDoc(doc(db, 'families', selectedFeedback.familyId, 'auditLogs', logId), {
        familyId: selectedFeedback.familyId,
        ownerUid: selectedFeedback.ownerUid,
        actorType: 'SUPPORT_ADMIN',
        actorUid: user.uid,
        action: 'FEEDBACK_TRIAGE_UPDATED',
        severity: 'INFO',
        target: `Feedback ${selectedFeedback.id.slice(0, 16)}`,
        targetType: 'FEEDBACK',
        targetId: selectedFeedback.id,
        details: `Support Admin updated feedback status to ${triageStatusDraft}${
          note ? `: ${note.slice(0, 180)}` : '.'
        }`.slice(0, 300),
        createdAt: serverTimestamp(),
      });

      notify(`Updated feedback status to ${formatCategoryLabel(triageStatusDraft)}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, feedbackPath);
    } finally {
      setBusyAction(null);
    }
  };

  const handleExportFeedback = (format: 'json' | 'csv') => {
    const rows = filteredFeedback.map((f) => {
      const diag = f.diagnosticReportId
        ? diagnosticByFeedbackId.get(f.diagnosticReportId) || diagnosticByFeedbackId.get(f.id)
        : diagnosticByFeedbackId.get(f.id);
      return {
        id: f.id,
        familyId: f.familyId,
        category: f.category,
        status: f.status,
        appVersion: f.appVersion,
        buildNumber: f.buildNumber,
        platform: f.platform,
        osVersion: f.osVersion,
        deviceModelCoarse: f.deviceModelCoarse || '',
        diagnosticsOptIn: f.diagnosticsOptIn,
        diagnosticErrorCode: diag?.sanitizedPayload?.errorCode || '',
        diagnosticSyncState: diag?.sanitizedPayload?.syncState || '',
        description: f.description,
        triageNote: f.triageNote || '',
        createdAtIso: f.createdAt?.toDate().toISOString() || '',
      };
    });

    let content = '';
    let mime = 'application/json';
    let ext = 'json';
    if (format === 'json') {
      content = JSON.stringify(
        {
          exportSchema: 'familyguard-support-triage-v3.1',
          exportedAtIso: new Date().toISOString(),
          copyright: 'Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.',
          count: rows.length,
          items: rows,
        },
        null,
        2
      );
    } else {
      mime = 'text/csv;charset=utf-8';
      ext = 'csv';
      const headers = Object.keys(rows[0] || { id: '', category: '', status: '', description: '' });
      content = [
        headers.join(','),
        ...rows.map((r) => headers.map((h) => csvEscape((r as Record<string, unknown>)[h])).join(',')),
      ].join('\n');
    }

    const blob = new Blob([content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `familyguard-v3.1-feedback-triage.${ext}`;
    a.click();
    URL.revokeObjectURL(url);
    notify(`Exported ${rows.length} feedback records as ${ext.toUpperCase()}.`);
  };

  const handleMintInvitations = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !isPlatformAdmin) return;
    const requested = Math.max(1, Math.min(25, Math.trunc(batchCount)));
    if (requested > inviteMetrics.remainingCap) {
      notify(
        `Pilot cap reached: only ${inviteMetrics.remainingCap} slots remain out of ${PILOT_MAX_SLOTS}.`
      );
      return;
    }

    setBusyAction('mint_invites');
    try {
      // Double-check live non-revoked invitation count before writing
      const existingSnap = await getDocs(collection(db, 'pilotInvitations'));
      const nowMs = Date.now();
      const liveAllocated = existingSnap.docs.filter((d) => {
        const data = d.data() as PilotInvitationRecord;
        if (data.status === 'CLAIMED') return true;
        if (data.status === 'AVAILABLE' && (data.expiresAt?.toMillis() ?? Infinity) >= nowMs) {
          return true;
        }
        return false;
      }).length;
      if (liveAllocated + requested > PILOT_MAX_SLOTS) {
        notify(
          `Cannot mint ${requested} invitations: ${liveAllocated}/${PILOT_MAX_SLOTS} slots already allocated.`
        );
        setBusyAction(null);
        return;
      }

      const cleanCohort = (cohortLabel.trim() || 'pilot-wave-1').slice(0, 40);
      const validDays = Math.max(1, Math.min(180, Math.trunc(expiryDays)));
      const expiresAtMs = Date.now() + validDays * 24 * 60 * 60_000;
      const expiresAtIso = new Date(expiresAtMs).toISOString();

      const batch = writeBatch(db);
      const minted: NewlyMintedCode[] = [];

      for (let i = 0; i < requested; i += 1) {
        const plaintextCode = generatePilotInviteCode();
        const codeHash = await computePilotInviteHash(plaintextCode);
        const docId = await derivePilotInviteDocId(plaintextCode);

        batch.set(doc(db, 'pilotInvitations', docId), {
          codeHash,
          claimProof: '',
          status: 'AVAILABLE',
          invitationVersion: 1,
          cohortLabel: cleanCohort,
          claimedByUid: '',
          claimedFamilyId: '',
          expiresAt: Timestamp.fromMillis(expiresAtMs),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        minted.push({
          docId,
          plaintextCode,
          cohortLabel: cleanCohort,
          expiresAtIso,
        });
      }

      await batch.commit();
      setMintedCodes((prev) => [...minted, ...prev]);
      notify(
        `Generated ${minted.length} hashed single-use pilot invitation code(s). Copy or download them now — plaintext is never stored.`
      );
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, 'pilotInvitations');
    } finally {
      setBusyAction(null);
    }
  };

  const handleRevokeInvitation = async (inv: PilotInvitationRecord) => {
    if (!user || !isPlatformAdmin) return;
    setBusyAction(`revoke_inv_${inv.id}`);
    try {
      await updateDoc(doc(db, 'pilotInvitations', inv.id), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      });
      notify(`Revoked invitation ${inv.id}. Slot freed for future pilot families.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, `pilotInvitations/${inv.id}`);
    } finally {
      setBusyAction(null);
    }
  };

  const handleDownloadMintedCsv = () => {
    if (mintedCodes.length === 0) return;
    const csv = [
      'invitationDocId,pilotInviteCode,cohortLabel,expiresAtIso',
      ...mintedCodes.map((c) =>
        [c.docId, c.plaintextCode, c.cohortLabel, c.expiresAtIso].map(csvEscape).join(',')
      ),
    ].join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `familyguard-v3.1-pilot-invites-${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
    notify(`Downloaded ${mintedCodes.length} plaintext pilot codes as CSV.`);
  };

  if (!user || !isPlatformAdmin) {
    return (
      <section className="max-w-2xl mx-auto rounded-xl bg-slate-900 border border-slate-800 p-8 space-y-3">
        <div className="flex items-center gap-2 text-amber-300 font-semibold text-sm">
          <ShieldAlert className="w-4 h-4 shrink-0" />
          <span>Support Admin Access Required</span>
        </div>
        <p className="text-xs text-slate-300 leading-relaxed">
          The Support Triage and 100-Family Pilot Invitations console is restricted by Firestore security rules to verified accounts listed in the Firebase Console-provisioned{' '}
          <span className="font-mono text-slate-100">platformAdmin/&#123;uid&#125;</span> allowlist. Ordinary parent accounts and child devices have zero access to cross-family records.
        </p>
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

      {/* Header & Workspace Switcher */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
            <span className="font-semibold text-white">Support Operations</span>
            <span aria-hidden="true">/</span>
            <span className="text-emerald-400">Verified Platform Admin</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono text-slate-300">{user.email}</span>
          </div>
          <h2 className="text-xl font-bold tracking-tight text-white">
            Pilot Governance &amp; Support Feedback Triage
          </h2>
          <p className="text-xs text-slate-400 max-w-2xl">
            Triage parent-submitted feedback and opt-in scrubbed diagnostics across pilot families, or provision single-use hashed invitation codes capped at 100 active families. Zero child behavioral telemetry is exposed here.
          </p>
        </div>

        <div className="flex items-center gap-1 p-1 bg-slate-950 border border-slate-800 rounded-lg shrink-0 self-start lg:self-center">
          <button
            type="button"
            onClick={() => setSubTab('feedback')}
            className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
              subTab === 'feedback'
                ? 'bg-indigo-600 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <MessageSquare className="w-3.5 h-3.5" />
            <span>Feedback Triage ({feedbackItems.length})</span>
          </button>
          <button
            type="button"
            onClick={() => setSubTab('invitations')}
            className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-md text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
              subTab === 'invitations'
                ? 'bg-indigo-600 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <Ticket className="w-3.5 h-3.5" />
            <span>
              Pilot Invitations ({inviteMetrics.activeAllocated}/{PILOT_MAX_SLOTS})
            </span>
          </button>
        </div>
      </section>

      {loadError && (
        <div className="rounded-xl bg-amber-950/30 border border-amber-500/40 px-5 py-4 text-xs text-amber-200 space-y-1">
          <div className="font-semibold">Firestore Index or Query Notice</div>
          <p className="text-amber-200/80">{loadError}</p>
        </div>
      )}

      {/* SUB-PANEL A: FEEDBACK TRIAGE & TRENDS (FR-13) */}
      {subTab === 'feedback' && (
        <div className="space-y-6">
          {/* KPI Summary Strip */}
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Total Submissions</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-white">
                {feedbackMetrics.total}
              </div>
              <div className="text-xs text-slate-500 font-mono tabular-nums">
                {feedbackMetrics.openCount} open · {feedbackMetrics.resolvedCount} closed
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Bug Reports</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-amber-300">
                {feedbackMetrics.bugCount}
              </div>
              <div className="text-xs text-slate-500 font-mono tabular-nums">
                {feedbackMetrics.total > 0
                  ? `${Math.round((feedbackMetrics.bugCount / feedbackMetrics.total) * 100)}% of total`
                  : '0% of total'}
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Opt-In Diagnostics Attached</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-indigo-300">
                {feedbackMetrics.withDiagnosticsCount}
              </div>
              <div className="text-xs text-slate-500">Scrubbed metadata · 90d retention</div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Pilot Capacity Used</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-emerald-400">
                {inviteMetrics.claimed} / {PILOT_MAX_SLOTS}
              </div>
              <div className="text-xs text-slate-500 font-mono tabular-nums">
                {inviteMetrics.available} unused invites issued
              </div>
            </div>
          </div>

          {/* Category Trend Distribution Line */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-sm font-semibold text-white">Category Trend Summary</h3>
              <span className="text-xs text-slate-400">
                Aggregated product quality trends · Zero child activity data
              </span>
            </div>
            <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-3 pt-1">
              {FEEDBACK_CATEGORIES.map((cat) => (
                <div
                  key={cat}
                  className="rounded-lg bg-slate-950 border border-slate-800 px-3 py-2.5 space-y-0.5"
                >
                  <div className="text-xs text-slate-400 truncate">
                    {formatCategoryLabel(cat)}
                  </div>
                  <div className="text-lg font-bold font-mono tabular-nums text-white">
                    {categoryBreakdown[cat]}
                  </div>
                </div>
              ))}
            </div>
          </section>

          {/* Filter Toolbar + Export */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex flex-wrap items-center gap-2 flex-1 min-w-[260px]">
                <div className="relative flex-1 min-w-[200px] max-w-sm">
                  <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-2.5" />
                  <input
                    type="text"
                    placeholder="Search description, family ID, OS, device..."
                    value={searchText}
                    onChange={(e) => setSearchText(e.target.value)}
                    className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-8 pr-3 py-1.5 text-xs text-white focus:outline-none focus:border-indigo-500"
                  />
                </div>

                <select
                  value={categoryFilter}
                  onChange={(e) => setCategoryFilter(e.target.value as 'ALL' | FeedbackCategory)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs text-slate-200"
                >
                  <option value="ALL">All Categories</option>
                  {FEEDBACK_CATEGORIES.map((cat) => (
                    <option key={cat} value={cat}>
                      {formatCategoryLabel(cat)}
                    </option>
                  ))}
                </select>

                <select
                  value={statusFilter}
                  onChange={(e) => setStatusFilter(e.target.value as 'ALL' | FeedbackStatus)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs text-slate-200"
                >
                  <option value="ALL">All Statuses</option>
                  {FEEDBACK_STATUSES.map((st) => (
                    <option key={st} value={st}>
                      {formatCategoryLabel(st)}
                    </option>
                  ))}
                </select>

                <select
                  value={versionFilter}
                  onChange={(e) => setVersionFilter(e.target.value)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs text-slate-200"
                >
                  <option value="ALL">All App Versions</option>
                  {availableVersions.map((v) => (
                    <option key={v} value={v}>
                      v{v}
                    </option>
                  ))}
                </select>

                <select
                  value={dateWindowDays}
                  onChange={(e) => setDateWindowDays(e.target.value as 'ALL' | '7' | '30' | '90')}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs text-slate-200"
                >
                  <option value="ALL">All Dates</option>
                  <option value="7">Last 7 days</option>
                  <option value="30">Last 30 days</option>
                  <option value="90">Last 90 days</option>
                </select>
              </div>

              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={() => handleExportFeedback('csv')}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium whitespace-nowrap cursor-pointer"
                >
                  <FileSpreadsheet className="w-3.5 h-3.5" />
                  <span>Export CSV</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleExportFeedback('json')}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium whitespace-nowrap cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export JSON</span>
                </button>
              </div>
            </div>

            {/* Table + Inspector Split */}
            {loading ? (
              <div className="space-y-2 py-4 animate-pulse">
                <div className="h-10 bg-slate-800 rounded" />
                <div className="h-10 bg-slate-800 rounded" />
                <div className="h-10 bg-slate-800 rounded" />
              </div>
            ) : filteredFeedback.length === 0 ? (
              <div className="py-12 text-center border-t border-slate-800 space-y-1">
                <p className="text-sm font-medium text-slate-300">No feedback matches your filter</p>
                <p className="text-xs text-slate-500">
                  Parent submissions from Android Parent Mode and the Web Console appear here in real time.
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 border-t border-slate-800 pt-4">
                <div className="lg:col-span-7 overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead className="text-slate-400 border-b border-slate-800">
                      <tr>
                        <th className="py-2 pr-3 font-medium">Submitted</th>
                        <th className="py-2 px-3 font-medium">Category</th>
                        <th className="py-2 px-3 font-medium">Summary</th>
                        <th className="py-2 px-3 font-medium">Build</th>
                        <th className="py-2 pl-3 font-medium text-right">Status</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-800/80">
                      {filteredFeedback.map((item) => {
                        const isSelected = selectedFeedback?.id === item.id;
                        return (
                          <tr
                            key={`${item.familyId}_${item.id}`}
                            onClick={() => setSelectedFeedbackId(item.id)}
                            className={`cursor-pointer transition-colors ${
                              isSelected ? 'bg-indigo-600/15' : 'hover:bg-slate-800/40'
                            }`}
                          >
                            <td className="py-2.5 pr-3 font-mono tabular-nums text-slate-400 whitespace-nowrap">
                              {formatDate(item.createdAt)}
                            </td>
                            <td className="py-2.5 px-3 text-slate-200 whitespace-nowrap">
                              {formatCategoryLabel(item.category)}
                            </td>
                            <td className="py-2.5 px-3 text-slate-300 max-w-[220px] truncate">
                              {item.description}
                              {item.diagnosticsOptIn && (
                                <span className="text-indigo-400 font-mono ml-1.5">· diag</span>
                              )}
                            </td>
                            <td className="py-2.5 px-3 font-mono tabular-nums text-slate-400 whitespace-nowrap">
                              v{item.appVersion} ({item.buildNumber})
                            </td>
                            <td
                              className={`py-2.5 pl-3 font-mono font-semibold text-right whitespace-nowrap ${statusTextColor(
                                item.status
                              )}`}
                            >
                              {formatCategoryLabel(item.status)}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {/* Detail & Audited Triage Panel */}
                <div className="lg:col-span-5 border-t lg:border-t-0 lg:border-l border-slate-800 pt-4 lg:pt-0 lg:pl-5 space-y-4">
                  {!selectedFeedback ? (
                    <div className="py-10 text-center text-xs text-slate-500">
                      Select any submission on the left to inspect its details, scrubbed diagnostics, and update triage status.
                    </div>
                  ) : (
                    <div className="space-y-4">
                      <div className="flex items-start justify-between gap-2">
                        <div className="space-y-1">
                          <div className="text-xs text-slate-400 font-mono">
                            {formatCategoryLabel(selectedFeedback.category)} · {selectedFeedback.platform}
                          </div>
                          <h4 className="text-sm font-bold text-white">
                            Family {selectedFeedback.familyId}
                          </h4>
                          <div className="text-xs text-slate-400 font-mono tabular-nums">
                            v{selectedFeedback.appVersion} (build {selectedFeedback.buildNumber}) ·{' '}
                            {selectedFeedback.osVersion}
                            {selectedFeedback.deviceModelCoarse
                              ? ` · ${selectedFeedback.deviceModelCoarse}`
                              : ''}
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => setSelectedFeedbackId(null)}
                          className="text-slate-400 hover:text-white cursor-pointer"
                          aria-label="Close detail"
                        >
                          <X className="w-4 h-4" />
                        </button>
                      </div>

                      <div className="rounded-lg bg-slate-950 border border-slate-800 p-3.5 text-xs text-slate-200 leading-relaxed whitespace-pre-wrap">
                        {selectedFeedback.description}
                      </div>

                      {/* Opt-In Scrubbed Diagnostic Inspector */}
                      {selectedFeedback.diagnosticsOptIn && (
                        <div className="rounded-lg bg-slate-950 border border-slate-800 p-3.5 space-y-2 text-xs">
                          <div className="flex items-center justify-between text-indigo-300 font-semibold">
                            <span>Attached Sanitized Diagnostics</span>
                            <span className="font-mono text-[11px] text-slate-400">
                              {selectedDiagnostic?.consentVersion || 'v3.1-diag-optin-90d'}
                            </span>
                          </div>
                          {selectedDiagnostic ? (
                            <div className="space-y-1.5 font-mono text-[11px] text-slate-300">
                              <div>
                                Sync: {selectedDiagnostic.sanitizedPayload.syncState} · Connectivity:{' '}
                                {selectedDiagnostic.sanitizedPayload.connectivityState}
                              </div>
                              <div>
                                Policy v{selectedDiagnostic.sanitizedPayload.policyVersionNumber} · Error:{' '}
                                {selectedDiagnostic.sanitizedPayload.errorCode || 'NONE'}
                              </div>
                              {selectedDiagnostic.sanitizedPayload.scrubbedStackTrace && (
                                <pre className="mt-1 p-2 rounded bg-slate-900 border border-slate-800 text-slate-400 overflow-x-auto max-h-32 whitespace-pre-wrap">
                                  {selectedDiagnostic.sanitizedPayload.scrubbedStackTrace}
                                </pre>
                              )}
                              <div className="text-slate-500">
                                Retention until: {formatDate(selectedDiagnostic.retentionUntil)} · Status:{' '}
                                {selectedDiagnostic.deletionStatus}
                              </div>
                            </div>
                          ) : (
                            <p className="text-slate-500">
                              Diagnostic metadata record not found or already deleted.
                            </p>
                          )}
                        </div>
                      )}

                      {/* Audited Triage Status Form */}
                      <form onSubmit={handleSaveTriage} className="space-y-3 pt-2 border-t border-slate-800">
                        <label className="block space-y-1">
                          <span className="text-xs font-medium text-slate-300">Triage Status</span>
                          <select
                            value={triageStatusDraft}
                            onChange={(e) => setTriageStatusDraft(e.target.value as FeedbackStatus)}
                            className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
                          >
                            {FEEDBACK_STATUSES.map((st) => (
                              <option key={st} value={st}>
                                {formatCategoryLabel(st)}
                              </option>
                            ))}
                          </select>
                        </label>

                        <label className="block space-y-1">
                          <span className="text-xs font-medium text-slate-300">
                            Visible Support Response / Triage Note (optional)
                          </span>
                          <textarea
                            rows={3}
                            maxLength={500}
                            placeholder="Status update visible to the submitting parent..."
                            value={triageNoteDraft}
                            onChange={(e) => setTriageNoteDraft(e.target.value)}
                            className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                          />
                        </label>

                        <button
                          type="submit"
                          disabled={busyAction === 'save_triage'}
                          className="w-full px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white text-xs font-semibold transition-colors cursor-pointer"
                        >
                          {busyAction === 'save_triage'
                            ? 'Saving Audited Triage Update...'
                            : 'Save Triage Update (Audited)'}
                        </button>
                      </form>
                    </div>
                  )}
                </div>
              </div>
            )}
          </section>
        </div>
      )}

      {/* SUB-PANEL B: 100-FAMILY PILOT INVITATION MANAGER (FR-02) */}
      {subTab === 'invitations' && (
        <div className="space-y-6">
          {/* Capacity KPI Row */}
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Pilot Cap Allocated</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-white">
                {inviteMetrics.activeAllocated} / {PILOT_MAX_SLOTS}
              </div>
              <div className="text-xs text-slate-500 font-mono tabular-nums">
                {inviteMetrics.remainingCap} slots remaining
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Claimed Families</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-emerald-400">
                {inviteMetrics.claimed}
              </div>
              <div className="text-xs text-slate-500">Single-use atomically claimed</div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Available Invitations</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-indigo-300">
                {inviteMetrics.available}
              </div>
              <div className="text-xs text-slate-500">Ready for parent onboarding</div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Revoked / Expired</div>
              <div className="text-2xl font-bold font-mono tabular-nums text-slate-400">
                {inviteMetrics.revoked + inviteMetrics.expired}
              </div>
              <div className="text-xs text-slate-500">Returned to pilot slot cap</div>
            </div>
          </div>

          {/* Mint New Single-Use Hashed Codes */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="space-y-1">
              <div className="flex items-center gap-2 text-sm font-bold text-white">
                <KeyRound className="w-4 h-4 text-indigo-400" />
                <span>Generate Single-Use Hashed Pilot Invitations (Max 100 Active)</span>
              </div>
              <p className="text-xs text-slate-400">
                Codes are hashed client-side with SHA-256 (<span className="font-mono text-slate-300">FG31_PILOT_INVITE:&lt;NORMALIZED&gt;</span>) before writing to Firestore. Plaintext codes are displayed once below for secure distribution and are never persisted in the database.
              </p>
            </div>

            <form
              onSubmit={handleMintInvitations}
              className="grid grid-cols-1 sm:grid-cols-4 gap-3 items-end"
            >
              <label className="space-y-1 block">
                <span className="text-xs text-slate-300 font-medium">Quantity (1–25)</span>
                <input
                  type="number"
                  min={1}
                  max={Math.max(1, Math.min(25, inviteMetrics.remainingCap))}
                  value={batchCount}
                  onChange={(e) => setBatchCount(Number(e.target.value))}
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono tabular-nums text-white"
                />
              </label>

              <label className="space-y-1 block">
                <span className="text-xs text-slate-300 font-medium">Cohort Label</span>
                <input
                  type="text"
                  maxLength={40}
                  value={cohortLabel}
                  onChange={(e) => setCohortLabel(e.target.value)}
                  placeholder="pilot-wave-1"
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
                />
              </label>

              <label className="space-y-1 block">
                <span className="text-xs text-slate-300 font-medium">Expiry (Days)</span>
                <input
                  type="number"
                  min={1}
                  max={180}
                  value={expiryDays}
                  onChange={(e) => setExpiryDays(Number(e.target.value))}
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono tabular-nums text-white"
                />
              </label>

              <button
                type="submit"
                disabled={busyAction === 'mint_invites' || inviteMetrics.remainingCap === 0}
                className="inline-flex items-center justify-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-white text-xs font-semibold transition-colors whitespace-nowrap cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" />
                <span>
                  {busyAction === 'mint_invites' ? 'Generating...' : 'Generate Invite Codes'}
                </span>
              </button>
            </form>

            {/* Newly Minted One-Time Plaintext Reveal Table */}
            {mintedCodes.length > 0 && (
              <div className="pt-4 border-t border-slate-800 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="text-xs font-semibold text-emerald-300">
                    Newly Generated Codes (Copy or Export Now — Shown Once Only)
                  </div>
                  <button
                    type="button"
                    onClick={handleDownloadMintedCsv}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold whitespace-nowrap cursor-pointer"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Download Plaintext CSV ({mintedCodes.length})</span>
                  </button>
                </div>

                <div className="divide-y divide-slate-800 rounded-lg bg-slate-950 border border-slate-800">
                  {mintedCodes.map((entry) => (
                    <div
                      key={entry.docId}
                      className="px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-3 text-xs"
                    >
                      <div className="flex flex-wrap items-center gap-3 font-mono tabular-nums">
                        <span className="text-white font-bold tracking-wider">
                          {entry.plaintextCode}
                        </span>
                        <span className="text-slate-500">·</span>
                        <span className="text-slate-400">{entry.cohortLabel}</span>
                        <span className="text-slate-500">·</span>
                        <span className="text-slate-500">{entry.docId}</span>
                      </div>
                      <button
                        type="button"
                        onClick={() => void copyText(`code_${entry.docId}`, entry.plaintextCode)}
                        className="inline-flex items-center gap-1 text-slate-300 hover:text-white cursor-pointer"
                      >
                        {copiedId === `code_${entry.docId}` ? (
                          <>
                            <Check className="w-3.5 h-3.5 text-emerald-400" />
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

          {/* Existing Hashed Invitations Registry */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white">Pilot Invitation Registry</h3>
                <p className="text-xs text-slate-400">
                  Only SHA-256 hashes and lifecycle status are stored in Firestore. Revoking an unused invitation frees its slot.
                </p>
              </div>
              <div className="flex items-center gap-1 p-1 bg-slate-950 border border-slate-800 rounded-lg">
                {(['ALL', 'AVAILABLE', 'CLAIMED', 'REVOKED', 'EXPIRED'] as const).map((st) => (
                  <button
                    key={st}
                    type="button"
                    onClick={() => setInviteStatusFilter(st)}
                    className={`px-2.5 py-1 rounded text-xs font-medium transition-colors whitespace-nowrap cursor-pointer ${
                      inviteStatusFilter === st
                        ? 'bg-slate-800 text-white'
                        : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {st === 'ALL' ? 'All' : formatCategoryLabel(st)}
                  </button>
                ))}
              </div>
            </div>

            {filteredInvitations.length === 0 ? (
              <div className="py-10 text-center text-xs text-slate-500 border-t border-slate-800">
                No pilot invitations in this status yet. Generate a batch above to enroll pilot families.
              </div>
            ) : (
              <div className="overflow-x-auto border-t border-slate-800">
                <table className="w-full text-left text-xs">
                  <thead className="text-slate-400 border-b border-slate-800">
                    <tr>
                      <th className="py-2.5 pr-3 font-medium">Invitation ID</th>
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
                          <td className="py-2.5 pr-3 font-mono text-slate-200 whitespace-nowrap">
                            {inv.id}
                          </td>
                          <td className="py-2.5 px-3 text-slate-400 whitespace-nowrap">
                            {inv.cohortLabel || 'default'}
                          </td>
                          <td className="py-2.5 px-3 font-mono font-semibold whitespace-nowrap">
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
                          <td className="py-2.5 px-3 font-mono text-slate-400 whitespace-nowrap">
                            {inv.claimedFamilyId || '—'}
                          </td>
                          <td className="py-2.5 px-3 font-mono tabular-nums text-slate-400 whitespace-nowrap">
                            {formatDate(inv.expiresAt)}
                          </td>
                          <td className="py-2.5 pl-3 text-right whitespace-nowrap">
                            {displayStatus === 'AVAILABLE' ? (
                              <button
                                type="button"
                                disabled={busyAction === `revoke_inv_${inv.id}`}
                                onClick={() => void handleRevokeInvitation(inv)}
                                className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-red-600/20 hover:bg-red-600 text-red-300 hover:text-white border border-red-500/30 text-xs font-medium cursor-pointer"
                              >
                                <Trash2 className="w-3 h-3" />
                                <span>Revoke</span>
                              </button>
                            ) : (
                              <span className="text-slate-600">—</span>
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
    </div>
  );
};
