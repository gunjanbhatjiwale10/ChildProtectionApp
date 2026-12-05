import React, { useEffect, useMemo, useState } from 'react';
import {
  EmailAuthProvider,
  User,
  deleteUser,
  onAuthStateChanged,
  reauthenticateWithCredential,
  reauthenticateWithPopup,
  signInWithPopup,
  signOut,
} from 'firebase/auth';
import {
  Query,
  QueryDocumentSnapshot,
  QuerySnapshot,
  Timestamp,
  collection,
  collectionGroup,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  startAfter,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import { QRCodeSVG } from 'qrcode.react';
import {
  AlertTriangle,
  BarChart3,
  Battery,
  Bell,
  CalendarClock,
  Check,
  CheckCircle2,
  Clock,
  Cloud,
  Copy,
  Download,
  FileUp,
  Gift,
  Globe,
  History,
  KeyRound,
  Lock,
  LogIn,
  LogOut,
  MessageSquare,
  Moon,
  Pencil,
  Plus,
  QrCode,
  RotateCcw,
  Search,
  Send,
  Shield,
  ShieldAlert,
  Sliders,
  Smartphone,
  Ticket,
  Trash2,
  Unlock,
  Users,
  X,
} from 'lucide-react';
import {
  CanonicalScheduleWindow,
  DIAGNOSTIC_CONSENT_VERSION_V31,
  DevicePermissionMatrix,
  FIREBASE_API_KEY,
  FIREBASE_DATABASE_ID,
  FIREBASE_PROJECT_ID,
  OperationType,
  PRIVACY_NOTICE_VERSION_V31,
  SCHEMA_VERSION_V31,
  auth,
  buildSanitizedDiagnosticPayload,
  computeGuardianInviteClaimHash,
  computePilotInviteHash,
  computeV30PairingClaimHash,
  createUserWithEmailAndPassword,
  db,
  deriveDeterministicFamilyId,
  derivePilotInviteDocId,
  generateHmacSecretHex,
  generatePairingSecret256Hex,
  isValidAgeBand,
  generateSyncCode,
  googleProvider,
  handleFirestoreError,
  hashGuardianPin,
  normalizePilotInviteCode,
  resolveVerifiedPlatformAdminRole,
  sanitizeFirestoreId,
  sendEmailVerification,
  sendPasswordResetEmail,
  sha256Hex,
  signInWithEmailAndPassword,
  signPolicySnapshot,
} from '../firebase';
import { LiveAuthDiagnosticCard } from './LiveAuthDiagnosticCard';

type AgeBand = 'UNDER_9' | '9_TO_12' | '13_TO_15' | '16_PLUS';
type ConsoleSection =
  | 'overview'
  | 'analytics'
  | 'rules'
  | 'history'
  | 'requests'
  | 'devices'
  | 'feedback'
  | 'audit';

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

interface CategoryLimits {
  GAMES: number;
  SOCIAL: number;
  ENTERTAINMENT: number;
  EDUCATION: number;
}

interface AppRuleItem {
  packageName: string;
  appName: string;
  category: 'GAMES' | 'SOCIAL' | 'ENTERTAINMENT' | 'EDUCATION' | 'GENERAL';
  dailyLimitMinutes: number | null;
  blocked: boolean;
}

interface InstalledAppItem {
  packageName: string;
  appName: string;
  category: 'GAMES' | 'SOCIAL' | 'ENTERTAINMENT' | 'EDUCATION' | 'GENERAL';
  usedMinutesToday?: number;
}

interface GuardianNotificationPrefs {
  tamperAlerts: boolean;
  extraTimeRequests: boolean;
  heartbeatAlerts: boolean;
  quietHoursEnabled: boolean;
  quietStart: string;
  quietEnd: string;
  criticalOverride: boolean;
}

interface TelemetryEventDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  deviceId: string;
  dateKey: string;
  todayUsedMinutes: number;
  dnsBlockedCount: number;
  enforcedPolicyVersion: number;
  topApps: Array<{
    packageName?: string;
    appName?: string;
    usedMinutesToday?: number;
    category?: string;
  }>;
  createdAt?: Timestamp;
}

interface FamilyDoc {
  id: string;
  ownerUid: string;
  familyName: string;
  guardianDisplayName: string;
  status?: 'ACTIVE' | 'SUSPENDED' | 'CLOSING' | 'DELETED';
  dpdpConsentAccepted: boolean;
  dpdpConsentVersion: string;
  privacyNoticeVersion?: string;
  pilotInvitationId?: string;
  /** @deprecated Legacy pre-v3.1 verifier location; canonical verifier lives in guardianSecurity/{uid}. */
  guardianPinHash?: string;
  syncCode: string;
  hmacSecretHex?: string;
  policyPublicKeySpkiB64?: string;
  schemaVersion?: number;
  planTier?: 'FREE_STARTER' | 'FAMILY_PLUS_PREVIEW';
  notificationPrefs?: GuardianNotificationPrefs;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface FamilyMemberDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  uid: string;
  displayName?: string;
  role: 'PRIMARY_GUARDIAN' | 'GUARDIAN' | 'READ_ONLY_GUARDIAN';
  status: 'ACTIVE' | 'INVITED' | 'REVOKED';
  invitedBy: string;
  invitationId?: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
  revokedAt?: Timestamp;
}

interface GuardianInvitationDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  invitedBy: string;
  role: 'GUARDIAN' | 'READ_ONLY_GUARDIAN';
  inviteCodeHash: string;
  claimProof: string;
  status: 'OPEN' | 'ACCEPTED' | 'REVOKED' | 'EXPIRED';
  targetEmailHint?: string;
  claimedByUid: string;
  expiresAt?: Timestamp;
  claimedAt?: Timestamp;
  revokedAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface FeedbackEntryDoc {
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

interface ChildProfileDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  displayName: string;
  ageBand: AgeBand;
  avatarId?: string;
  status?: 'ACTIVE' | 'ARCHIVED';
  policyVersion: number;
  dailyTotalLimitMinutes: number;
  instantLockActive: boolean;
  instantLockReason: string;
  bedtimeEnabled: boolean;
  bedtimeWeekdayStart: string;
  bedtimeWeekdayEnd: string;
  bedtimeWeekendStart: string;
  bedtimeWeekendEnd: string;
  categoryLimits: CategoryLimits;
  appRules: AppRuleItem[];
  scheduleWindows?: CanonicalScheduleWindow[];
  blockedDomains: string[];
  allowedDomains: string[];
  vpnFilterEnabled: boolean;
  activeBonusMinutes: number;
  activeBonusExpiresAtMs: number;
  /** @deprecated Legacy pre-v3.1 field forbidden on new writes and scrubbed on migration. */
  guardianPinHash?: string;
  policyChecksum?: string;
  policySignature?: string;
  publishedByActor?: 'WEB_CONSOLE' | 'PARENT_ANDROID' | 'SYSTEM';
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface PolicyRevisionDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  version: number;
  summary: string;
  publishedByActor: 'WEB_CONSOLE' | 'PARENT_ANDROID' | 'SYSTEM';
  rollbackFromVersion: number;
  policyChecksum?: string;
  policySignature?: string;
  dailyTotalLimitMinutes: number;
  instantLockActive: boolean;
  bedtimeEnabled: boolean;
  bedtimeWeekdayStart: string;
  bedtimeWeekdayEnd: string;
  bedtimeWeekendStart: string;
  bedtimeWeekendEnd: string;
  categoryLimits: CategoryLimits;
  appRules: AppRuleItem[];
  scheduleWindows?: CanonicalScheduleWindow[];
  blockedDomains: string[];
  allowedDomains: string[];
  vpnFilterEnabled: boolean;
  createdAt?: Timestamp;
}

interface PairingSessionDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  childName: string;
  claimCodeHash: string;
  numericCodeHash?: string;
  claimProof: string;
  pairingProtocol?: 'FGCHILD31' | 'FGCHILD30' | 'FGCHILD21';
  createdByUid?: string;
  status: 'PENDING' | 'OPEN' | 'CLAIMED' | 'EXPIRED' | 'CANCELLED';
  claimedByDeviceUid: string;
  claimedDeviceId: string;
  expiresAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface SyncCursorDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  deviceId: string;
  role: 'PARENT' | 'CHILD';
  lastReconciledPolicyVersion: number;
  lastPolicyChecksum?: string;
  lastAckedEventId?: string;
  pendingOutboxCount: number;
  transportMode: string;
  lastSyncAt?: Timestamp;
}

interface ChildDeviceDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  deviceAuthUid?: string;
  provisioningMode?: 'STANDARD_COMPANION' | 'MANAGED_DEVICE_OWNER' | 'INCOMPLETE';
  deviceName: string;
  deviceLabel?: string;
  model?: string;
  osVersion: string;
  agentVersion: string;
  syncTransport: 'CLOUD' | 'LAN' | 'HYBRID' | 'OFFLINE';
  connectivity?: 'CLOUD_ONLINE' | 'LAN_ONLY' | 'HYBRID_ONLINE' | 'OFFLINE';
  status: 'ACTIVE' | 'DEGRADED' | 'REVOKED';
  batteryPercent: number;
  charging?: boolean;
  todayUsedMinutes: number;
  usageAccessGranted: boolean;
  overlayGranted: boolean;
  vpnRunning: boolean;
  batteryUnoptimized: boolean;
  permissions?: DevicePermissionMatrix;
  privateDnsActive?: boolean;
  privateDnsServer?: string;
  appliedPolicyVersion: number;
  receivedPolicyVersion?: number;
  enforcedPolicyVersion?: number;
  installedApps: InstalledAppItem[];
  lastSeenAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface ExtraTimeRequestDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  childName: string;
  packageName: string;
  appName: string;
  requestedMinutes: number;
  reason: string;
  status: 'PENDING' | 'APPROVED' | 'DENIED' | 'GRANTED_DIRECT';
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface AuditLogDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  actorType: 'GUARDIAN' | 'CHILD_DEVICE' | 'SYSTEM' | 'SUPPORT_ADMIN';
  action: string;
  severity: 'INFO' | 'WARNING' | 'CRITICAL';
  target: string;
  details: string;
  createdAt?: Timestamp;
}

const HEARTBEAT_MISSING_MS = 10 * 60_000;
const REQUEST_TTL_MS = 15 * 60_000;

const DEFAULT_NOTIFICATION_PREFS: GuardianNotificationPrefs = {
  tamperAlerts: true,
  extraTimeRequests: true,
  heartbeatAlerts: true,
  quietHoursEnabled: false,
  quietStart: '22:00',
  quietEnd: '07:00',
  criticalOverride: true,
};

const DAY_LABELS: Array<{ num: number; short: string }> = [
  { num: 1, short: 'Mon' },
  { num: 2, short: 'Tue' },
  { num: 3, short: 'Wed' },
  { num: 4, short: 'Thu' },
  { num: 5, short: 'Fri' },
  { num: 6, short: 'Sat' },
  { num: 7, short: 'Sun' },
];

const SCHEDULE_PRESETS: CanonicalScheduleWindow[] = [
  {
    id: 'sched-school-hours',
    label: 'School Hours',
    days: [1, 2, 3, 4, 5],
    startTime: '08:00',
    endTime: '15:00',
    mode: 'ALLOW_EDUCATION_ONLY',
    enabled: true,
  },
  {
    id: 'sched-homework-focus',
    label: 'Homework Focus',
    days: [1, 2, 3, 4, 5],
    startTime: '16:30',
    endTime: '18:30',
    mode: 'BLOCK_GAMES_SOCIAL',
    enabled: true,
  },
  {
    id: 'sched-family-dinner',
    label: 'Family Dinner',
    days: [1, 2, 3, 4, 5, 6, 7],
    startTime: '19:30',
    endTime: '20:30',
    mode: 'BLOCK_ALL',
    enabled: true,
  },
];

function parseHhmmToMinutes(val: string): number | null {
  const m = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(val.trim());
  if (!m) return null;
  return Number(m[1]) * 60 + Number(m[2]);
}

function findScheduleOverlaps(windows: CanonicalScheduleWindow[]): string[] {
  const enabled = windows.filter((w) => w.enabled);
  const warnings: string[] = [];
  const toSegments = (s: number, e: number): Array<[number, number]> =>
    s === e ? [] : s < e ? [[s, e]] : [[s, 1440], [0, e]];

  for (let i = 0; i < enabled.length; i += 1) {
    for (let j = i + 1; j < enabled.length; j += 1) {
      const a = enabled[i];
      const b = enabled[j];
      const shared = a.days.some((d) => b.days.includes(d));
      if (!shared) continue;
      const aS = parseHhmmToMinutes(a.startTime);
      const aE = parseHhmmToMinutes(a.endTime);
      const bS = parseHhmmToMinutes(b.startTime);
      const bE = parseHhmmToMinutes(b.endTime);
      if (aS === null || aE === null || bS === null || bE === null) continue;
      const segA = toSegments(aS, aE);
      const segB = toSegments(bS, bE);
      const overlaps = segA.some(([as1, ae1]) =>
        segB.some(([bs1, be1]) => as1 < be1 && bs1 < ae1)
      );
      if (overlaps) {
        warnings.push(
          `Overlap: "${a.label}" (${a.startTime}–${a.endTime}) overlaps "${b.label}" (${b.startTime}–${b.endTime}) — stricter mode wins.`
        );
      }
    }
  }
  return warnings;
}

const DOMAIN_REGEX = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$/;
const MANDATORY_SAFETY_KEYWORDS = [
  'porn',
  'xxx',
  'xvideos',
  'pornhub',
  'xnxx',
  'redtube',
  'onlyfans',
  'bet365',
  'draftkings',
  'casino',
  'pokerstars',
  'gambling',
  'phishing',
  'malware',
  'ransomware',
  'darkweb',
];

function normalizeDomainHost(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, '')
    .split(/[/?#:]/)[0]
    .replace(/^\*\./, '')
    .replace(/^www\./, '')
    .replace(/\.+$/, '');
}

function parseBulkDomainRules(
  rawText: string,
  existingBlocked: string[],
  existingAllowed: string[]
): {
  blockedDomains: string[];
  allowedDomains: string[];
  invalidEntries: string[];
  safetyBlockedOverrides: string[];
  duplicatesSkipped: number;
} {
  const blockedSet = new Set(existingBlocked.map(normalizeDomainHost).filter((d) => DOMAIN_REGEX.test(d)));
  const allowedSet = new Set(existingAllowed.map(normalizeDomainHost).filter((d) => DOMAIN_REGEX.test(d)));
  const invalidEntries: string[] = [];
  const safetyBlockedOverrides: string[] = [];
  let duplicatesSkipped = 0;

  const addCandidate = (rawDomain: string, action: 'BLOCK' | 'ALLOW') => {
    const clean = normalizeDomainHost(rawDomain);
    if (!clean) return;
    if (clean.length > 120 || !DOMAIN_REGEX.test(clean)) {
      invalidEntries.push(rawDomain.trim());
      return;
    }
    if (action === 'ALLOW') {
      if (MANDATORY_SAFETY_KEYWORDS.some((kw) => clean.includes(kw))) {
        safetyBlockedOverrides.push(clean);
        return;
      }
      if (allowedSet.has(clean)) {
        duplicatesSkipped += 1;
        return;
      }
      blockedSet.delete(clean);
      allowedSet.add(clean);
    } else {
      if (blockedSet.has(clean)) {
        duplicatesSkipped += 1;
        return;
      }
      allowedSet.delete(clean);
      blockedSet.add(clean);
    }
  };

  const trimmed = rawText.trim();
  if (trimmed.startsWith('{')) {
    try {
      const obj = JSON.parse(trimmed) as {
        blockedDomains?: string[];
        blocked?: string[];
        allowedDomains?: string[];
        allowed?: string[];
      };
      (obj.blockedDomains || obj.blocked || []).forEach((d) => addCandidate(String(d), 'BLOCK'));
      (obj.allowedDomains || obj.allowed || []).forEach((d) => addCandidate(String(d), 'ALLOW'));
    } catch {
      invalidEntries.push('Malformed JSON payload');
    }
  } else {
    trimmed.split(/\r?\n/).forEach((line) => {
      const cleanLine = line.trim();
      if (!cleanLine || cleanLine.startsWith('#')) return;
      const cols = cleanLine.split(/[,;\t]/).map((c) => c.trim().replace(/^"|"$/g, ''));
      if (!cols[0] || ['domain', 'hostname'].includes(cols[0].toLowerCase())) return;
      const act = (cols[1] || 'BLOCK').toUpperCase();
      addCandidate(cols[0], act === 'ALLOW' || act === 'ALLOWED' ? 'ALLOW' : 'BLOCK');
    });
  }

  return {
    blockedDomains: Array.from(blockedSet).sort().slice(0, 50),
    allowedDomains: Array.from(allowedSet).sort().slice(0, 50),
    invalidEntries: Array.from(new Set(invalidEntries)),
    safetyBlockedOverrides: Array.from(new Set(safetyBlockedOverrides)),
    duplicatesSkipped,
  };
}

function formatProvisioningMode(mode?: ChildDeviceDoc['provisioningMode']): string {
  if (mode === 'MANAGED_DEVICE_OWNER') return 'Managed Device Owner';
  if (mode === 'INCOMPLETE') return 'Setup Incomplete';
  return 'Standard Companion';
}

function getConnectivityStatus(dev: ChildDeviceDoc, nowMs: number): {
  label: string;
  tone: 'emerald' | 'amber' | 'red';
  heartbeatMissing: boolean;
} {
  if (dev.status === 'REVOKED') {
    return { label: 'Revoked', tone: 'red', heartbeatMissing: false };
  }
  const seenMs = dev.lastSeenAt?.toMillis() ?? 0;
  if (!seenMs) {
    return { label: 'Awaiting Heartbeat', tone: 'amber', heartbeatMissing: true };
  }
  const ageMs = Math.max(0, nowMs - seenMs);
  if (ageMs > HEARTBEAT_MISSING_MS) {
    const mins = Math.round(ageMs / 60_000);
    return {
      label: `Heartbeat Missing (${mins}m)`,
      tone: 'amber',
      heartbeatMissing: true,
    };
  }
  return {
    label: dev.syncTransport === 'LAN' ? 'LAN Online' : 'Cloud Online',
    tone: 'emerald',
    heartbeatMissing: false,
  };
}

const AGE_BAND_PRESETS: Record<
  AgeBand,
  {
    label: string;
    dailyLimit: number;
    weekdayStart: string;
    weekdayEnd: string;
    weekendStart: string;
    weekendEnd: string;
    categoryLimits: CategoryLimits;
  }
> = {
  UNDER_9: {
    label: 'Under 9 yrs',
    dailyLimit: 60,
    weekdayStart: '20:00',
    weekdayEnd: '07:00',
    weekendStart: '21:00',
    weekendEnd: '08:00',
    categoryLimits: { GAMES: 20, SOCIAL: 0, ENTERTAINMENT: 30, EDUCATION: 60 },
  },
  '9_TO_12': {
    label: '9 – 12 yrs',
    dailyLimit: 120,
    weekdayStart: '21:00',
    weekdayEnd: '07:00',
    weekendStart: '22:00',
    weekendEnd: '08:00',
    categoryLimits: { GAMES: 45, SOCIAL: 20, ENTERTAINMENT: 45, EDUCATION: 120 },
  },
  '13_TO_15': {
    label: '13 – 15 yrs',
    dailyLimit: 180,
    weekdayStart: '22:00',
    weekdayEnd: '06:30',
    weekendStart: '23:00',
    weekendEnd: '08:00',
    categoryLimits: { GAMES: 60, SOCIAL: 45, ENTERTAINMENT: 60, EDUCATION: 180 },
  },
  '16_PLUS': {
    label: '16+ yrs',
    dailyLimit: 240,
    weekdayStart: '23:00',
    weekdayEnd: '06:30',
    weekendStart: '23:30',
    weekendEnd: '08:30',
    categoryLimits: { GAMES: 90, SOCIAL: 90, ENTERTAINMENT: 90, EDUCATION: 240 },
  },
};

const DEFAULT_STARTER_APPS: AppRuleItem[] = [
  {
    packageName: 'com.google.android.youtube',
    appName: 'YouTube',
    category: 'ENTERTAINMENT',
    dailyLimitMinutes: 30,
    blocked: false,
  },
  {
    packageName: 'com.android.chrome',
    appName: 'Chrome Browser',
    category: 'GENERAL',
    dailyLimitMinutes: 60,
    blocked: false,
  },
  {
    packageName: 'com.instagram.android',
    appName: 'Instagram',
    category: 'SOCIAL',
    dailyLimitMinutes: 20,
    blocked: false,
  },
  {
    packageName: 'com.roblox.client',
    appName: 'Roblox',
    category: 'GAMES',
    dailyLimitMinutes: 30,
    blocked: false,
  },
  {
    packageName: 'com.zhiliaoapp.musically',
    appName: 'TikTok',
    category: 'SOCIAL',
    dailyLimitMinutes: null,
    blocked: true,
  },
];

function formatTimestamp(ts?: Timestamp): string {
  if (!ts) return 'Just now';
  try {
    return ts.toDate().toLocaleString(undefined, {
      month: 'short',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return 'Recent';
  }
}

export const LiveCloudFamilyConsole: React.FC = () => {
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);

  const [family, setFamily] = useState<FamilyDoc | null>(null);
  const [familyLoaded, setFamilyLoaded] = useState(false);
  const [children, setChildren] = useState<ChildProfileDoc[]>([]);
  const [devices, setDevices] = useState<ChildDeviceDoc[]>([]);
  const [policyHistory, setPolicyHistory] = useState<PolicyRevisionDoc[]>([]);
  const [pairingSessions, setPairingSessions] = useState<PairingSessionDoc[]>([]);
  const [requests, setRequests] = useState<ExtraTimeRequestDoc[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogDoc[]>([]);
  const [syncCursors, setSyncCursors] = useState<SyncCursorDoc[]>([]);
  const [telemetryEvents, setTelemetryEvents] = useState<TelemetryEventDoc[]>([]);
  const [members, setMembers] = useState<FamilyMemberDoc[]>([]);
  const [guardianInvitations, setGuardianInvitations] = useState<GuardianInvitationDoc[]>([]);
  const [feedbackList, setFeedbackList] = useState<FeedbackEntryDoc[]>([]);

  // Phase 7: Multi-guardian invitation & onboarding state
  const [inviteRole, setInviteRole] = useState<'GUARDIAN' | 'READ_ONLY_GUARDIAN'>('GUARDIAN');
  const [inviteEmailHint, setInviteEmailHint] = useState('');
  const [latestGuardianInviteToken, setLatestGuardianInviteToken] = useState('');
  const [copiedGuardianInvite, setCopiedGuardianInvite] = useState(false);
  const [joinInviteTokenInput, setJoinInviteTokenInput] = useState('');
  const [joinedFamilyOverrideId, setJoinedFamilyOverrideId] = useState<string | null>(null);

  // Email/Password Auth State (matches Parent Mode in-app sign-in)
  const [emailInput, setEmailInput] = useState('');
  const [passwordInput, setPasswordInput] = useState('');
  const [emailAuthMode, setEmailAuthMode] = useState<'signin' | 'signup'>('signin');
  const [showDeleteFamilyConfirm, setShowDeleteFamilyConfirm] = useState(false);
  const [deleteFamilyProgress, setDeleteFamilyProgress] = useState<string | null>(null);
  const [showDeleteAccountConfirm, setShowDeleteAccountConfirm] = useState(false);
  const [deleteAccountPassword, setDeleteAccountPassword] = useState('');
  const [deleteOwnedFamilyWithAccount, setDeleteOwnedFamilyWithAccount] = useState(true);
  const [deleteAccountError, setDeleteAccountError] = useState<string | null>(null);

  const [selectedChildId, setSelectedChildId] = useState<string | null>(null);
  const [activeSection, setActiveSection] = useState<ConsoleSection>('overview');
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  // Onboarding wizard state (v3.1 Pilot Gate)
  const [dpdpAccepted, setDpdpAccepted] = useState(false);
  const [onboardFamilyName, setOnboardFamilyName] = useState('My Family');
  const [onboardPilotCode, setOnboardPilotCode] = useState('');
  const [onboardPin, setOnboardPin] = useState('2468');
  const [onboardChildName, setOnboardChildName] = useState('Aarav');
  const [onboardAgeBand, setOnboardAgeBand] = useState<AgeBand>('9_TO_12');
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  // Add & Edit Child Modal
  const [showAddChild, setShowAddChild] = useState(false);
  const [newChildName, setNewChildName] = useState('');
  const [newChildAgeBand, setNewChildAgeBand] = useState<AgeBand>('9_TO_12');
  const [editingChild, setEditingChild] = useState<ChildProfileDoc | null>(null);
  const [editChildName, setEditChildName] = useState('');
  const [editChildAgeBand, setEditChildAgeBand] = useState<AgeBand>('9_TO_12');
  const [editChildStatus, setEditChildStatus] = useState<'ACTIVE' | 'ARCHIVED'>('ACTIVE');

  // Device Rename inline state
  const [renamingDeviceId, setRenamingDeviceId] = useState<string | null>(null);
  const [renameDeviceDraft, setRenameDeviceDraft] = useState('');

  // v3.1 Parent Feedback Centre state (FR-11, FR-12 & Phase 9 preview parity + pagination)
  const [fbCategory, setFbCategory] = useState<FeedbackCategory>('BUG_REPORT');
  const [fbDescription, setFbDescription] = useState('');
  const [fbDiagnosticsOptIn, setFbDiagnosticsOptIn] = useState(false);
  const [fbDiagnosticsConsent, setFbDiagnosticsConsent] = useState(false);
  const [fbErrorCode, setFbErrorCode] = useState('');
  const [fbDiagnosticNote, setFbDiagnosticNote] = useState('');
  const [fbDiagCapturedAtIso, setFbDiagCapturedAtIso] = useState('');
  const [fbVisibleLimit, setFbVisibleLimit] = useState(10);

  // Separated v3.1 Pairing Modals
  // 1) Isolated Single-Use 15-Min Child Pairing Session (FGCHILD31: - ZERO Guardian tokens)
  const [showChildPairModal, setShowChildPairModal] = useState(false);
  const [activeChildPairPayload, setActiveChildPairPayload] = useState<string>('');
  const [activeChildPairSessionId, setActiveChildPairSessionId] = useState<string>('');
  const [activeChildPairExpiresAtMs, setActiveChildPairExpiresAtMs] = useState<number>(0);

  // 2) Guardian-Only Parent Android APK Link Modal (FGPARENT2: - Renewable Guardian refresh token)
  const [showParentLinkModal, setShowParentLinkModal] = useState(false);
  const [parentLinkPayload, setParentLinkPayload] = useState<string>('');
  const [copiedPair, setCopiedPair] = useState(false);

  // Rules & Search state
  const [appSearch, setAppSearch] = useState('');
  const [newCustomPkg, setNewCustomPkg] = useState('');
  const [newCustomAppName, setNewCustomAppName] = useState('');
  const [newCustomCategory, setNewCustomCategory] =
    useState<AppRuleItem['category']>('GAMES');
  const [newBlockedDomain, setNewBlockedDomain] = useState('');

  // P1 FR-022 Focus Schedule editor state
  const [newSchedLabel, setNewSchedLabel] = useState('');
  const [newSchedStart, setNewSchedStart] = useState('16:00');
  const [newSchedEnd, setNewSchedEnd] = useState('18:00');
  const [newSchedMode, setNewSchedMode] =
    useState<CanonicalScheduleWindow['mode']>('BLOCK_GAMES_SOCIAL');
  const [newSchedDays, setNewSchedDays] = useState<number[]>([1, 2, 3, 4, 5]);

  // P1 FR-033 Bulk Domain Import/Export state
  const [bulkDomainText, setBulkDomainText] = useState('');
  const [bulkDomainFeedback, setBulkDomainFeedback] = useState<string | null>(null);

  // P1 FR-034 Guardian Notification Preferences state
  const [notifPrefsDraft, setNotifPrefsDraft] = useState<GuardianNotificationPrefs>(
    DEFAULT_NOTIFICATION_PREFS
  );

  // Audit filter & PIN update
  const [auditSeverityFilter, setAuditSeverityFilter] = useState<
    'ALL' | 'INFO' | 'WARNING' | 'CRITICAL'
  >('ALL');
  const [auditSearch, setAuditSearch] = useState('');
  const [newGuardianPin, setNewGuardianPin] = useState('');

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage((cur) => (cur === msg ? null : cur));
    }, 3200);
  };

  useEffect(() => {
    const interval = setInterval(
      () => setNowMs(Date.now()),
      showChildPairModal || activeSection === 'requests' ? 1000 : 30_000
    );
    return () => clearInterval(interval);
  }, [showChildPairModal, activeSection]);

  useEffect(() => {
    if (family?.notificationPrefs) {
      setNotifPrefsDraft({
        ...DEFAULT_NOTIFICATION_PREFS,
        ...family.notificationPrefs,
      });
    } else {
      setNotifPrefsDraft(DEFAULT_NOTIFICATION_PREFS);
    }
  }, [family]);

  useEffect(() => {
    const unsub = onAuthStateChanged(auth, (nextUser) => {
      setUser(nextUser);
      setAuthReady(true);
      if (!nextUser) {
        setFamily(null);
        setFamilyLoaded(false);
        setChildren([]);
        setDevices([]);
        setPolicyHistory([]);
        setPairingSessions([]);
        setRequests([]);
        setAuditLogs([]);
      }
    });
    return () => unsub();
  }, []);

  // Resolve guardian's single family deterministically via guardianFamilyIndex/{uid}
  // with safe one-time v3.0 grandfathering (limit 2) and explicit multi-family anomaly halt.
  useEffect(() => {
    if (!authReady || !user) return;
    let active = true;
    let unsubFamily: (() => void) | null = null;

    const subscribeToFamily = (familyId: string) => {
      const famRef = doc(db, 'families', familyId);
      unsubFamily = onSnapshot(
        famRef,
        (docSnap) => {
          if (!active) return;
          if (docSnap.exists()) {
            const loaded = { id: docSnap.id, ...(docSnap.data() as Omit<FamilyDoc, 'id'>) };
            setFamily(loaded);
            if (!loaded.hmacSecretHex) {
              const secret = generateHmacSecretHex();
              void updateDoc(doc(db, 'families', loaded.id), {
                hmacSecretHex: secret,
                updatedAt: serverTimestamp(),
              }).catch((e) => console.warn('Backfill hmacSecretHex skipped:', e));
            }
          } else {
            setFamily(null);
          }
          setFamilyLoaded(true);
        },
        (err) => handleFirestoreError(err, OperationType.GET, `families/${familyId}`)
      );
    };

    const resolveOwnership = async () => {
      try {
        const indexRef = doc(db, 'guardianFamilyIndex', user.uid);
        const indexSnap = await getDoc(indexRef);
        if (!active) return;

        if (indexSnap.exists()) {
          const indexedFamilyId = String(indexSnap.data()?.familyId || '').trim();
          if (indexedFamilyId) {
            subscribeToFamily(indexedFamilyId);
            return;
          }
        }

        // One-time v3.0 grandfathering check (limit 2 to detect legacy duplicates)
        const legacySnap = await getDocs(
          query(collection(db, 'families'), where('ownerUid', '==', user.uid), limit(2))
        );
        if (!active) return;

        if (legacySnap.size > 1) {
          const ids = legacySnap.docs.map((d) => d.id).join(', ');
          setAuthError(
            `Multiple legacy family workspaces detected (${ids}). Automatic selection is blocked to prevent data loss — contact pilot support to reconcile your account.`
          );
          setFamily(null);
          setFamilyLoaded(true);
          return;
        }

        if (legacySnap.size === 1) {
          const legacyId = legacySnap.docs[0].id;
          try {
            await setDoc(indexRef, {
              ownerUid: user.uid,
              familyId: legacyId,
              bootstrapMode: 'GRANDFATHERED_V30',
              createdAt: serverTimestamp(),
              updatedAt: serverTimestamp(),
            });
          } catch (idxErr) {
            // Re-check in case another tab completed the exact same grandfathering write concurrently
            const recheck = await getDoc(indexRef);
            if (!recheck.exists() || recheck.data()?.familyId !== legacyId) {
              throw idxErr;
            }
          }
          subscribeToFamily(legacyId);
          return;
        }

        // Phase 7: Check if user is an ACTIVE secondary guardian member in a family
        if (joinedFamilyOverrideId) {
          subscribeToFamily(joinedFamilyOverrideId);
          return;
        }
        try {
          const memberSnap = await getDocs(
            query(
              collectionGroup(db, 'members'),
              where('uid', '==', user.uid),
              where('status', '==', 'ACTIVE'),
              limit(1)
            )
          );
          if (!active) return;
          if (!memberSnap.empty) {
            const memberFamilyId = String(memberSnap.docs[0].data()?.familyId || '').trim();
            if (memberFamilyId) {
              subscribeToFamily(memberFamilyId);
              return;
            }
          }
        } catch {
          // Non-fatal if user has no secondary guardian memberships yet
        }

        setFamily(null);
        setFamilyLoaded(true);
      } catch (err) {
        handleFirestoreError(err, OperationType.GET, `guardianFamilyIndex/${user.uid}`);
      }
    };

    void resolveOwnership();
    return () => {
      active = false;
      if (unsubFamily) unsubFamily();
    };
  }, [authReady, user, joinedFamilyOverrideId]);

  // Listen to subcollections once family exists
  useEffect(() => {
    if (!authReady || !user || !family) return;
    const fid = family.id;
    const ownerUid = family.ownerUid;
    const isOwner = ownerUid === user.uid;

    const childrenPath = `families/${fid}/children`;
    const unsubChildren = onSnapshot(
      query(
        collection(db, childrenPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs.map((d) => ({
          id: d.id,
          ...(d.data() as Omit<ChildProfileDoc, 'id'>),
        }));
        setChildren(list);
        if (list.length > 0) {
          setSelectedChildId((prev) =>
            prev && list.some((c) => c.id === prev) ? prev : list[0].id
          );
        }
      },
      (err) => handleFirestoreError(err, OperationType.LIST, childrenPath)
    );

    const devicesPath = `families/${fid}/devices`;
    const unsubDevices = onSnapshot(
      query(
        collection(db, devicesPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        setDevices(
          snap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as Omit<ChildDeviceDoc, 'id'>),
          }))
        );
      },
      (err) => handleFirestoreError(err, OperationType.LIST, devicesPath)
    );

    const policiesPath = `families/${fid}/policies`;
    const unsubPolicies = onSnapshot(
      query(
        collection(db, policiesPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<PolicyRevisionDoc, 'id'>),
          }))
          .sort((a, b) => b.version - a.version);
        setPolicyHistory(list);
      },
      (err) => handleFirestoreError(err, OperationType.LIST, policiesPath)
    );

    const pairingPath = `families/${fid}/pairingSessions`;
    const unsubPairing = onSnapshot(
      query(
        collection(db, pairingPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<PairingSessionDoc, 'id'>),
          }))
          .sort(
            (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
          );
        setPairingSessions(list);
      },
      (err) => handleFirestoreError(err, OperationType.LIST, pairingPath)
    );

    const requestsPath = `families/${fid}/requests`;
    const unsubRequests = onSnapshot(
      query(
        collection(db, requestsPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<ExtraTimeRequestDoc, 'id'>),
          }))
          .sort(
            (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
          );
        setRequests(list);
      },
      (err) => handleFirestoreError(err, OperationType.LIST, requestsPath)
    );

    const auditPath = `families/${fid}/auditLogs`;
    const unsubAudit = onSnapshot(
      query(
        collection(db, auditPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<AuditLogDoc, 'id'>),
          }))
          .sort(
            (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
          );
        setAuditLogs(list);
      },
      (err) => handleFirestoreError(err, OperationType.LIST, auditPath)
    );

    const cursorsPath = `families/${fid}/syncCursors`;
    const unsubCursors = onSnapshot(
      query(
        collection(db, cursorsPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        setSyncCursors(
          snap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as Omit<SyncCursorDoc, 'id'>),
          }))
        );
      },
      () => {
        // Non-fatal if syncCursors collection is empty or newly deployed
      }
    );

    const telemetryPath = `families/${fid}/telemetry`;
    const unsubTelemetry = onSnapshot(
      query(
        collection(db, telemetryPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<TelemetryEventDoc, 'id'>),
          }))
          .sort(
            (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
          );
        setTelemetryEvents(list);
      },
      () => {
        // Non-fatal if telemetry collection is empty
      }
    );

    const membersPath = `families/${fid}/members`;
    const unsubMembers = onSnapshot(
      query(
        collection(db, membersPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        setMembers(
          snap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as Omit<FamilyMemberDoc, 'id'>),
          }))
        );
      },
      () => {
        // Non-fatal for grandfathered v3.0 families before members doc backfill
      }
    );

    const unsubInvites = isOwner
      ? onSnapshot(
          query(
            collection(db, `families/${fid}/guardianInvitations`),
            where('ownerUid', '==', ownerUid),
            where('familyId', '==', fid)
          ),
          (snap) => {
            const list = snap.docs
              .map((d) => ({
                id: d.id,
                ...(d.data() as Omit<GuardianInvitationDoc, 'id'>),
              }))
              .sort(
                (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
              );
            setGuardianInvitations(list);
          },
          () => {
            setGuardianInvitations([]);
          }
        )
      : () => {};

    const feedbackPath = `families/${fid}/feedback`;
    const unsubFeedback = onSnapshot(
      query(
        collection(db, feedbackPath),
        where('ownerUid', '==', ownerUid),
        where('familyId', '==', fid)
      ),
      (snap) => {
        const list = snap.docs
          .map((d) => ({
            id: d.id,
            ...(d.data() as Omit<FeedbackEntryDoc, 'id'>),
          }))
          .sort(
            (a, b) => (b.createdAt?.toMillis() || 0) - (a.createdAt?.toMillis() || 0)
          );
        setFeedbackList(list);
      },
      () => {
        // Non-fatal if feedback collection is empty
      }
    );

    return () => {
      unsubChildren();
      unsubDevices();
      unsubPolicies();
      unsubPairing();
      unsubRequests();
      unsubAudit();
      unsubCursors();
      unsubTelemetry();
      unsubMembers();
      unsubInvites();
      unsubFeedback();
    };
  }, [authReady, user, family]);

  const currentMemberRecord = useMemo(
    () => (user ? members.find((m) => m.uid === user.uid) || null : null),
    [members, user]
  );

  const isPrimaryGuardian = Boolean(
    user && family && family.ownerUid === user.uid
  );

  const currentGuardianRole: 'PRIMARY_GUARDIAN' | 'GUARDIAN' | 'READ_ONLY_GUARDIAN' =
    isPrimaryGuardian
      ? 'PRIMARY_GUARDIAN'
      : currentMemberRecord?.role || 'READ_ONLY_GUARDIAN';

  const selectedChild = useMemo(
    () => children.find((c) => c.id === selectedChildId) || children[0] || null,
    [children, selectedChildId]
  );

  const selectedChildPolicyHistory = useMemo(
    () =>
      selectedChild
        ? policyHistory.filter((p) => p.childId === selectedChild.id)
        : [],
    [policyHistory, selectedChild]
  );

  const activeChildPairingSession = useMemo(
    () =>
      activeChildPairSessionId
        ? pairingSessions.find((s) => s.id === activeChildPairSessionId) || null
        : null,
    [pairingSessions, activeChildPairSessionId]
  );

  const selectedChildDevices = useMemo(
    () =>
      selectedChild
        ? devices.filter((d) => d.childId === selectedChild.id && d.status !== 'REVOKED')
        : [],
    [devices, selectedChild]
  );

  // Merge child device's real installed apps with configured app rules
  const mergedAppRoster = useMemo(() => {
    if (!selectedChild) return [];
    const ruleMap = new Map<string, AppRuleItem>();
    for (const rule of selectedChild.appRules || []) {
      ruleMap.set(rule.packageName, rule);
    }

    const installedMap = new Map<string, InstalledAppItem>();
    for (const dev of selectedChildDevices) {
      for (const app of dev.installedApps || []) {
        if (!installedMap.has(app.packageName)) {
          installedMap.set(app.packageName, app);
        }
      }
    }

    const combined: Array<AppRuleItem & { fromChildDevice: boolean; usedToday: number }> = [];
    const seen = new Set<string>();

    for (const [pkg, inst] of installedMap.entries()) {
      const existingRule = ruleMap.get(pkg);
      combined.push({
        packageName: pkg,
        appName: existingRule?.appName || inst.appName,
        category: existingRule?.category || inst.category || 'GENERAL',
        dailyLimitMinutes: existingRule?.dailyLimitMinutes ?? null,
        blocked: existingRule?.blocked ?? false,
        fromChildDevice: true,
        usedToday: inst.usedMinutesToday || 0,
      });
      seen.add(pkg);
    }

    for (const rule of selectedChild.appRules || []) {
      if (!seen.has(rule.packageName)) {
        combined.push({
          ...rule,
          fromChildDevice: false,
          usedToday: 0,
        });
      }
    }

    const q = appSearch.trim().toLowerCase();
    return combined.filter(
      (item) =>
        !q ||
        item.appName.toLowerCase().includes(q) ||
        item.packageName.toLowerCase().includes(q) ||
        item.category.toLowerCase().includes(q)
    );
  }, [selectedChild, selectedChildDevices, appSearch]);

  const appendAudit = async (
    fid: string,
    uid: string,
    action: string,
    severity: 'INFO' | 'WARNING' | 'CRITICAL',
    target: string,
    details: string
  ) => {
    const logId = sanitizeFirestoreId(`log_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`);
    const path = `families/${fid}/auditLogs/${logId}`;
    try {
      await setDoc(doc(db, 'families', fid, 'auditLogs', logId), {
        familyId: fid,
        ownerUid: uid,
        actorType: 'GUARDIAN',
        action: action.slice(0, 64),
        severity,
        target: target.slice(0, 100),
        details: details.slice(0, 300),
        createdAt: serverTimestamp(),
      });
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, path);
    }
  };

  const handleGoogleSignIn = async () => {
    setAuthError(null);
    setBusyAction('signin');
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (err: any) {
      setAuthError(err?.message || 'Google sign-in was cancelled or blocked.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleEmailPasswordAuth = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!emailInput.trim() || passwordInput.length < 6) return;
    setAuthError(null);
    setBusyAction('email_auth');
    try {
      if (emailAuthMode === 'signup') {
        const cred = await createUserWithEmailAndPassword(auth, emailInput.trim(), passwordInput);
        await sendEmailVerification(cred.user);
        showToast('Account created! Please verify your email address via the link sent to your inbox.');
      } else {
        await signInWithEmailAndPassword(auth, emailInput.trim(), passwordInput);
      }
      setPasswordInput('');
    } catch (err: any) {
      setAuthError(err?.message || 'Email authentication failed.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleResendVerificationEmail = async () => {
    if (!auth.currentUser) return;
    setBusyAction('resend_verify');
    try {
      await sendEmailVerification(auth.currentUser);
      showToast(`Verification email sent to ${auth.currentUser.email}.`);
    } catch (err: any) {
      setAuthError(err?.message || 'Unable to send verification email.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleRefreshVerifiedUser = async () => {
    if (!auth.currentUser) return;
    setBusyAction('refresh_verify');
    try {
      await auth.currentUser.reload();
      await auth.currentUser.getIdToken(true);
      setUser({ ...auth.currentUser } as User);
      if (auth.currentUser.emailVerified) {
        showToast('Email verified! Loading your family workspace.');
      } else {
        setAuthError('Email is still unverified. Click the link in your inbox, then retry.');
      }
    } finally {
      setBusyAction(null);
    }
  };

  const handleForgotPassword = async () => {
    const email = emailInput.trim();
    if (!email) {
      setAuthError('Enter your Guardian email address above, then click Forgot Password.');
      return;
    }
    setAuthError(null);
    setBusyAction('reset_pwd');
    try {
      await sendPasswordResetEmail(auth, email);
      showToast(`Password reset link sent to ${email}.`);
    } catch (err: any) {
      setAuthError(err?.message || 'Unable to send password reset email.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleSignOut = async () => {
    await signOut(auth);
  };

  /**
   * FG30-FR-030: Portable secret-scrubbed JSON export (zero tokens, PIN hashes, or secrets).
   */
  const handleExportPrivacyJson = () => {
    if (!family) return;
    const payload = {
      exportSchema: 'familyguard-privacy-export-v3.0',
      exportedAtIso: new Date().toISOString(),
      copyright: 'Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.',
      family: {
        id: family.id,
        familyName: family.familyName,
        guardianDisplayName: family.guardianDisplayName,
        dpdpConsentAccepted: family.dpdpConsentAccepted,
        dpdpConsentVersion: family.dpdpConsentVersion,
      },
      children: children.map((c) => ({
        id: c.id,
        displayName: c.displayName,
        ageBand: c.ageBand,
        policyVersion: c.policyVersion,
        dailyTotalLimitMinutes: c.dailyTotalLimitMinutes,
        bedtimeEnabled: c.bedtimeEnabled,
        vpnFilterEnabled: c.vpnFilterEnabled,
        blockedDomains: c.blockedDomains,
        allowedDomains: c.allowedDomains,
      })),
      devices: devices.map((d) => ({
        id: d.id,
        childId: d.childId,
        deviceName: d.deviceName,
        osVersion: d.osVersion,
        agentVersion: d.agentVersion,
        provisioningMode: d.provisioningMode,
        status: d.status,
        enforcedPolicyVersion: d.enforcedPolicyVersion ?? d.appliedPolicyVersion,
      })),
      syncCursors: syncCursors.map((s) => ({
        deviceId: s.deviceId,
        role: s.role,
        lastReconciledPolicyVersion: s.lastReconciledPolicyVersion,
        pendingOutboxCount: s.pendingOutboxCount,
        transportMode: s.transportMode,
      })),
      auditLogs: auditLogs.slice(0, 100).map((a) => ({
        action: a.action,
        severity: a.severity,
        target: a.target,
        details: a.details,
        createdAt: a.createdAt?.toDate().toISOString() ?? null,
      })),
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `familyguard-privacy-export-${family.id}.json`;
    a.click();
    URL.revokeObjectURL(url);
    showToast('Downloaded secret-scrubbed privacy export JSON.');
  };

  /**
   * Phase 8 (FR-15 / FG30-FR-030): Complete, Resumable, Verified 5-Stage Family Closure.
   * 1. Apply irreversible CLOSING lock on families/{fid}.
   * 2. Paginate & revoke all active bound devices + deviceAuth bindings.
   * 3. Paginate (limit 200 + startAfter) and batch-delete all 13 listable subcollections + deterministic guardianSecurity/{ownerUid}.
   * 4. Post-delete paginated verification across all 14 subcollections (fail-closed if anything remains).
   * 5. Atomic commit deleting families/{fid} + guardianFamilyIndex/{ownerUid}.
   */
  const executeVerifiedFamilyDeletion = async (
    fid: string,
    ownerUid: string,
    currentStatus?: string
  ): Promise<{ ok: boolean; deletedCount: number; devicesRevoked: number; message: string }> => {
    const famRef = doc(db, 'families', fid);

    // Stage 1: Irreversible CLOSING lock (resumable if already CLOSING)
    setDeleteFamilyProgress('Stage 1/5: Locking workspace (CLOSING)...');
    if (currentStatus !== 'CLOSING') {
      await updateDoc(famRef, {
        status: 'CLOSING',
        closingInitiatedAt: serverTimestamp(),
        deletionCheckpoint: 'REVOKING_DEVICES',
        updatedAt: serverTimestamp(),
      });
    } else {
      await updateDoc(famRef, {
        deletionCheckpoint: 'RESUMING_REVOCATION',
        updatedAt: serverTimestamp(),
      });
    }

    // Stage 2: Paginated device & deviceAuth revocation
    setDeleteFamilyProgress('Stage 2/5: Revoking bound child devices...');
    let devicesRevoked = 0;
    for (const revSub of ['devices', 'deviceAuth'] as const) {
      let lastDoc: QueryDocumentSnapshot | null = null;
      let hasMore = true;
      let guardPages = 0;
      while (hasMore && guardPages < 100) {
        guardPages += 1;
        const q: Query = lastDoc
          ? query(
              collection(db, 'families', fid, revSub),
              where('ownerUid', '==', ownerUid),
              where('familyId', '==', fid),
              startAfter(lastDoc),
              limit(200)
            )
          : query(
              collection(db, 'families', fid, revSub),
              where('ownerUid', '==', ownerUid),
              where('familyId', '==', fid),
              limit(200)
            );
        const snap: QuerySnapshot = await getDocs(q);
        if (snap.empty) {
          hasMore = false;
          break;
        }
        const revBatch = writeBatch(db);
        let batchOps = 0;
        for (const d of snap.docs) {
          if (d.data().status !== 'REVOKED') {
            revBatch.update(
              d.ref,
              revSub === 'devices'
                ? { status: 'REVOKED', revokedAt: serverTimestamp(), updatedAt: serverTimestamp() }
                : { status: 'REVOKED', updatedAt: serverTimestamp() }
            );
            batchOps += 1;
            if (revSub === 'devices') devicesRevoked += 1;
          }
        }
        if (batchOps > 0) {
          await revBatch.commit();
        }
        lastDoc = snap.docs[snap.docs.length - 1];
        hasMore = snap.docs.length === 200;
      }
    }

    // Stage 3: Paginated deletion across all 13 listable subcollections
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

    let deletedCount = 0;
    for (const sub of listableSubcollections) {
      let page = 0;
      while (page < 200) {
        page += 1;
        setDeleteFamilyProgress(`Stage 3/5: Deleting ${sub} (page ${page})...`);
        const snap = await getDocs(
          query(
            collection(db, 'families', fid, sub),
            where('ownerUid', '==', ownerUid),
            where('familyId', '==', fid),
            limit(200)
          )
        );
        if (snap.empty) break;
        const batch = writeBatch(db);
        snap.docs.forEach((d) => batch.delete(d.ref));
        await batch.commit();
        deletedCount += snap.docs.length;
        if (snap.docs.length < 200) break;
      }
      await updateDoc(famRef, {
        deletionCheckpoint: `CLEARED:${sub}`.slice(0, 120),
        updatedAt: serverTimestamp(),
      });
    }

    // Stage 3b: Deterministic direct deletion of non-listable guardianSecurity/{ownerUid} vault
    setDeleteFamilyProgress('Stage 3/5: Deleting guardian PIN vault...');
    const secRef = doc(db, 'families', fid, 'guardianSecurity', ownerUid);
    const secSnap = await getDoc(secRef);
    if (secSnap.exists()) {
      await deleteDoc(secRef);
      deletedCount += 1;
    }

    // Stage 4: Post-delete paginated verification across all 14 subcollections (fail-closed)
    setDeleteFamilyProgress('Stage 4/5: Verifying all 14 subcollections are empty...');
    await updateDoc(famRef, {
      deletionCheckpoint: 'VERIFYING_EMPTY',
      updatedAt: serverTimestamp(),
    });
    const residual: string[] = [];
    for (const sub of listableSubcollections) {
      const checkSnap = await getDocs(
        query(
          collection(db, 'families', fid, sub),
          where('ownerUid', '==', ownerUid),
          where('familyId', '==', fid),
          limit(1)
        )
      );
      if (!checkSnap.empty) {
        residual.push(sub);
      }
    }
    const secVerifySnap = await getDoc(secRef);
    if (secVerifySnap.exists()) {
      residual.push('guardianSecurity');
    }

    if (residual.length > 0) {
      return {
        ok: false,
        deletedCount,
        devicesRevoked,
        message: `Post-delete verification found residual records in: ${residual.join(', ')}. Family remains locked in CLOSING; click Delete again to resume.`,
      };
    }

    // Stage 5: Atomic deletion of family root + deterministic guardianFamilyIndex/{ownerUid}
    setDeleteFamilyProgress('Stage 5/5: Removing family root and ownership index...');
    const rootDeleteBatch = writeBatch(db);
    rootDeleteBatch.delete(famRef);
    rootDeleteBatch.delete(doc(db, 'guardianFamilyIndex', ownerUid));
    await rootDeleteBatch.commit();

    return {
      ok: true,
      deletedCount,
      devicesRevoked,
      message: `Family locked (CLOSING), ${devicesRevoked} devices revoked, ${deletedCount} records deleted across 14 verified subcollections, and root/index permanently erased.`,
    };
  };

  const handleDeleteEntireFamily = async () => {
    if (!user || !family) return;
    if (family.ownerUid !== user.uid) {
      showToast('Only the Primary Guardian owner may permanently delete the family workspace.');
      return;
    }
    setBusyAction('delete_family');
    const fid = family.id;
    try {
      const result = await executeVerifiedFamilyDeletion(fid, user.uid, family.status);
      if (result.ok) {
        setFamily(null);
        setShowDeleteFamilyConfirm(false);
        setDeleteFamilyProgress(null);
        showToast(result.message);
      } else {
        setDeleteFamilyProgress(result.message);
        showToast(result.message);
      }
    } catch (err) {
      setDeleteFamilyProgress(null);
      handleFirestoreError(err, OperationType.DELETE, `families/${fid}`);
    } finally {
      setBusyAction(null);
    }
  };

  /**
   * Phase 8: Distinct Firebase Auth Account Deletion Flow.
   * Requires recent re-authentication (Email/Password or Google popup) before calling deleteUser(user),
   * optionally running verified 5-stage family deletion first so no orphaned workspace remains.
   */
  const handleDeleteAuthAccount = async () => {
    if (!user) return;
    setBusyAction('delete_account');
    setDeleteAccountError(null);
    try {
      const usesPassword = user.providerData.some((p) => p.providerId === 'password');
      const usesGoogle = user.providerData.some((p) => p.providerId === 'google.com');

      if (usesPassword) {
        if (!user.email || !deleteAccountPassword.trim()) {
          setDeleteAccountError('Enter your current account password to complete recent re-authentication.');
          return;
        }
        const credential = EmailAuthProvider.credential(user.email, deleteAccountPassword);
        await reauthenticateWithCredential(user, credential);
      } else if (usesGoogle) {
        await reauthenticateWithPopup(user, googleProvider);
      }

      if (deleteOwnedFamilyWithAccount && family && family.ownerUid === user.uid) {
        const famRes = await executeVerifiedFamilyDeletion(family.id, user.uid, family.status);
        if (!famRes.ok) {
          setDeleteAccountError(
            `Account was NOT deleted because family deletion did not finish: ${famRes.message}`
          );
          return;
        }
        setFamily(null);
      }

      await deleteUser(user);
      setDeleteAccountPassword('');
      setShowDeleteAccountConfirm(false);
      setDeleteFamilyProgress(null);
      showToast('Firebase Auth account permanently deleted.');
    } catch (err: unknown) {
      const code = typeof err === 'object' && err !== null && 'code' in err ? String((err as { code?: string }).code) : '';
      if (code === 'auth/requires-recent-login') {
        setDeleteAccountError(
          'Firebase requires a more recent sign-in before deleting this account. Re-enter your password or sign in again and retry.'
        );
      } else if (code === 'auth/wrong-password' || code === 'auth/invalid-credential') {
        setDeleteAccountError('Current password is incorrect. Re-authentication failed.');
      } else if (code === 'auth/popup-closed-by-user') {
        setDeleteAccountError('Google re-authentication popup was closed before completing.');
      } else {
        setDeleteAccountError(err instanceof Error ? err.message : 'Account deletion failed. Please retry.');
      }
    } finally {
      setBusyAction(null);
    }
  };

  const handleCompleteOnboarding = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user) return;
    if (!dpdpAccepted) {
      setAuthError('Please accept the privacy & DPDP parental consent notice to continue.');
      return;
    }
    const cleanPin = onboardPin.replace(/\D/g, '');
    if (cleanPin.length < 4 || cleanPin.length > 6) {
      setAuthError('Guardian anti-tamper PIN must be 4 to 6 digits.');
      return;
    }
    setAuthError(null);
    setBusyAction('onboard');

    try {
      // Phase 9: Check strictly UID-only platformAdmin/{uid} allowlist (zero hardcoded email bypass)
      let isAdminBootstrap = false;
      try {
        const adminSnap = await getDoc(doc(db, 'platformAdmin', user.uid));
        isAdminBootstrap =
          adminSnap.exists() &&
          resolveVerifiedPlatformAdminRole(adminSnap.data() as Record<string, unknown>) !== null;
      } catch {
        isAdminBootstrap = false;
      }

      const normalizedInvite = normalizePilotInviteCode(onboardPilotCode);
      let invDocId: string | null = null;
      let invCodeHash: string | null = null;

      if (normalizedInvite.length > 0) {
        if (normalizedInvite.length < 6) {
          setAuthError('Pilot invitation code appears incomplete. Enter the full code (e.g. FG31-XXXX-XXXX-XXXX).');
          return;
        }
        invCodeHash = await computePilotInviteHash(normalizedInvite);
        invDocId = await derivePilotInviteDocId(normalizedInvite);
        const invSnap = await getDoc(doc(db, 'pilotInvitations', invDocId));
        if (!invSnap.exists()) {
          setAuthError('Invalid pilot invitation code. Check the code provided by the pilot coordinator.');
          return;
        }
        const invData = invSnap.data();
        if (invData.status !== 'AVAILABLE') {
          setAuthError(`This pilot invitation code is no longer available (status: ${invData.status}).`);
          return;
        }
        const expMs = (invData.expiresAt as Timestamp | undefined)?.toMillis() ?? 0;
        if (expMs > 0 && expMs < Date.now()) {
          setAuthError('This pilot invitation code has expired. Request a new code from the pilot coordinator.');
          return;
        }
      } else if (!isAdminBootstrap) {
        setAuthError(
          'A single-use Pilot Invitation Code is required for new v3.1 family enrollment (100-family pilot cap).'
        );
        return;
      }

      if (!isValidAgeBand(onboardAgeBand)) {
        setAuthError('Invalid child age band selected. Choose UNDER_9, 9_TO_12, 13_TO_15, or 16_PLUS.');
        return;
      }

      const fid = await deriveDeterministicFamilyId(user.uid);
      const childId = 'child-primary-01';
      const policyId = sanitizeFirestoreId(`pol_${childId}_v1`);
      const pinHash = await hashGuardianPin(cleanPin);
      const syncCode = generateSyncCode();
      const hmacSecretHex = generateHmacSecretHex();
      const preset = AGE_BAND_PRESETS[onboardAgeBand];
      const blockedDomains = ['tiktok.com', 'omegle.com'];
      const allowedDomains = ['wikipedia.org', 'khanacademy.org', 'duolingo.com'];
      const bootstrapMode = invDocId ? 'PILOT_ENROLLMENT' : 'ADMIN_BOOTSTRAP';

      const { policyChecksum, policySignature } = await signPolicySnapshot(
        {
          version: 1,
          familyId: fid,
          childId,
          dailyTotalLimitMinutes: preset.dailyLimit,
          instantLockActive: false,
          bedtimeEnabled: true,
          bedtimeWeekdayStart: preset.weekdayStart,
          bedtimeWeekdayEnd: preset.weekdayEnd,
          bedtimeWeekendStart: preset.weekendStart,
          bedtimeWeekendEnd: preset.weekendEnd,
          categoryLimits: preset.categoryLimits,
          appRules: DEFAULT_STARTER_APPS,
          blockedDomains,
          allowedDomains,
          vpnFilterEnabled: true,
        },
        hmacSecretHex
      );

      // Single Atomic Commit: Claim single-use pilot invitation + Create guardianFamilyIndex + Create family root + PRIMARY_GUARDIAN member + Initial child (exact ageBand) + Initial policy v1
      const familyPath = `families/${fid}`;
      try {
        const atomicBatch = writeBatch(db);
        if (invDocId && invCodeHash) {
          atomicBatch.update(doc(db, 'pilotInvitations', invDocId), {
            status: 'CLAIMED',
            claimProof: invCodeHash,
            claimedByUid: user.uid,
            claimedFamilyId: fid,
            claimedAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          });
        }

        atomicBatch.set(doc(db, 'guardianFamilyIndex', user.uid), {
          ownerUid: user.uid,
          familyId: fid,
          bootstrapMode,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        const workspaceType =
          bootstrapMode === 'ADMIN_BOOTSTRAP' ? 'INTERNAL_TEST' : 'PILOT_EXTERNAL';
        const familyDocPayload: Record<string, unknown> = {
          ownerUid: user.uid,
          familyName: (onboardFamilyName.trim() || 'My Family').slice(0, 80),
          guardianDisplayName: (user.displayName || 'Primary Guardian').slice(0, 80),
          status: 'ACTIVE',
          workspaceType,
          dpdpConsentAccepted: true,
          dpdpConsentVersion: 'DPDP-IN-2023-v3.1',
          privacyNoticeVersion: PRIVACY_NOTICE_VERSION_V31,
          consentTimestamp: serverTimestamp(),
          syncCode,
          hmacSecretHex,
          schemaVersion: SCHEMA_VERSION_V31,
          planTier: 'FREE_STARTER',
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        };
        if (invDocId) {
          familyDocPayload.pilotInvitationId = invDocId;
        }
        atomicBatch.set(doc(db, 'families', fid), familyDocPayload);

        // Phase 4: Store Guardian PIN verifier strictly in guardian-only vault (never on Child docs)
        atomicBatch.set(doc(db, 'families', fid, 'guardianSecurity', user.uid), {
          familyId: fid,
          ownerUid: user.uid,
          guardianUid: user.uid,
          guardianPinHash: pinHash,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        atomicBatch.set(doc(db, 'families', fid, 'members', user.uid), {
          familyId: fid,
          ownerUid: user.uid,
          uid: user.uid,
          displayName: (user.displayName || user.email || 'Primary Guardian').slice(0, 80),
          role: 'PRIMARY_GUARDIAN',
          status: 'ACTIVE',
          invitedBy: user.uid,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        atomicBatch.set(doc(db, 'families', fid, 'children', childId), {
          familyId: fid,
          ownerUid: user.uid,
          displayName: (onboardChildName.trim() || 'Aarav').slice(0, 60),
          ageBand: onboardAgeBand,
          status: 'ACTIVE',
          policyVersion: 1,
          dailyTotalLimitMinutes: preset.dailyLimit,
          instantLockActive: false,
          instantLockReason: '',
          bedtimeEnabled: true,
          bedtimeWeekdayStart: preset.weekdayStart,
          bedtimeWeekdayEnd: preset.weekdayEnd,
          bedtimeWeekendStart: preset.weekendStart,
          bedtimeWeekendEnd: preset.weekendEnd,
          categoryLimits: preset.categoryLimits,
          appRules: DEFAULT_STARTER_APPS,
          blockedDomains,
          allowedDomains,
          vpnFilterEnabled: true,
          activeBonusMinutes: 0,
          activeBonusExpiresAtMs: 0,
          policyChecksum,
          policySignature,
          publishedByActor: 'WEB_CONSOLE',
          schemaVersion: SCHEMA_VERSION_V31,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });

        atomicBatch.set(doc(db, 'families', fid, 'policies', policyId), {
          familyId: fid,
          ownerUid: user.uid,
          childId,
          version: 1,
          summary: `Initial DPDP ${onboardAgeBand} policy (${preset.dailyLimit}m/day)`,
          publishedByActor: 'WEB_CONSOLE',
          rollbackFromVersion: 0,
          policyChecksum,
          policySignature,
          schemaVersion: SCHEMA_VERSION_V31,
          dailyTotalLimitMinutes: preset.dailyLimit,
          instantLockActive: false,
          bedtimeEnabled: true,
          bedtimeWeekdayStart: preset.weekdayStart,
          bedtimeWeekdayEnd: preset.weekdayEnd,
          bedtimeWeekendStart: preset.weekendStart,
          bedtimeWeekendEnd: preset.weekendEnd,
          categoryLimits: preset.categoryLimits,
          appRules: DEFAULT_STARTER_APPS,
          blockedDomains,
          allowedDomains,
          vpnFilterEnabled: true,
          createdAt: serverTimestamp(),
        });

        await atomicBatch.commit();
        // Hydrate family state immediately after atomic commit succeeds
        const createdSnap = await getDoc(doc(db, 'families', fid));
        if (createdSnap.exists()) {
          setFamily({ id: createdSnap.id, ...(createdSnap.data() as Omit<FamilyDoc, 'id'>) });
        }
      } catch (err) {
        handleFirestoreError(err, OperationType.CREATE, familyPath);
      }

      await appendAudit(
        fid,
        user.uid,
        'FAMILY_ONBOARDED_V31',
        'INFO',
        onboardChildName.trim() || 'Aarav',
        `v3.1 privacy consent accepted${invDocId ? ` (pilot invite ${invDocId} claimed atomically)` : ''}, PRIMARY_GUARDIAN role initialized, and signed policy v1 created (${onboardAgeBand}).`
      );
      showToast('FamilyGuard™ v3.1 family workspace created.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleAddChild = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family || !newChildName.trim()) return;
    setBusyAction('add_child');
    const childId = sanitizeFirestoreId(`child_${Date.now()}`);
    const preset = AGE_BAND_PRESETS[newChildAgeBand];
    const path = `families/${family.id}/children/${childId}`;
    const blockedDomains = ['tiktok.com', 'omegle.com'];
    const allowedDomains = ['wikipedia.org', 'khanacademy.org', 'duolingo.com'];

    try {
      const { policyChecksum, policySignature } = await signPolicySnapshot(
        {
          version: 1,
          familyId: family.id,
          childId,
          dailyTotalLimitMinutes: preset.dailyLimit,
          instantLockActive: false,
          bedtimeEnabled: true,
          bedtimeWeekdayStart: preset.weekdayStart,
          bedtimeWeekdayEnd: preset.weekdayEnd,
          bedtimeWeekendStart: preset.weekendStart,
          bedtimeWeekendEnd: preset.weekendEnd,
          categoryLimits: preset.categoryLimits,
          appRules: DEFAULT_STARTER_APPS,
          blockedDomains,
          allowedDomains,
          vpnFilterEnabled: true,
        },
        family.hmacSecretHex || ''
      );

      const policyId = sanitizeFirestoreId(`${childId}_v1_${Date.now()}`);
      const batch = writeBatch(db);
      batch.set(doc(db, 'families', family.id, 'children', childId), {
        familyId: family.id,
        ownerUid: user.uid,
        displayName: newChildName.trim().slice(0, 60),
        ageBand: newChildAgeBand,
        avatarId: 'avatar_default',
        status: 'ACTIVE',
        policyVersion: 1,
        dailyTotalLimitMinutes: preset.dailyLimit,
        instantLockActive: false,
        instantLockReason: '',
        bedtimeEnabled: true,
        bedtimeWeekdayStart: preset.weekdayStart,
        bedtimeWeekdayEnd: preset.weekdayEnd,
        bedtimeWeekendStart: preset.weekendStart,
        bedtimeWeekendEnd: preset.weekendEnd,
        categoryLimits: preset.categoryLimits,
        appRules: DEFAULT_STARTER_APPS,
        blockedDomains,
        allowedDomains,
        vpnFilterEnabled: true,
        activeBonusMinutes: 0,
        activeBonusExpiresAtMs: 0,
        policyChecksum,
        policySignature,
        publishedByActor: 'WEB_CONSOLE',
        schemaVersion: SCHEMA_VERSION_V31,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', family.id, 'policies', policyId), {
        familyId: family.id,
        ownerUid: user.uid,
        childId,
        version: 1,
        summary: `Initial profile policy (${newChildAgeBand}, ${preset.dailyLimit}m/day)`,
        publishedByActor: 'WEB_CONSOLE',
        rollbackFromVersion: 0,
        policyChecksum,
        policySignature,
        schemaVersion: SCHEMA_VERSION_V31,
        dailyTotalLimitMinutes: preset.dailyLimit,
        instantLockActive: false,
        bedtimeEnabled: true,
        bedtimeWeekdayStart: preset.weekdayStart,
        bedtimeWeekdayEnd: preset.weekdayEnd,
        bedtimeWeekendStart: preset.weekendStart,
        bedtimeWeekendEnd: preset.weekendEnd,
        categoryLimits: preset.categoryLimits,
        appRules: DEFAULT_STARTER_APPS,
        blockedDomains,
        allowedDomains,
        vpnFilterEnabled: true,
        createdAt: serverTimestamp(),
      });
      await batch.commit();

      await appendAudit(
        family.id,
        user.uid,
        'CHILD_PROFILE_CREATED',
        'INFO',
        newChildName.trim(),
        `Created child profile with age band ${newChildAgeBand} and signed policy v1 (${preset.dailyLimit}m/day).`
      );
      setSelectedChildId(childId);
      setNewChildName('');
      setShowAddChild(false);
      showToast(`Added ${newChildName.trim()} to ${family.familyName}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleToggleArchiveChild = async (child: ChildProfileDoc) => {
    if (!user || !family) return;
    const isCurrentlyArchived = child.status === 'ARCHIVED';
    const nextStatus = isCurrentlyArchived ? 'ACTIVE' : 'ARCHIVED';
    if (!isCurrentlyArchived) {
      const remainingActive = children.filter(
        (c) => c.id !== child.id && c.status !== 'ARCHIVED'
      ).length;
      if (remainingActive < 1) {
        showToast('At least one active child profile must remain in the family.');
        return;
      }
    }
    const path = `families/${family.id}/children/${child.id}`;
    setBusyAction(`archive_${child.id}`);
    try {
      await updateDoc(doc(db, 'families', family.id, 'children', child.id), {
        status: nextStatus,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        isCurrentlyArchived ? 'CHILD_PROFILE_RESTORED' : 'CHILD_PROFILE_ARCHIVED',
        isCurrentlyArchived ? 'INFO' : 'WARNING',
        child.displayName,
        isCurrentlyArchived
          ? `Restored child profile ${child.displayName} (${child.id}) to ACTIVE status.`
          : `Archived child profile ${child.displayName} (${child.id}) while preserving paired devices and policy history.`
      );
      showToast(
        isCurrentlyArchived
          ? `Restored ${child.displayName} to ACTIVE.`
          : `Archived ${child.displayName} (devices & policy history preserved).`
      );
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  /**
   * Atomically signs and publishes a new policy version on children/{cid} AND appends an
   * immutable revision record under policies/{policyId} for audit and one-click rollback.
   */
  const publishSignedPolicyBatch = async (
    targetChild: ChildProfileDoc,
    patch: Partial<
      Pick<
        ChildProfileDoc,
        | 'dailyTotalLimitMinutes'
        | 'instantLockActive'
        | 'instantLockReason'
        | 'bedtimeEnabled'
        | 'bedtimeWeekdayStart'
        | 'bedtimeWeekdayEnd'
        | 'bedtimeWeekendStart'
        | 'bedtimeWeekendEnd'
        | 'categoryLimits'
        | 'appRules'
        | 'scheduleWindows'
        | 'blockedDomains'
        | 'allowedDomains'
        | 'vpnFilterEnabled'
      >
    >,
    summary: string,
    rollbackFromVersion = 0
  ): Promise<number> => {
    if (!user || !family) throw new Error('Guardian session unavailable');
    const nextVersion = targetChild.policyVersion + 1;
    const merged = {
      dailyTotalLimitMinutes: patch.dailyTotalLimitMinutes ?? targetChild.dailyTotalLimitMinutes,
      instantLockActive: patch.instantLockActive ?? targetChild.instantLockActive,
      instantLockReason: patch.instantLockReason ?? targetChild.instantLockReason,
      bedtimeEnabled: patch.bedtimeEnabled ?? targetChild.bedtimeEnabled,
      bedtimeWeekdayStart: patch.bedtimeWeekdayStart ?? targetChild.bedtimeWeekdayStart,
      bedtimeWeekdayEnd: patch.bedtimeWeekdayEnd ?? targetChild.bedtimeWeekdayEnd,
      bedtimeWeekendStart: patch.bedtimeWeekendStart ?? targetChild.bedtimeWeekendStart,
      bedtimeWeekendEnd: patch.bedtimeWeekendEnd ?? targetChild.bedtimeWeekendEnd,
      categoryLimits: patch.categoryLimits ?? targetChild.categoryLimits,
      appRules: patch.appRules ?? targetChild.appRules,
      scheduleWindows: patch.scheduleWindows ?? targetChild.scheduleWindows ?? [],
      blockedDomains: patch.blockedDomains ?? targetChild.blockedDomains,
      allowedDomains: patch.allowedDomains ?? targetChild.allowedDomains,
      vpnFilterEnabled: patch.vpnFilterEnabled ?? targetChild.vpnFilterEnabled,
    };

    const { policyChecksum, policySignature } = await signPolicySnapshot(
      {
        version: nextVersion,
        familyId: family.id,
        childId: targetChild.id,
        ...merged,
      },
      family.hmacSecretHex || ''
    );

    const policyId = sanitizeFirestoreId(`${targetChild.id}_v${nextVersion}_${Date.now()}`);
    const batch = writeBatch(db);
    batch.update(doc(db, 'families', family.id, 'children', targetChild.id), {
      ...patch,
      policyVersion: nextVersion,
      policyChecksum,
      policySignature,
      publishedByActor: 'WEB_CONSOLE',
      updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, 'families', family.id, 'policies', policyId), {
      familyId: family.id,
      ownerUid: user.uid,
      childId: targetChild.id,
      version: nextVersion,
      summary: summary.slice(0, 200),
      publishedByActor: 'WEB_CONSOLE',
      rollbackFromVersion,
      policyChecksum,
      policySignature,
      dailyTotalLimitMinutes: merged.dailyTotalLimitMinutes,
      instantLockActive: merged.instantLockActive,
      bedtimeEnabled: merged.bedtimeEnabled,
      bedtimeWeekdayStart: merged.bedtimeWeekdayStart,
      bedtimeWeekdayEnd: merged.bedtimeWeekdayEnd,
      bedtimeWeekendStart: merged.bedtimeWeekendStart,
      bedtimeWeekendEnd: merged.bedtimeWeekendEnd,
      categoryLimits: merged.categoryLimits,
      appRules: merged.appRules,
      scheduleWindows: merged.scheduleWindows,
      blockedDomains: merged.blockedDomains,
      allowedDomains: merged.allowedDomains,
      vpnFilterEnabled: merged.vpnFilterEnabled,
      createdAt: serverTimestamp(),
    });
    await batch.commit();
    return nextVersion;
  };

  const handleToggleInstantLock = async () => {
    if (!user || !family || !selectedChild) return;
    const nextLocked = !selectedChild.instantLockActive;
    const path = `families/${family.id}/children/${selectedChild.id}`;
    setBusyAction('lock');
    try {
      const nextVer = await publishSignedPolicyBatch(
        selectedChild,
        {
          instantLockActive: nextLocked,
          instantLockReason: nextLocked ? 'Paused remotely by Guardian from Cloud Console' : '',
        },
        nextLocked ? 'Instant Lock enabled from Web Console' : 'Instant Lock cleared from Web Console'
      );
      await appendAudit(
        family.id,
        user.uid,
        nextLocked ? 'INSTANT_LOCK_ENABLED' : 'INSTANT_LOCK_CLEARED',
        nextLocked ? 'WARNING' : 'INFO',
        selectedChild.displayName,
        nextLocked
          ? `Instant Lock activated (Signed Policy v${nextVer}).`
          : `Instant Lock released (Signed Policy v${nextVer}).`
      );
      showToast(
        nextLocked
          ? `${selectedChild.displayName}'s devices locked (v${nextVer}).`
          : `${selectedChild.displayName}'s devices unlocked (v${nextVer}).`
      );
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleDirectBonusGrant = async (minutes: number) => {
    if (!user || !family || !selectedChild) return;
    const path = `families/${family.id}/children/${selectedChild.id}`;
    const expiresAtMs = Date.now() + minutes * 60_000;
    const nextVersion = selectedChild.policyVersion + 1;
    setBusyAction(`bonus_${minutes}`);
    try {
      const { policyChecksum, policySignature } = await signPolicySnapshot(
        {
          version: nextVersion,
          familyId: family.id,
          childId: selectedChild.id,
          dailyTotalLimitMinutes: selectedChild.dailyTotalLimitMinutes,
          instantLockActive: selectedChild.instantLockActive,
          bedtimeEnabled: selectedChild.bedtimeEnabled,
          bedtimeWeekdayStart: selectedChild.bedtimeWeekdayStart,
          bedtimeWeekdayEnd: selectedChild.bedtimeWeekdayEnd,
          bedtimeWeekendStart: selectedChild.bedtimeWeekendStart,
          bedtimeWeekendEnd: selectedChild.bedtimeWeekendEnd,
          categoryLimits: selectedChild.categoryLimits,
          appRules: selectedChild.appRules,
          scheduleWindows: selectedChild.scheduleWindows || [],
          blockedDomains: selectedChild.blockedDomains,
          allowedDomains: selectedChild.allowedDomains,
          vpnFilterEnabled: selectedChild.vpnFilterEnabled,
        },
        family.hmacSecretHex || ''
      );

      const reqId = sanitizeFirestoreId(`grant_${Date.now()}`);
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', family.id, 'children', selectedChild.id), {
        activeBonusMinutes: minutes,
        activeBonusExpiresAtMs: expiresAtMs,
        policyVersion: nextVersion,
        policyChecksum,
        policySignature,
        publishedByActor: 'WEB_CONSOLE',
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', family.id, 'requests', reqId), {
        familyId: family.id,
        ownerUid: user.uid,
        childId: selectedChild.id,
        childName: selectedChild.displayName,
        packageName: 'all.device.bonus',
        appName: 'Direct Screen-Time Bonus',
        requestedMinutes: minutes,
        reason: 'Spontaneous guardian bonus grant from Cloud Console',
        status: 'GRANTED_DIRECT',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await batch.commit();

      await appendAudit(
        family.id,
        user.uid,
        'DIRECT_BONUS_GRANTED',
        'INFO',
        selectedChild.displayName,
        `Granted +${minutes}m spontaneous bonus time (Signed Policy v${nextVersion}).`
      );
      showToast(`Granted +${minutes} minutes bonus to ${selectedChild.displayName}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const updateChildPolicy = async (
    patch: Partial<
      Pick<
        ChildProfileDoc,
        | 'dailyTotalLimitMinutes'
        | 'bedtimeEnabled'
        | 'bedtimeWeekdayStart'
        | 'bedtimeWeekdayEnd'
        | 'bedtimeWeekendStart'
        | 'bedtimeWeekendEnd'
        | 'categoryLimits'
        | 'appRules'
        | 'scheduleWindows'
        | 'blockedDomains'
        | 'allowedDomains'
        | 'vpnFilterEnabled'
      >
    >,
    auditAction: string,
    auditDetail: string
  ) => {
    if (!user || !family || !selectedChild) return;
    const path = `families/${family.id}/children/${selectedChild.id}`;
    try {
      const nextVersion = await publishSignedPolicyBatch(selectedChild, patch, auditDetail);
      await appendAudit(
        family.id,
        user.uid,
        auditAction,
        'INFO',
        selectedChild.displayName,
        `${auditDetail} (Signed Policy v${nextVersion}).`
      );
      showToast(`Signed Policy v${nextVersion} published & recorded in history.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    }
  };

  const handleUpsertScheduleWindow = async (win: CanonicalScheduleWindow) => {
    if (!selectedChild) return;
    const current = selectedChild.scheduleWindows || [];
    const next = [...current.filter((w) => w.id !== win.id), win].slice(0, 12);
    await updateChildPolicy(
      { scheduleWindows: next },
      'SCHEDULE_WINDOW_UPDATED',
      `Saved focus schedule "${win.label}" (${win.startTime}–${win.endTime}, ${win.mode})`
    );
  };

  const handleToggleScheduleWindow = async (windowId: string, enabled: boolean) => {
    if (!selectedChild) return;
    const current = selectedChild.scheduleWindows || [];
    const target = current.find((w) => w.id === windowId);
    const next = current.map((w) => (w.id === windowId ? { ...w, enabled } : w));
    await updateChildPolicy(
      { scheduleWindows: next },
      'SCHEDULE_WINDOW_TOGGLED',
      `${enabled ? 'Enabled' : 'Paused'} schedule "${target?.label || windowId}"`
    );
  };

  const handleRemoveScheduleWindow = async (windowId: string) => {
    if (!selectedChild) return;
    const current = selectedChild.scheduleWindows || [];
    const target = current.find((w) => w.id === windowId);
    const next = current.filter((w) => w.id !== windowId);
    await updateChildPolicy(
      { scheduleWindows: next },
      'SCHEDULE_WINDOW_REMOVED',
      `Removed schedule "${target?.label || windowId}"`
    );
  };

  const handleImportDomainRules = async () => {
    if (!selectedChild || !bulkDomainText.trim()) return;
    const res = parseBulkDomainRules(
      bulkDomainText,
      selectedChild.blockedDomains || [],
      selectedChild.allowedDomains || []
    );
    await updateChildPolicy(
      {
        blockedDomains: res.blockedDomains,
        allowedDomains: res.allowedDomains,
      },
      'DOMAIN_RULES_IMPORTED',
      `Bulk imported domain rules (${res.blockedDomains.length} blocked, ${res.allowedDomains.length} allowed)`
    );
    const safetyPart =
      res.safetyBlockedOverrides.length > 0
        ? ` · ${res.safetyBlockedOverrides.length} mandatory safety override(s) blocked (${res.safetyBlockedOverrides.join(', ')})`
        : '';
    const invalidPart =
      res.invalidEntries.length > 0
        ? ` · ${res.invalidEntries.length} invalid skipped`
        : '';
    setBulkDomainFeedback(
      `Imported ${res.blockedDomains.length} blocked & ${res.allowedDomains.length} allowed domains (${res.duplicatesSkipped} duplicates skipped)${safetyPart}${invalidPart}.`
    );
    setBulkDomainText('');
  };

  const handleDownloadDomainRules = (format: 'csv' | 'json') => {
    if (!selectedChild) return;
    const blocked = [...(selectedChild.blockedDomains || [])].sort();
    const allowed = [...(selectedChild.allowedDomains || [])].sort();
    const content =
      format === 'csv'
        ? [
            'domain,action',
            ...blocked.map((d) => `${d},BLOCK`),
            ...allowed.map((d) => `${d},ALLOW`),
          ].join('\n')
        : JSON.stringify(
            {
              schema: 'familyguard-domain-rules-v3.0',
              childName: selectedChild.displayName,
              blockedDomains: blocked,
              allowedDomains: allowed,
            },
            null,
            2
          );
    const blob = new Blob([content], {
      type: format === 'csv' ? 'text/csv;charset=utf-8' : 'application/json',
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `familyguard-domains-${selectedChild.id}.${format}`;
    a.click();
    URL.revokeObjectURL(url);
    showToast(`Exported domain rules (${format.toUpperCase()}).`);
  };

  const handleSaveNotificationPrefs = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family) return;
    const path = `families/${family.id}`;
    setBusyAction('notif_prefs');
    try {
      await updateDoc(doc(db, 'families', family.id), {
        notificationPrefs: notifPrefsDraft,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'NOTIFICATION_PREFS_UPDATED',
        'INFO',
        family.familyName,
        `Saved notification prefs (Quiet Hours: ${
          notifPrefsDraft.quietHoursEnabled
            ? `${notifPrefsDraft.quietStart}–${notifPrefsDraft.quietEnd}`
            : 'Off'
        }, Critical Override: ${notifPrefsDraft.criticalOverride ? 'ON' : 'OFF'}).`
      );
      showToast('Notification preferences saved to Cloud.');
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleRollbackPolicy = async (revision: PolicyRevisionDoc) => {
    if (!user || !family || !selectedChild) return;
    const path = `families/${family.id}/children/${selectedChild.id}`;
    setBusyAction(`rollback_${revision.id}`);
    try {
      const nextVersion = await publishSignedPolicyBatch(
        selectedChild,
        {
          dailyTotalLimitMinutes: revision.dailyTotalLimitMinutes,
          instantLockActive: revision.instantLockActive,
          instantLockReason: revision.instantLockActive ? 'Restored from policy history' : '',
          bedtimeEnabled: revision.bedtimeEnabled,
          bedtimeWeekdayStart: revision.bedtimeWeekdayStart,
          bedtimeWeekdayEnd: revision.bedtimeWeekdayEnd,
          bedtimeWeekendStart: revision.bedtimeWeekendStart,
          bedtimeWeekendEnd: revision.bedtimeWeekendEnd,
          categoryLimits: revision.categoryLimits,
          appRules: revision.appRules,
          scheduleWindows: revision.scheduleWindows || [],
          blockedDomains: revision.blockedDomains,
          allowedDomains: revision.allowedDomains,
          vpnFilterEnabled: revision.vpnFilterEnabled,
        },
        `Rolled back to Policy v${revision.version} (${revision.summary})`,
        revision.version
      );
      await appendAudit(
        family.id,
        user.uid,
        'POLICY_ROLLED_BACK',
        'WARNING',
        selectedChild.displayName,
        `Restored revision v${revision.version} as new signed Policy v${nextVersion}.`
      );
      showToast(`Restored v${revision.version} as signed Policy v${nextVersion}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleUpsertAppRule = async (updatedRule: AppRuleItem) => {
    if (!selectedChild) return;
    const current = [...(selectedChild.appRules || [])];
    const idx = current.findIndex((r) => r.packageName === updatedRule.packageName);
    if (idx >= 0) {
      current[idx] = updatedRule;
    } else {
      if (current.length >= 50) {
        showToast('Maximum of 50 per-app rules reached.');
        return;
      }
      current.push(updatedRule);
    }
    await updateChildPolicy(
      { appRules: current },
      'APP_RULE_UPDATED',
      `${updatedRule.appName}: ${
        updatedRule.blocked
          ? 'Blocked'
          : updatedRule.dailyLimitMinutes
          ? `${updatedRule.dailyLimitMinutes}m/day`
          : 'Allowed'
      }`
    );
  };

  const handleResolveRequest = async (
    req: ExtraTimeRequestDoc,
    decision: 'APPROVED' | 'DENIED'
  ) => {
    if (!user || !family) return;
    const createdMs = req.createdAt?.toMillis() || 0;
    if (decision === 'APPROVED' && createdMs > 0 && Date.now() - createdMs > REQUEST_TTL_MS) {
      showToast('Approval blocked: 15-minute request TTL expired (FR-025).');
      return;
    }
    const reqPath = `families/${family.id}/requests/${req.id}`;
    setBusyAction(`req_${req.id}`);
    try {
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', family.id, 'requests', req.id), {
        status: decision,
        updatedAt: serverTimestamp(),
      });

      if (decision === 'APPROVED') {
        const targetChild = children.find((c) => c.id === req.childId);
        if (targetChild) {
          const nextVer = targetChild.policyVersion + 1;
          const { policyChecksum, policySignature } = await signPolicySnapshot(
            {
              version: nextVer,
              familyId: family.id,
              childId: targetChild.id,
              dailyTotalLimitMinutes: targetChild.dailyTotalLimitMinutes,
              instantLockActive: targetChild.instantLockActive,
              bedtimeEnabled: targetChild.bedtimeEnabled,
              bedtimeWeekdayStart: targetChild.bedtimeWeekdayStart,
              bedtimeWeekdayEnd: targetChild.bedtimeWeekdayEnd,
              bedtimeWeekendStart: targetChild.bedtimeWeekendStart,
              bedtimeWeekendEnd: targetChild.bedtimeWeekendEnd,
              categoryLimits: targetChild.categoryLimits,
              appRules: targetChild.appRules,
              scheduleWindows: targetChild.scheduleWindows || [],
              blockedDomains: targetChild.blockedDomains,
              allowedDomains: targetChild.allowedDomains,
              vpnFilterEnabled: targetChild.vpnFilterEnabled,
            },
            family.hmacSecretHex || ''
          );
          batch.update(doc(db, 'families', family.id, 'children', targetChild.id), {
            activeBonusMinutes: req.requestedMinutes,
            activeBonusExpiresAtMs: Date.now() + req.requestedMinutes * 60_000,
            policyVersion: nextVer,
            policyChecksum,
            policySignature,
            publishedByActor: 'WEB_CONSOLE',
            updatedAt: serverTimestamp(),
          });
        }
      }

      await batch.commit();
      await appendAudit(
        family.id,
        user.uid,
        decision === 'APPROVED' ? 'EXTRA_TIME_APPROVED' : 'EXTRA_TIME_DENIED',
        'INFO',
        req.childName,
        `${decision} +${req.requestedMinutes}m for ${req.appName}.`
      );
      showToast(`Request ${decision.toLowerCase()}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, reqPath);
    } finally {
      setBusyAction(null);
    }
  };

  const handleRevokeDevice = async (dev: ChildDeviceDoc) => {
    if (!user || !family) return;
    const path = `families/${family.id}/devices/${dev.id}`;
    setBusyAction(`revoke_${dev.id}`);
    try {
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', family.id, 'devices', dev.id), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      if (dev.deviceAuthUid) {
        batch.update(doc(db, 'families', family.id, 'deviceAuth', dev.deviceAuthUid), {
          status: 'REVOKED',
          updatedAt: serverTimestamp(),
        });
      }
      await batch.commit();
      await appendAudit(
        family.id,
        user.uid,
        'DEVICE_REVOKED',
        'CRITICAL',
        dev.deviceName,
        `Synchronously revoked device ${dev.deviceName} (${dev.id}) and invalidated isolated deviceAuth binding.`
      );
      showToast(`Device ${dev.deviceName} revoked immediately in Cloud.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleRenameDevice = async (dev: ChildDeviceDoc) => {
    if (!user || !family) return;
    const trimmed = renameDeviceDraft.trim().slice(0, 80);
    if (!trimmed) return;
    setBusyAction(`rename_${dev.id}`);
    const path = `families/${family.id}/devices/${dev.id}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'devices', dev.id), {
        deviceName: trimmed,
        deviceLabel: trimmed,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'DEVICE_RENAMED',
        'INFO',
        trimmed,
        `Renamed child device ${dev.id} from "${dev.deviceName}" to "${trimmed}".`
      );
      setRenamingDeviceId(null);
      setRenameDeviceDraft('');
      showToast(`Device renamed to "${trimmed}".`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleSaveChildProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family || !editingChild) return;
    const trimmed = editChildName.trim().slice(0, 60);
    if (!trimmed) return;
    setBusyAction('edit_child');
    const path = `families/${family.id}/children/${editingChild.id}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'children', editingChild.id), {
        displayName: trimmed,
        ageBand: editChildAgeBand,
        status: editChildStatus,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'CHILD_PROFILE_UPDATED',
        'INFO',
        trimmed,
        `Updated child profile (${editingChild.id}): age band ${editChildAgeBand}, status ${editChildStatus}.`
      );
      setEditingChild(null);
      showToast(`Updated ${trimmed}'s profile.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const previewedDiagnosticPayload = useMemo(
    () =>
      buildSanitizedDiagnosticPayload({
        appVersion: '3.1.0',
        buildNumber: '7',
        osVersion:
          typeof navigator !== 'undefined'
            ? String(navigator.platform || 'Web Browser').slice(0, 40)
            : 'Web Browser',
        deviceModelCoarse: 'Companion Web Console',
        syncState: 'IN_SYNC',
        connectivityState: 'CLOUD_ONLINE',
        policyVersionNumber: selectedChild?.policyVersion ?? 0,
        errorCode: fbErrorCode || 'NONE',
        scrubbedStackTrace: fbDiagnosticNote || '',
        capturedAtIso: fbDiagCapturedAtIso || new Date().toISOString().slice(0, 30),
      }),
    [selectedChild?.policyVersion, fbErrorCode, fbDiagnosticNote, fbDiagCapturedAtIso]
  );

  const handleSubmitFeedback = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family) return;
    const cleanDesc = fbDescription.trim();
    if (cleanDesc.length < 5) {
      showToast('Please enter at least 5 characters describing your feedback.');
      return;
    }
    if (fbDiagnosticsOptIn && !fbDiagnosticsConsent) {
      showToast('Please confirm diagnostic opt-in consent before attaching diagnostics.');
      return;
    }

    setBusyAction('submit_feedback');
    const feedbackId = sanitizeFirestoreId(
      `fb_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`
    );
    const reportId = sanitizeFirestoreId(`diag_${feedbackId}`);
    const fbPath = `families/${family.id}/feedback/${feedbackId}`;
    try {
      const batch = writeBatch(db);
      const feedbackPayload: Record<string, unknown> = {
        familyId: family.id,
        ownerUid: family.ownerUid,
        submittedByUid: user.uid,
        category: fbCategory,
        description: cleanDesc.slice(0, 2000),
        appVersion: '3.1.0',
        buildNumber: '7',
        platform: 'WEB_CONSOLE',
        osVersion:
          typeof navigator !== 'undefined'
            ? String(navigator.platform || 'Web Browser').slice(0, 40)
            : 'Web Browser',
        deviceModelCoarse: 'Companion Web Console',
        diagnosticsOptIn: fbDiagnosticsOptIn,
        status: 'SUBMITTED',
        triageNote: '',
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      if (fbDiagnosticsOptIn) {
        feedbackPayload.diagnosticReportId = reportId;
      }

      batch.set(doc(db, 'families', family.id, 'feedback', feedbackId), feedbackPayload);

      // Phase 9: Exact preview-to-payload parity — commit the exact previewedDiagnosticPayload object shown to the parent;
      // when diagnosticsOptIn is false, ZERO diagnosticReports document is written.
      if (fbDiagnosticsOptIn) {
        const retentionUntilMs = Date.now() + 90 * 24 * 60 * 60_000;
        batch.set(doc(db, 'families', family.id, 'diagnosticReports', reportId), {
          familyId: family.id,
          ownerUid: family.ownerUid,
          submittedByUid: user.uid,
          feedbackId,
          consentVersion: DIAGNOSTIC_CONSENT_VERSION_V31,
          dataCategories: ['app_metadata', 'sync_state', 'policy_version', 'scrubbed_error'],
          sanitizedPayload: previewedDiagnosticPayload,
          retentionUntil: Timestamp.fromMillis(retentionUntilMs),
          deletionStatus: 'ACTIVE',
          createdAt: serverTimestamp(),
        });
      }

      await batch.commit();
      await appendAudit(
        family.id,
        family.ownerUid,
        'FEEDBACK_SUBMITTED',
        'INFO',
        fbCategory,
        `Submitted ${fbCategory} feedback (${feedbackId})${
          fbDiagnosticsOptIn ? ' with opt-in scrubbed diagnostics' : ' without diagnostics'
        }.`
      );
      setFbDescription('');
      setFbErrorCode('');
      setFbDiagnosticNote('');
      setFbDiagnosticsOptIn(false);
      setFbDiagnosticsConsent(false);
      setFbDiagCapturedAtIso('');
      showToast('Feedback submitted to Support Triage.');
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, fbPath);
    } finally {
      setBusyAction(null);
    }
  };

  const handleReassignDevice = async (dev: ChildDeviceDoc, nextChildId: string) => {
    if (!user || !family) return;
    const path = `families/${family.id}/devices/${dev.id}`;
    try {
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', family.id, 'devices', dev.id), {
        childId: nextChildId,
        updatedAt: serverTimestamp(),
      });
      if (dev.deviceAuthUid) {
        batch.update(doc(db, 'families', family.id, 'deviceAuth', dev.deviceAuthUid), {
          childId: nextChildId,
          updatedAt: serverTimestamp(),
        });
      }
      await batch.commit();
      const childName = children.find((c) => c.id === nextChildId)?.displayName || nextChildId;
      await appendAudit(
        family.id,
        user.uid,
        'DEVICE_REASSIGNED',
        'INFO',
        dev.deviceName,
        `Reassigned ${dev.deviceName} and its deviceAuth scope to ${childName}.`
      );
      showToast(`Reassigned ${dev.deviceName} to ${childName}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    }
  };

  const handleUpdateGuardianPin = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family) return;
    const clean = newGuardianPin.replace(/\D/g, '');
    if (clean.length < 4 || clean.length > 6) {
      showToast('Guardian PIN must be 4 to 6 digits.');
      return;
    }
    setBusyAction('pin_update');
    const secPath = `families/${family.id}/guardianSecurity/${user.uid}`;
    try {
      const hash = await hashGuardianPin(clean);
      const secRef = doc(db, 'families', family.id, 'guardianSecurity', user.uid);
      const existingSec = await getDoc(secRef);
      if (existingSec.exists()) {
        await updateDoc(secRef, {
          guardianPinHash: hash,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          updatedAt: serverTimestamp(),
        });
      } else {
        await setDoc(secRef, {
          familyId: family.id,
          ownerUid: user.uid,
          guardianUid: user.uid,
          guardianPinHash: hash,
          kdfAlgorithm: 'PBKDF2_HMAC_SHA256',
          migrationVersion: 1,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      }

      // Safe two-step legacy migration: only after guardianSecurity/{uid} is confirmed,
      // scrub any legacy pre-v3.1 guardianPinHash from child profile documents.
      const legacyChildren = children.filter((child) => Boolean(child.guardianPinHash));
      if (legacyChildren.length > 0) {
        const cleanupBatch = writeBatch(db);
        for (const child of legacyChildren) {
          cleanupBatch.update(doc(db, 'families', family.id, 'children', child.id), {
            guardianPinHash: deleteField(),
            updatedAt: serverTimestamp(),
          });
        }
        await cleanupBatch.commit();
      }

      await appendAudit(
        family.id,
        user.uid,
        'GUARDIAN_PIN_UPDATED',
        'WARNING',
        family.familyName,
        'Updated salted PBKDF2-HMAC-SHA256 Guardian PIN in guardian-only security vault (isolated from Child profiles).'
      );
      setNewGuardianPin('');
      showToast(
        'Guardian PIN saved to guardian-only vault. Child protected actions now use one-time Parent-signed unlock tokens.'
      );
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, secPath);
    } finally {
      setBusyAction(null);
    }
  };

  // Phase 7: Primary Guardian issues a single-use 72h secondary guardian invitation (FGGUARD1:)
  const handleCreateGuardianInvite = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user || !family || !isPrimaryGuardian) return;
    setBusyAction('guardian_invite_create');
    const inviteId = sanitizeFirestoreId(`ginv_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`);
    const secretHex = generatePairingSecret256Hex();
    const expiresAtMs = Date.now() + 72 * 60 * 60 * 1000;
    const invPath = `families/${family.id}/guardianInvitations/${inviteId}`;
    try {
      const inviteCodeHash = await computeGuardianInviteClaimHash(inviteId, secretHex);
      const payload: Record<string, unknown> = {
        familyId: family.id,
        ownerUid: family.ownerUid,
        invitedBy: user.uid,
        role: inviteRole,
        inviteCodeHash,
        claimProof: '',
        status: 'OPEN',
        claimedByUid: '',
        expiresAt: Timestamp.fromMillis(expiresAtMs),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      const cleanHint = inviteEmailHint.trim().slice(0, 120);
      if (cleanHint) {
        payload.targetEmailHint = cleanHint;
      }
      await setDoc(doc(db, 'families', family.id, 'guardianInvitations', inviteId), payload);
      await appendAudit(
        family.id,
        family.ownerUid,
        'GUARDIAN_INVITE_CREATED',
        'INFO',
        inviteId,
        `Issued single-use 72h ${inviteRole} invitation (${inviteId}).`
      );
      const tokenObj = {
        v: 1,
        f: family.id,
        o: family.ownerUid,
        i: inviteId,
        s: secretHex,
        r: inviteRole,
        n: family.familyName.slice(0, 80),
        e: expiresAtMs,
        p: FIREBASE_PROJECT_ID,
        d: FIREBASE_DATABASE_ID,
      };
      setLatestGuardianInviteToken(`FGGUARD1:${JSON.stringify(tokenObj)}`);
      setInviteEmailHint('');
      setCopiedGuardianInvite(false);
      showToast(`Single-use ${inviteRole} invitation created.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, invPath);
    } finally {
      setBusyAction(null);
    }
  };

  const handleRevokeGuardianInvite = async (inviteId: string) => {
    if (!user || !family || !isPrimaryGuardian) return;
    setBusyAction(`revoke_inv_${inviteId}`);
    const invPath = `families/${family.id}/guardianInvitations/${inviteId}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'guardianInvitations', inviteId), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        family.ownerUid,
        'GUARDIAN_INVITE_REVOKED',
        'WARNING',
        inviteId,
        `Revoked open guardian invitation ${inviteId}.`
      );
      showToast('Guardian invitation revoked.');
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, invPath);
    } finally {
      setBusyAction(null);
    }
  };

  const handleUpdateMemberRole = async (
    member: FamilyMemberDoc,
    nextRole: 'GUARDIAN' | 'READ_ONLY_GUARDIAN'
  ) => {
    if (!user || !family || !isPrimaryGuardian) return;
    if (member.role === 'PRIMARY_GUARDIAN' || member.status === 'REVOKED') return;
    setBusyAction(`role_${member.uid}`);
    const path = `families/${family.id}/members/${member.uid}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'members', member.uid), {
        role: nextRole,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        family.ownerUid,
        'GUARDIAN_ROLE_UPDATED',
        'WARNING',
        member.displayName || member.uid,
        `Updated secondary guardian ${member.uid} role to ${nextRole}.`
      );
      showToast(`Updated ${member.displayName || member.uid} to ${nextRole}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleRevokeMember = async (member: FamilyMemberDoc) => {
    if (!user || !family || !isPrimaryGuardian) return;
    if (member.role === 'PRIMARY_GUARDIAN' || member.status === 'REVOKED') return;
    setBusyAction(`revoke_member_${member.uid}`);
    const path = `families/${family.id}/members/${member.uid}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'members', member.uid), {
        status: 'REVOKED',
        revokedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        family.ownerUid,
        'GUARDIAN_MEMBER_REVOKED',
        'CRITICAL',
        member.displayName || member.uid,
        `Revoked secondary guardian ${member.uid}. Server rules cut off access immediately.`
      );
      showToast(`Revoked access for ${member.displayName || member.uid}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  // Phase 7: Verified secondary guardian atomically accepts an FGGUARD1: invitation on onboarding
  const handleAcceptGuardianInvite = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user) return;
    setAuthError(null);
    const raw = joinInviteTokenInput.trim();
    if (!raw.startsWith('FGGUARD1:')) {
      setAuthError('Invalid guardian invitation format. Paste the complete FGGUARD1: token.');
      return;
    }
    let parsed: {
      f?: string;
      o?: string;
      i?: string;
      s?: string;
      r?: string;
      n?: string;
      e?: number;
    };
    try {
      parsed = JSON.parse(raw.slice('FGGUARD1:'.length));
    } catch {
      setAuthError('Guardian invitation JSON could not be parsed.');
      return;
    }
    const targetFid = String(parsed.f || '').trim();
    const targetOwnerUid = String(parsed.o || '').trim();
    const inviteId = String(parsed.i || '').trim();
    const secretHex = String(parsed.s || '').trim().toLowerCase();
    const role = String(parsed.r || '').trim();
    const expiresAtMs = Number(parsed.e || 0);

    if (
      !targetFid ||
      !targetOwnerUid ||
      !inviteId ||
      !/^[a-f0-9]{64}$/.test(secretHex) ||
      (role !== 'GUARDIAN' && role !== 'READ_ONLY_GUARDIAN')
    ) {
      setAuthError('Malformed or unauthorized guardian invitation payload.');
      return;
    }
    if (expiresAtMs <= Date.now()) {
      setAuthError('This guardian invitation has expired. Ask the Primary Guardian for a new invite.');
      return;
    }
    if (targetOwnerUid === user.uid) {
      setAuthError('Primary Guardian cannot accept their own secondary guardian invitation.');
      return;
    }

    setBusyAction('accept_guardian_invite');
    try {
      const claimProof = await computeGuardianInviteClaimHash(inviteId, secretHex);
      const batch = writeBatch(db);
      batch.update(doc(db, 'families', targetFid, 'guardianInvitations', inviteId), {
        status: 'ACCEPTED',
        claimProof,
        claimedByUid: user.uid,
        claimedAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      batch.set(doc(db, 'families', targetFid, 'members', user.uid), {
        familyId: targetFid,
        ownerUid: targetOwnerUid,
        uid: user.uid,
        displayName: (user.displayName || user.email?.split('@')[0] || 'Co-Guardian').slice(0, 80),
        role,
        status: 'ACTIVE',
        invitedBy: targetOwnerUid,
        invitationId: inviteId,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await batch.commit();
      setJoinInviteTokenInput('');
      setJoinedFamilyOverrideId(targetFid);
      showToast(`Joined ${parsed.n || 'family workspace'} as ${role}.`);
    } catch (err: any) {
      setAuthError(
        err?.message ||
          'Guardian invitation was rejected (expired, revoked, already used, or wrong secret).'
      );
    } finally {
      setBusyAction(null);
    }
  };

  /**
   * Rev 1.2: Generates a 15-minute single-use 256-bit isolated Child Pairing Session (FGCHILD30:).
   * Contains ZERO Guardian ID/refresh tokens. Note: Parent Mode on Android also issues these directly!
   */
  const handleOpenChildPairModal = async () => {
    if (!user || !family || !selectedChild) return;
    setBusyAction('child_pair_qr');
    try {
      const secretHex = family.hmacSecretHex || generateHmacSecretHex();
      if (!family.hmacSecretHex) {
        await updateDoc(doc(db, 'families', family.id), {
          hmacSecretHex: secretHex,
          updatedAt: serverTimestamp(),
        });
      }
      const sessionId = sanitizeFirestoreId(`pair_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`);
      const pairingSecret256Hex = generatePairingSecret256Hex();
      const claimCodeHash = await computeV30PairingClaimHash(sessionId, pairingSecret256Hex);
      const expiresAtMs = Date.now() + 15 * 60_000;

      // Phase 6: 6-digit numeric cloud pairing fallback (numericCodeHash) is strictly disabled for the pilot.
      await setDoc(doc(db, 'families', family.id, 'pairingSessions', sessionId), {
        familyId: family.id,
        ownerUid: user.uid,
        childId: selectedChild.id,
        childName: selectedChild.displayName.slice(0, 60),
        claimCodeHash,
        claimProof: '',
        pairingProtocol: 'FGCHILD31',
        createdByUid: user.uid,
        status: 'OPEN',
        claimedByDeviceUid: '',
        claimedDeviceId: '',
        expiresAt: Timestamp.fromMillis(expiresAtMs),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });

      const qrObj: Record<string, unknown> = {
        pid: FIREBASE_PROJECT_ID,
        db: FIREBASE_DATABASE_ID,
        key: FIREBASE_API_KEY,
        fid: family.id,
        fn: family.familyName,
        oid: user.uid,
        cid: selectedChild.id,
        cn: selectedChild.displayName,
        sid: sessionId,
        psec: pairingSecret256Hex,
        sec: secretHex,
        exp: expiresAtMs,
      };
      if (family.policyPublicKeySpkiB64) {
        qrObj.pub = family.policyPublicKeySpkiB64;
      }
      // Phase 4: Never include guardianPinHash in Child QR pairing payloads.

      setActiveChildPairSessionId(sessionId);
      setActiveChildPairExpiresAtMs(expiresAtMs);
      setActiveChildPairPayload(`FGCHILD31:${JSON.stringify(qrObj)}`);
      setShowChildPairModal(true);

      await appendAudit(
        family.id,
        user.uid,
        'PAIRING_SESSION_ISSUED',
        'INFO',
        selectedChild.displayName,
        `Issued 15-minute single-use 256-bit FGCHILD31 Child pairing session (${sessionId}).`
      );
    } catch (err) {
      handleFirestoreError(err, OperationType.CREATE, `families/${family.id}/pairingSessions`);
    } finally {
      setBusyAction(null);
    }
  };

  const handleCancelActivePairingSession = async () => {
    if (!user || !family || !activeChildPairSessionId) return;
    try {
      await updateDoc(
        doc(db, 'families', family.id, 'pairingSessions', activeChildPairSessionId),
        {
          status: 'CANCELLED',
          cancelledAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        }
      );
      await appendAudit(
        family.id,
        user.uid,
        'PAIRING_SESSION_CANCELLED',
        'INFO',
        selectedChild?.displayName || activeChildPairSessionId,
        `Cancelled active Child pairing session (${activeChildPairSessionId}).`
      );
      showToast('Pairing session cancelled immediately.');
      setShowChildPairModal(false);
    } catch {
      // May already be claimed or expired
    }
  };

  /**
   * Generates a Guardian-Only Parent Android APK Link QR (FGPARENT2:) with renewable refresh token.
   */
  const handleOpenParentLinkModal = async () => {
    if (!user || !family || !selectedChild) return;
    setBusyAction('parent_link_qr');
    try {
      const idToken = await user.getIdToken(true);
      const secretHex = family.hmacSecretHex || generateHmacSecretHex();
      if (!family.hmacSecretHex) {
        await updateDoc(doc(db, 'families', family.id), {
          hmacSecretHex: secretHex,
          updatedAt: serverTimestamp(),
        });
      }
      let vaultPinHash = '';
      try {
        const secSnap = await getDoc(doc(db, 'families', family.id, 'guardianSecurity', user.uid));
        if (secSnap.exists()) {
          const data = secSnap.data() as Record<string, unknown>;
          if (typeof data.guardianPinHash === 'string') {
            vaultPinHash = data.guardianPinHash;
          }
        }
      } catch {
        vaultPinHash = '';
      }
      const payloadObj = {
        pid: FIREBASE_PROJECT_ID,
        db: FIREBASE_DATABASE_ID,
        key: FIREBASE_API_KEY,
        fid: family.id,
        fn: family.familyName,
        uid: user.uid,
        cid: selectedChild.id,
        cn: selectedChild.displayName,
        code: family.syncCode,
        sec: secretHex,
        pinHash: vaultPinHash,
        rtok: user.refreshToken || '',
        tok: idToken,
        exp: Date.now() + 3_300_000,
      };
      setParentLinkPayload(`FGPARENT2:${JSON.stringify(payloadObj)}`);
      setShowParentLinkModal(true);
    } catch {
      showToast('Unable to generate Guardian Parent Link token. Please re-sign in.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleCopyToken = async (value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedPair(true);
      setTimeout(() => setCopiedPair(false), 1800);
    } catch {
      showToast('Clipboard unavailable in this browser context.');
    }
  };

  const pendingRequestCount = requests.filter((r) => r.status === 'PENDING').length;

  const filteredAuditLogs = auditLogs.filter((entry) => {
    const matchSev =
      auditSeverityFilter === 'ALL' || entry.severity === auditSeverityFilter;
    const q = auditSearch.trim().toLowerCase();
    const matchQ =
      !q ||
      entry.action.toLowerCase().includes(q) ||
      entry.target.toLowerCase().includes(q) ||
      entry.details.toLowerCase().includes(q);
    return matchSev && matchQ;
  });

  // Loading auth state
  if (!authReady) {
    return (
      <div className="rounded-xl bg-slate-900 border border-slate-800 p-8 space-y-4 animate-pulse">
        <div className="h-6 w-64 bg-slate-800 rounded" />
        <div className="h-4 w-96 bg-slate-800 rounded" />
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4 pt-2">
          <div className="h-24 bg-slate-800 rounded-lg" />
          <div className="h-24 bg-slate-800 rounded-lg" />
          <div className="h-24 bg-slate-800 rounded-lg" />
        </div>
      </div>
    );
  }

  // Signed-Out Gate
  if (!user) {
    return (
      <div className="max-w-3xl mx-auto space-y-6">
        <section className="rounded-xl bg-slate-900 border border-slate-800 p-8 space-y-6">
          <div className="flex items-start gap-4">
            <div className="w-12 h-12 rounded-xl bg-indigo-600/20 border border-indigo-500/30 flex items-center justify-center text-indigo-400 shrink-0">
              <Cloud className="w-6 h-6" />
            </div>
            <div className="space-y-2">
              <h2 className="text-xl font-bold text-white tracking-tight">
                FamilyGuard™ v3.1 — Optional Companion Web Console
              </h2>
              <p className="text-sm text-slate-300 leading-relaxed">
                Parents can onboard, pair child devices, and manage rules 100% independently inside the unified Android APK (Parent Mode). Use this optional web companion with your same Guardian account for desktop policy editing, 6-state permission diagnostics, privacy export/erasure, and feedback submission.
              </p>
            </div>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-4 border-t border-slate-800 pt-5 text-xs">
            <div className="space-y-1">
              <div className="font-semibold text-white">Independent Mobile Parent Mode</div>
              <p className="text-slate-400">
                Zero Web Console prerequisite: sign up, claim your 100-family pilot invite, and issue 256-bit <span className="font-mono">FGCHILD31</span> QRs directly on Android.
              </p>
            </div>
            <div className="space-y-1">
              <div className="font-semibold text-white">Multi-Family Tenant Isolation</div>
              <p className="text-slate-400">
                Strict Firestore rules enforce single-use hashed pilot claims, v3.0 grandfathering, and isolated anonymous Child device bindings.
              </p>
            </div>
            <div className="space-y-1">
              <div className="font-semibold text-white">Privacy-First Feedback &amp; Erasure</div>
              <p className="text-slate-400">
                Opt-in redacted diagnostic reports (zero Storage cost), secret-scrubbed JSON export, and verifiable family deletion.
              </p>
            </div>
          </div>

          {authError && (
            <div className="rounded-lg bg-red-500/10 border border-red-500/30 px-4 py-3 text-xs text-red-300">
              {authError}
            </div>
          )}

          <div className="grid grid-cols-1 md:grid-cols-2 gap-6 pt-2 border-t border-slate-800">
            <div className="space-y-3">
              <div className="text-xs font-semibold text-slate-300">Option 1: Google Guardian Sign-In</div>
              <button
                type="button"
                onClick={handleGoogleSignIn}
                disabled={busyAction === 'signin'}
                className="w-full inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white text-sm font-semibold transition-colors cursor-pointer whitespace-nowrap"
              >
                <LogIn className="w-4 h-4" />
                <span>{busyAction === 'signin' ? 'Signing in...' : 'Sign in with Google'}</span>
              </button>
            </div>

            <form onSubmit={handleEmailPasswordAuth} className="space-y-3">
              <div className="flex items-center justify-between text-xs">
                <span className="font-semibold text-slate-300">Option 2: Email / Password (Matches Android Parent Mode)</span>
                <button
                  type="button"
                  onClick={() => setEmailAuthMode((m) => (m === 'signin' ? 'signup' : 'signin'))}
                  className="text-indigo-400 hover:text-indigo-300 cursor-pointer"
                >
                  {emailAuthMode === 'signin' ? 'Create Account' : 'Have an account? Sign In'}
                </button>
              </div>
              <input
                type="email"
                required
                placeholder="guardian@example.com"
                value={emailInput}
                onChange={(e) => setEmailInput(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
              />
              <input
                type="password"
                required
                minLength={6}
                placeholder="Password (min 6 chars)"
                value={passwordInput}
                onChange={(e) => setPasswordInput(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
              />
              <div className="flex items-center gap-2">
                <button
                  type="submit"
                  disabled={busyAction === 'email_auth'}
                  className="flex-1 px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 disabled:opacity-60 text-white text-xs font-semibold cursor-pointer"
                >
                  {emailAuthMode === 'signin' ? 'Sign In with Email' : 'Create Guardian Account'}
                </button>
                {emailAuthMode === 'signin' && (
                  <button
                    type="button"
                    onClick={() => void handleForgotPassword()}
                    disabled={busyAction === 'reset_pwd'}
                    className="px-3 py-2 rounded-lg bg-slate-950 hover:bg-slate-800 border border-slate-800 text-slate-300 text-xs font-medium cursor-pointer whitespace-nowrap"
                  >
                    {busyAction === 'reset_pwd' ? 'Sending...' : 'Forgot Password?'}
                  </button>
                )}
              </div>
            </form>
          </div>
        </section>
      </div>
    );
  }

  // Email Verification Gate (required by hardened Firestore Guardian rules)
  if (!user.emailVerified) {
    return (
      <div className="max-w-xl mx-auto rounded-xl bg-slate-900 border border-amber-500/30 p-6 space-y-4">
        <h2 className="text-base font-bold text-amber-300">
          Verify Your Guardian Email ({user.email})
        </h2>
        <p className="text-xs text-slate-300 leading-relaxed">
          Firestore security rules require a verified Guardian email before reading or writing family records. Click the verification link sent to your inbox, then click <strong>I Verified — Continue</strong>.
        </p>
        {authError && (
          <div className="rounded-lg bg-red-500/10 border border-red-500/30 px-3 py-2 text-xs text-red-300">
            {authError}
          </div>
        )}
        <div className="flex flex-wrap gap-3">
          <button
            type="button"
            onClick={handleRefreshVerifiedUser}
            disabled={busyAction === 'refresh_verify'}
            className="px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
          >
            I Verified — Continue
          </button>
          <button
            type="button"
            onClick={handleResendVerificationEmail}
            disabled={busyAction === 'resend_verify'}
            className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
          >
            Resend Verification Email
          </button>
          <button
            type="button"
            onClick={handleSignOut}
            className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-400 text-xs font-semibold cursor-pointer"
          >
            Sign Out
          </button>
        </div>
      </div>
    );
  }

  // Loading family workspace
  if (!familyLoaded) {
    return (
      <div className="rounded-xl bg-slate-900 border border-slate-800 p-8 space-y-3 animate-pulse">
        <div className="h-5 w-52 bg-slate-800 rounded" />
        <div className="h-4 w-80 bg-slate-800 rounded" />
      </div>
    );
  }

  // First-Run Guardian Onboarding & DPDP Consent Flow
  if (!family) {
    return (
      <div className="max-w-2xl mx-auto">
        <form
          onSubmit={handleCompleteOnboarding}
          className="rounded-xl bg-slate-900 border border-slate-800 p-8 space-y-6"
        >
          <div className="flex items-center justify-between gap-4 border-b border-slate-800 pb-4">
            <div>
              <h2 className="text-lg font-bold text-white">
                Guardian Onboarding &amp; DPDP Consent
              </h2>
              <p className="text-xs text-slate-400 mt-0.5">
                Signed in as {user.displayName || user.email}
              </p>
            </div>
            <button
              type="button"
              onClick={handleSignOut}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs font-medium cursor-pointer whitespace-nowrap"
            >
              <LogOut className="w-3.5 h-3.5" />
              <span>Sign Out</span>
            </button>
          </div>

          <div className="rounded-lg bg-slate-950 border border-slate-800 p-4 space-y-2">
            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-indigo-300 flex items-center gap-1.5">
                <Ticket className="w-3.5 h-3.5" />
                <span>Pilot Invitation Code (100-Family Pilot Gate — FR-02)</span>
              </span>
              <input
                type="text"
                maxLength={32}
                value={onboardPilotCode}
                onChange={(e) => setOnboardPilotCode(e.target.value.toUpperCase())}
                placeholder="FG31-XXXX-XXXX-XXXX"
                className="w-full bg-slate-900 border border-slate-700 rounded-lg px-3 py-2 text-sm font-mono tracking-wider text-white focus:outline-none focus:border-indigo-500"
              />
            </label>
            <p className="text-[11px] text-slate-400">
              Required for new v3.1 pilot families. Claimed atomically in a single-use SHA-256 transaction. Existing v3.0 families sign in automatically without needing a code.
            </p>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">Family Name</span>
              <input
                type="text"
                required
                maxLength={80}
                value={onboardFamilyName}
                onChange={(e) => setOnboardFamilyName(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white focus:outline-none focus:border-indigo-500"
              />
            </label>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">
                Guardian Anti-Tamper PIN (4–6 digits)
              </span>
              <input
                type="password"
                inputMode="numeric"
                required
                minLength={4}
                maxLength={6}
                value={onboardPin}
                onChange={(e) => setOnboardPin(e.target.value.replace(/\D/g, '').slice(0, 6))}
                placeholder="e.g. 2468"
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm font-mono text-white focus:outline-none focus:border-indigo-500"
              />
            </label>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">First Child Name</span>
              <input
                type="text"
                required
                maxLength={60}
                value={onboardChildName}
                onChange={(e) => setOnboardChildName(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white focus:outline-none focus:border-indigo-500"
              />
            </label>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">DPDP Age Band</span>
              <select
                value={onboardAgeBand}
                onChange={(e) => setOnboardAgeBand(e.target.value as AgeBand)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white focus:outline-none focus:border-indigo-500"
              >
                {(Object.keys(AGE_BAND_PRESETS) as AgeBand[]).map((band) => (
                  <option key={band} value={band}>
                    {AGE_BAND_PRESETS[band].label} ({AGE_BAND_PRESETS[band].dailyLimit}m/day default)
                  </option>
                ))}
              </select>
            </label>
          </div>

          <div className="rounded-lg bg-slate-950 border border-slate-800 p-4 space-y-3">
            <div className="text-xs font-semibold text-white">
              DPDP Act 2023 Parental Consent Notice
            </div>
            <p className="text-xs text-slate-400 leading-relaxed">
              FamilyGuard collects only minimal device telemetry (app screen time, installed app labels, battery level, permission state, and DNS block events) solely for parental supervision. Zero HTTPS decryption, zero message scraping, and zero third-party ad tracking.
            </p>
            <label className="flex items-start gap-2.5 cursor-pointer">
              <input
                type="checkbox"
                checked={dpdpAccepted}
                onChange={(e) => setDpdpAccepted(e.target.checked)}
                className="mt-0.5 rounded border-slate-700 bg-slate-900 text-indigo-600 focus:ring-indigo-500"
              />
              <span className="text-xs text-slate-200">
                I confirm I am the parent or lawful guardian and consent to DPDP-compliant supervision for my family devices.
              </span>
            </label>
          </div>

          {authError && (
            <div className="rounded-lg bg-red-500/10 border border-red-500/30 px-4 py-2.5 text-xs text-red-300">
              {authError}
            </div>
          )}

          <button
            type="submit"
            disabled={busyAction === 'onboard'}
            className="w-full inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white text-sm font-semibold transition-colors cursor-pointer"
          >
            <Shield className="w-4 h-4" />
            <span>
              {busyAction === 'onboard'
                ? 'Creating Family Workspace...'
                : 'Accept DPDP Consent & Launch Family Console'}
            </span>
          </button>
        </form>

        {/* Phase 7: Secondary Guardian Invitation Acceptance */}
        <form
          onSubmit={handleAcceptGuardianInvite}
          className="mt-6 rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4"
        >
          <div className="space-y-1">
            <h3 className="text-sm font-bold text-white flex items-center gap-2">
              <Users className="w-4 h-4 text-emerald-400" />
              <span>Join an Existing Family as Co-Guardian (Phase 7)</span>
            </h3>
            <p className="text-xs text-slate-400">
              Invited by a Primary Guardian? Paste the single-use <span className="font-mono text-slate-200">FGGUARD1:</span> invitation token to join with your assigned <span className="font-mono text-slate-200">GUARDIAN</span> or <span className="font-mono text-slate-200">READ_ONLY_GUARDIAN</span> role.
            </p>
          </div>
          <textarea
            rows={2}
            value={joinInviteTokenInput}
            onChange={(e) => setJoinInviteTokenInput(e.target.value)}
            placeholder='FGGUARD1:{"v":1,"f":"fam_...","i":"ginv_...","s":"..."}'
            className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono text-white focus:outline-none focus:border-emerald-500"
          />
          <button
            type="submit"
            disabled={busyAction === 'accept_guardian_invite' || !joinInviteTokenInput.trim()}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white text-xs font-semibold cursor-pointer"
          >
            <Check className="w-3.5 h-3.5" />
            <span>
              {busyAction === 'accept_guardian_invite'
                ? 'Verifying & Joining...'
                : 'Accept Guardian Invitation'}
            </span>
          </button>
        </form>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      {toastMessage && (
        <div className="fixed bottom-5 right-5 z-50 rounded-lg bg-slate-900 border border-emerald-500/40 px-4 py-3 text-xs font-medium text-emerald-300 shadow-xl flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4 shrink-0" />
          <span>{toastMessage}</span>
        </div>
      )}

      {/* Top Contextual Header Bar */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-5 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4">
        <div className="space-y-1.5">
          <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
            <span className="font-semibold text-white">{family.familyName}</span>
            <span aria-hidden="true">/</span>
            <span className="font-mono text-emerald-400">Cloud Sync Live</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono tabular-nums text-slate-300">
              Sync Code: {family.syncCode}
            </span>
          </div>

          {/* Multi-Child Switcher */}
          <div className="flex flex-wrap items-center gap-2 pt-1">
            {children.map((child) => {
              const active = selectedChild?.id === child.id;
              return (
                <button
                  key={child.id}
                  type="button"
                  onClick={() => setSelectedChildId(child.id)}
                  className={`inline-flex items-center gap-2 px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap ${
                    active
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-950 border border-slate-800 text-slate-300 hover:border-slate-700'
                  }`}
                >
                  <Users className="w-3.5 h-3.5" />
                  <span>{child.displayName}</span>
                  <span className="font-mono text-[10px] opacity-80">
                    {AGE_BAND_PRESETS[child.ageBand]?.label || child.ageBand}
                  </span>
                  {child.status === 'ARCHIVED' && (
                    <span className="text-[10px] font-mono text-amber-300">· Archived</span>
                  )}
                  {child.instantLockActive && (
                    <Lock className="w-3 h-3 text-red-300" />
                  )}
                </button>
              );
            })}
            <button
              type="button"
              onClick={() => setShowAddChild(true)}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium cursor-pointer whitespace-nowrap"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Add Child</span>
            </button>
            {selectedChild && (
              <button
                type="button"
                onClick={() => {
                  setEditingChild(selectedChild);
                  setEditChildName(selectedChild.displayName);
                  setEditChildAgeBand(selectedChild.ageBand);
                  setEditChildStatus(selectedChild.status === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE');
                }}
                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-950 hover:bg-slate-800 border border-slate-800 text-slate-300 text-xs font-medium cursor-pointer whitespace-nowrap"
              >
                <Pencil className="w-3 h-3" />
                <span>Edit Profile</span>
              </button>
            )}
          </div>
        </div>

        {/* Primary Guardian Actions + Sign Out */}
        <div className="flex flex-wrap items-center gap-2.5 shrink-0">
          {selectedChild && (
            <button
              type="button"
              onClick={handleToggleInstantLock}
              disabled={busyAction === 'lock'}
              className={`inline-flex items-center gap-2 px-4 py-2 rounded-lg text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0 ${
                selectedChild.instantLockActive
                  ? 'bg-emerald-600 hover:bg-emerald-500 text-white'
                  : 'bg-red-600 hover:bg-red-500 text-white'
              }`}
            >
              {selectedChild.instantLockActive ? (
                <>
                  <Unlock className="w-3.5 h-3.5" />
                  <span>Unlock {selectedChild.displayName}</span>
                </>
              ) : (
                <>
                  <Lock className="w-3.5 h-3.5" />
                  <span>Instant Lock</span>
                </>
              )}
            </button>
          )}

          <button
            type="button"
            onClick={handleOpenChildPairModal}
            disabled={!selectedChild || busyAction === 'child_pair_qr'}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0"
          >
            <QrCode className="w-3.5 h-3.5" />
            <span>Pair Child Phone</span>
          </button>

          <button
            type="button"
            onClick={handleOpenParentLinkModal}
            disabled={!selectedChild || busyAction === 'parent_link_qr'}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0"
          >
            <Smartphone className="w-3.5 h-3.5 text-indigo-400" />
            <span>Link Parent APK</span>
          </button>

          <button
            type="button"
            onClick={handleSignOut}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs font-medium cursor-pointer whitespace-nowrap shrink-0"
            title={user.email || 'Sign out'}
          >
            <LogOut className="w-3.5 h-3.5" />
            <span>Sign Out</span>
          </button>
        </div>
      </section>

      {/* Secondary Section Navigation */}
      <div className="flex items-center gap-2 overflow-x-auto pb-1">
        {[
          { id: 'overview', label: 'Overview & Health', icon: Shield },
          { id: 'analytics', label: 'Analytics & 7d Usage', icon: BarChart3 },
          { id: 'rules', label: 'Rules, Schedules & Domains', icon: Sliders },
          {
            id: 'history',
            label: `Policy History (${selectedChildPolicyHistory.length})`,
            icon: History,
          },
          {
            id: 'requests',
            label: `Requests${pendingRequestCount > 0 ? ` (${pendingRequestCount})` : ''}`,
            icon: Clock,
          },
          { id: 'devices', label: `Devices (${devices.length})`, icon: Smartphone },
          { id: 'feedback', label: `Feedback (${feedbackList.length})`, icon: MessageSquare },
          { id: 'audit', label: `Governance, Alerts & PIN (${auditLogs.length})`, icon: ShieldAlert },
        ].map((item) => {
          const Icon = item.icon;
          const active = activeSection === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => setActiveSection(item.id as ConsoleSection)}
              className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap ${
                active
                  ? 'bg-slate-800 text-white border border-slate-700'
                  : 'text-slate-400 hover:text-slate-200 hover:bg-slate-900 border border-transparent'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />
              <span>{item.label}</span>
            </button>
          );
        })}
      </div>

      {/* SECTION: OVERVIEW & SPONTANEOUS BONUS */}
      {activeSection === 'overview' && selectedChild && (
        <div className="space-y-6">
          {/* Active Risk Banners (Private DNS Bypass / Missing Heartbeat) */}
          {selectedChildDevices.some((d) => d.privateDnsActive) && (
            <div className="rounded-xl bg-amber-950/40 border border-amber-500/40 px-5 py-3.5 flex items-start gap-3 text-xs">
              <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0 mt-0.5" />
              <div className="space-y-0.5">
                <div className="font-semibold text-amber-200">
                  Private DNS Bypass Risk Detected on {selectedChild.displayName}&apos;s Device
                </div>
                <p className="text-amber-300/80">
                  Android Private DNS (DoT) bypasses local VpnService DNS inspection. Disable Private DNS in Android Network Settings or enforce Managed Device Owner restrictions.
                </p>
              </div>
            </div>
          )}

          {selectedChildDevices.some((d) => getConnectivityStatus(d, nowMs).heartbeatMissing) && (
            <div className="rounded-xl bg-red-950/30 border border-red-500/30 px-5 py-3.5 flex items-start gap-3 text-xs">
              <ShieldAlert className="w-4 h-4 text-red-400 shrink-0 mt-0.5" />
              <div className="space-y-0.5">
                <div className="font-semibold text-red-200">
                  Missing Device Heartbeat (&gt;10 minutes)
                </div>
                <p className="text-red-300/80">
                  One or more paired devices have not reported telemetry in over 10 minutes. Check battery optimization exemptions (MIUI/vivo) or confirm the phone is online.
                </p>
              </div>
            </div>
          )}

          {/* Separated Connectivity vs Policy Enforcement KPI Grid */}
          <div className="grid grid-cols-1 md:grid-cols-4 gap-4">
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Policy Enforcement</div>
              <div
                className={`text-lg font-bold ${
                  selectedChild.instantLockActive ? 'text-red-400' : 'text-emerald-400'
                }`}
              >
                {selectedChild.instantLockActive ? 'Instant Lock Active' : 'Protected & Active'}
              </div>
              <div className="text-xs font-mono tabular-nums text-slate-400">
                Published v{selectedChild.policyVersion} · {selectedChild.publishedByActor || 'WEB_CONSOLE'}
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Device Connectivity</div>
              {selectedChildDevices.length === 0 ? (
                <>
                  <div className="text-lg font-bold text-slate-300">Unpaired</div>
                  <div className="text-xs text-slate-400">Issue 15-min Child Pairing QR</div>
                </>
              ) : (
                (() => {
                  const primary = selectedChildDevices[0];
                  const conn = getConnectivityStatus(primary, nowMs);
                  const enforced = primary.enforcedPolicyVersion ?? primary.appliedPolicyVersion;
                  return (
                    <>
                      <div
                        className={`text-lg font-bold ${
                          conn.tone === 'emerald'
                            ? 'text-emerald-400'
                            : conn.tone === 'amber'
                            ? 'text-amber-400'
                            : 'text-red-400'
                        }`}
                      >
                        {conn.label}
                      </div>
                      <div className="text-xs font-mono tabular-nums text-slate-400">
                        Enforced v{enforced} / Pub v{selectedChild.policyVersion}
                      </div>
                    </>
                  );
                })()
              )}
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Daily Screen-Time Cap</div>
              <div className="text-lg font-bold font-mono tabular-nums text-white">
                {selectedChild.dailyTotalLimitMinutes} min / day
              </div>
              <div className="text-xs text-slate-400">
                {selectedChild.bedtimeEnabled
                  ? `Curfew ${selectedChild.bedtimeWeekdayStart}–${selectedChild.bedtimeWeekdayEnd}`
                  : 'Bedtime curfew off'}
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Active Bonus Window</div>
              <div className="text-lg font-bold font-mono tabular-nums text-indigo-300">
                {selectedChild.activeBonusExpiresAtMs > nowMs
                  ? `+${selectedChild.activeBonusMinutes} min`
                  : 'None active'}
              </div>
              <div className="text-xs text-slate-400">
                Monotonic timer enforced on device
              </div>
            </div>
          </div>

          {/* Spontaneous Direct Bonus Grants */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
            <div className="space-y-1">
              <div className="flex items-center gap-2 text-sm font-bold text-white">
                <Gift className="w-4 h-4 text-indigo-400" />
                <span>Direct Bonus Time Grant for {selectedChild.displayName}</span>
              </div>
              <p className="text-xs text-slate-400">
                Grant extra screen time spontaneously without waiting for a child request. Synced immediately to Android devices.
              </p>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              {[15, 30, 60].map((mins) => (
                <button
                  key={mins}
                  type="button"
                  disabled={busyAction === `bonus_${mins}`}
                  onClick={() => handleDirectBonusGrant(mins)}
                  className="px-3.5 py-2 rounded-lg bg-slate-800 hover:bg-indigo-600 text-white text-xs font-mono font-semibold tabular-nums transition-colors cursor-pointer whitespace-nowrap"
                >
                  +{mins}m
                </button>
              ))}
            </div>
          </section>

          {/* Paired Device Health Overview */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-bold text-white">
                {selectedChild.displayName}&apos;s Paired Android Devices
              </h3>
              {(selectedChild.status === 'ARCHIVED' ||
                children.filter((c) => c.status !== 'ARCHIVED').length > 1) && (
                <button
                  type="button"
                  disabled={busyAction === `archive_${selectedChild.id}`}
                  onClick={() => handleToggleArchiveChild(selectedChild)}
                  className={`inline-flex items-center gap-1 text-xs cursor-pointer ${
                    selectedChild.status === 'ARCHIVED'
                      ? 'text-emerald-400 hover:text-emerald-300'
                      : 'text-amber-400 hover:text-amber-300'
                  }`}
                >
                  <span>
                    {selectedChild.status === 'ARCHIVED'
                      ? 'Restore Profile'
                      : 'Archive Profile'}
                  </span>
                </button>
              )}
            </div>

            {selectedChildDevices.length === 0 ? (
              <div className="py-6 text-center space-y-3 border-t border-slate-800">
                <p className="text-xs text-slate-400">
                  No Android child device has synced to {selectedChild.displayName} yet. Issue a 15-minute single-use Child Pairing QR to enroll the device with an isolated Firebase identity.
                </p>
                <button
                  type="button"
                  onClick={handleOpenChildPairModal}
                  className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                >
                  <QrCode className="w-3.5 h-3.5" />
                  <span>Issue Child Pairing QR</span>
                </button>
              </div>
            ) : (
              <div className="divide-y divide-slate-800 border-t border-slate-800">
                {selectedChildDevices.map((dev) => {
                  const conn = getConnectivityStatus(dev, nowMs);
                  const receivedVer = dev.receivedPolicyVersion ?? dev.appliedPolicyVersion;
                  const enforcedVer = dev.enforcedPolicyVersion ?? dev.appliedPolicyVersion;
                  const policySynced = enforcedVer >= selectedChild.policyVersion;
                  return (
                    <div
                      key={dev.id}
                      className="py-3.5 flex flex-wrap items-center justify-between gap-4 text-xs"
                    >
                      <div className="space-y-1">
                        <div className="font-semibold text-white flex flex-wrap items-center gap-2">
                          <span>{dev.deviceName}</span>
                          <span className="font-mono text-[11px] text-slate-400">
                            {dev.osVersion} · {dev.agentVersion} · {formatProvisioningMode(dev.provisioningMode)}
                          </span>
                        </div>
                        <div className="text-slate-400 font-mono tabular-nums flex flex-wrap items-center gap-2">
                          <span
                            className={
                              conn.tone === 'emerald'
                                ? 'text-emerald-400'
                                : conn.tone === 'amber'
                                ? 'text-amber-400'
                                : 'text-red-400'
                            }
                          >
                            {conn.label}
                          </span>
                          <span>·</span>
                          <span className={policySynced ? 'text-emerald-300' : 'text-amber-300'}>
                            Published v{selectedChild.policyVersion} · Recv v{receivedVer} · Enforced v{enforcedVer}
                          </span>
                          <span>·</span>
                          <span>Used {dev.todayUsedMinutes}m</span>
                          <span>·</span>
                          <span>Last seen {formatTimestamp(dev.lastSeenAt)}</span>
                        </div>
                      </div>
                      <div className="flex flex-wrap items-center gap-3 font-mono tabular-nums">
                        <span className="inline-flex items-center gap-1 text-slate-300">
                          <Battery className="w-3.5 h-3.5 text-emerald-400" />
                          {dev.batteryPercent}%{dev.charging ? ' ⚡' : ''}
                        </span>
                        <span className={dev.usageAccessGranted ? 'text-emerald-400' : 'text-amber-400'}>
                          Usage: {dev.usageAccessGranted ? 'OK' : 'Missing'}
                        </span>
                        <span className={dev.vpnRunning ? 'text-emerald-400' : 'text-amber-400'}>
                          VPN: {dev.vpnRunning ? 'ON' : 'OFF'}
                        </span>
                        <span className={dev.privateDnsActive ? 'text-amber-400 font-semibold' : 'text-slate-400'}>
                          Private DNS: {dev.privateDnsActive ? dev.privateDnsServer || 'ACTIVE (Bypass Risk)' : 'Off'}
                        </span>
                        <span className={dev.batteryUnoptimized ? 'text-emerald-400' : 'text-amber-400'}>
                          Battery: {dev.batteryUnoptimized ? 'Exempt' : 'Restricted'}
                        </span>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </section>
        </div>
      )}

      {/* SECTION: ANALYTICS & 7-DAY USAGE SUMMARY (FR-036) */}
      {activeSection === 'analytics' && selectedChild && (() => {
        const childTelemetry = telemetryEvents.filter((t) => t.childId === selectedChild.id);
        const dayMap = new Map<string, { minutes: number; dnsBlocked: number }>();
        const today = new Date();
        const orderedDates: string[] = [];
        for (let i = 6; i >= 0; i -= 1) {
          const d = new Date(today);
          d.setDate(today.getDate() - i);
          const key = d.toISOString().slice(0, 10);
          orderedDates.push(key);
          dayMap.set(key, { minutes: 0, dnsBlocked: 0 });
        }
        childTelemetry.forEach((ev) => {
          const key = (ev.dateKey || '').slice(0, 10);
          if (!dayMap.has(key)) return;
          const prev = dayMap.get(key)!;
          dayMap.set(key, {
            minutes: Math.max(prev.minutes, ev.todayUsedMinutes || 0),
            dnsBlocked: Math.max(prev.dnsBlocked, ev.dnsBlockedCount || 0),
          });
        });
        const todayKey = orderedDates[orderedDates.length - 1];
        const liveTodayMinutes = selectedChildDevices.reduce(
          (acc, d) => acc + (d.todayUsedMinutes || 0),
          0
        );
        if (todayKey && liveTodayMinutes > (dayMap.get(todayKey)?.minutes || 0)) {
          dayMap.set(todayKey, {
            minutes: liveTodayMinutes,
            dnsBlocked: dayMap.get(todayKey)?.dnsBlocked || 0,
          });
        }
        const dailySeries = orderedDates.map((dateKey) => ({
          dateKey,
          label: dateKey.slice(5),
          minutes: dayMap.get(dateKey)?.minutes || 0,
          dnsBlocked: dayMap.get(dateKey)?.dnsBlocked || 0,
        }));
        const total7dMinutes = dailySeries.reduce((s, d) => s + d.minutes, 0);
        const total7dDnsBlocked = dailySeries.reduce((s, d) => s + d.dnsBlocked, 0);
        const maxBarMinutes = Math.max(
          selectedChild.dailyTotalLimitMinutes || 60,
          ...dailySeries.map((d) => d.minutes),
          1
        );

        const appTotals = new Map<
          string,
          { appName: string; packageName: string; category: string; minutes: number }
        >();
        childTelemetry.forEach((ev) => {
          (ev.topApps || []).forEach((app) => {
            const pkg = app.packageName || app.appName || 'unknown';
            const existing = appTotals.get(pkg);
            const mins = app.usedMinutesToday || 0;
            if (!existing || mins > existing.minutes) {
              appTotals.set(pkg, {
                appName: app.appName || pkg,
                packageName: pkg,
                category: app.category || 'OTHER',
                minutes: mins,
              });
            }
          });
        });
        const topAppsList = Array.from(appTotals.values())
          .sort((a, b) => b.minutes - a.minutes)
          .slice(0, 8);

        const categoryUsage: Record<string, number> = {
          SOCIAL: 0,
          GAMES: 0,
          ENTERTAINMENT: 0,
          EDUCATION: 0,
          GENERAL: 0,
        };
        topAppsList.forEach((a) => {
          const cat = categoryUsage[a.category] !== undefined ? a.category : 'GENERAL';
          categoryUsage[cat] += a.minutes;
        });

        const handleExport7dCsv = () => {
          const header = 'date,child_name,used_minutes,daily_limit_minutes,dns_blocked_count\n';
          const rows = dailySeries
            .map(
              (d) =>
                `${d.dateKey},"${selectedChild.displayName.replace(/"/g, '""')}",${d.minutes},${selectedChild.dailyTotalLimitMinutes},${d.dnsBlocked}`
            )
            .join('\n');
          const blob = new Blob([header + rows], { type: 'text/csv;charset=utf-8' });
          const url = URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = url;
          a.download = `familyguard-7d-usage-${selectedChild.id}.csv`;
          a.click();
          URL.revokeObjectURL(url);
        };

        return (
          <div className="space-y-6">
            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
              <div className="flex flex-wrap items-center justify-between gap-4">
                <div>
                  <h3 className="text-sm font-bold text-white flex items-center gap-2">
                    <BarChart3 className="w-4 h-4 text-indigo-400" />
                    <span>Daily &amp; 7-Day Usage Summary — {selectedChild.displayName}</span>
                  </h3>
                  <p className="text-xs text-slate-400">
                    Aggregated directly from real Child Android telemetry snapshots and live heartbeats (FR-036). Zero synthetic estimates.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={handleExport7dCsv}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-indigo-600 text-slate-200 hover:text-white text-xs font-semibold cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export 7d CSV</span>
                </button>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
                <div className="rounded-lg bg-slate-950 border border-slate-800 p-4">
                  <div className="text-[11px] uppercase tracking-wider text-slate-400">
                    7-Day Total Screen Time
                  </div>
                  <div className="mt-1 text-2xl font-bold font-mono tabular-nums text-white">
                    {Math.floor(total7dMinutes / 60)}h {total7dMinutes % 60}m
                  </div>
                  <div className="mt-1 text-[11px] text-slate-500">
                    Avg {Math.round(total7dMinutes / 7)}m / day
                  </div>
                </div>
                <div className="rounded-lg bg-slate-950 border border-slate-800 p-4">
                  <div className="text-[11px] uppercase tracking-wider text-slate-400">
                    Active Daily Cap
                  </div>
                  <div className="mt-1 text-2xl font-bold font-mono tabular-nums text-indigo-300">
                    {selectedChild.dailyTotalLimitMinutes}m
                  </div>
                  <div className="mt-1 text-[11px] text-slate-500">
                    Today: {dayMap.get(todayKey)?.minutes || 0}m used
                  </div>
                </div>
                <div className="rounded-lg bg-slate-950 border border-slate-800 p-4">
                  <div className="text-[11px] uppercase tracking-wider text-slate-400">
                    7-Day DNS Blocks
                  </div>
                  <div className="mt-1 text-2xl font-bold font-mono tabular-nums text-emerald-400">
                    {total7dDnsBlocked}
                  </div>
                  <div className="mt-1 text-[11px] text-slate-500">
                    {childTelemetry.length} telemetry reports ingested
                  </div>
                </div>
              </div>

              <div className="space-y-2 pt-2">
                <div className="flex items-center justify-between text-xs text-slate-400">
                  <span>Daily Screen Time (Last 7 Days)</span>
                  <span className="font-mono text-[11px]">
                    Cap reference: {selectedChild.dailyTotalLimitMinutes}m
                  </span>
                </div>
                <div className="grid grid-cols-7 gap-2 items-end h-36 pt-4 px-2 rounded-lg bg-slate-950 border border-slate-800">
                  {dailySeries.map((day) => {
                    const pct = Math.min(100, Math.round((day.minutes / maxBarMinutes) * 100));
                    const overCap = day.minutes > selectedChild.dailyTotalLimitMinutes;
                    return (
                      <div key={day.dateKey} className="flex flex-col items-center gap-1.5 h-full justify-end">
                        <span className="font-mono text-[10px] tabular-nums text-slate-400">
                          {day.minutes}m
                        </span>
                        <div className="w-full max-w-[36px] bg-slate-800 rounded-t h-20 flex items-end overflow-hidden">
                          <div
                            className={`w-full rounded-t transition-all ${
                              overCap ? 'bg-amber-500' : 'bg-indigo-500'
                            }`}
                            style={{ height: `${Math.max(day.minutes > 0 ? 8 : 0, pct)}%` }}
                          />
                        </div>
                        <span className="font-mono text-[10px] text-slate-500">{day.label}</span>
                      </div>
                    );
                  })}
                </div>
              </div>
            </section>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
              <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
                <h4 className="text-sm font-bold text-white">Category Breakdown vs Limits</h4>
                <div className="space-y-3 text-xs">
                  {(
                    [
                      ['SOCIAL', 'Social Media', selectedChild.categoryLimits.SOCIAL],
                      ['GAMES', 'Games', selectedChild.categoryLimits.GAMES],
                      ['ENTERTAINMENT', 'Entertainment & Video', selectedChild.categoryLimits.ENTERTAINMENT],
                      ['EDUCATION', 'Education', selectedChild.categoryLimits.EDUCATION],
                      ['GENERAL', 'General & Browsers', 0],
                    ] as Array<[string, string, number]>
                  ).map(([catKey, label, limit]) => {
                    const used = categoryUsage[catKey] || 0;
                    const pct = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0;
                    return (
                      <div key={catKey} className="space-y-1">
                        <div className="flex items-center justify-between">
                          <span className="text-slate-200 font-medium">{label}</span>
                          <span className="font-mono tabular-nums text-slate-400">
                            {used}m / {limit > 0 ? `${limit}m` : 'Unlimited'}
                          </span>
                        </div>
                        <div className="h-2 rounded-full bg-slate-950 border border-slate-800 overflow-hidden">
                          <div
                            className={`h-full ${pct >= 90 ? 'bg-amber-500' : 'bg-indigo-500'}`}
                            style={{ width: `${pct}%` }}
                          />
                        </div>
                      </div>
                    );
                  })}
                </div>
              </section>

              <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
                <h4 className="text-sm font-bold text-white">Top Reported Apps</h4>
                {topAppsList.length === 0 ? (
                  <p className="text-xs text-slate-400">
                    No app usage telemetry uploaded yet for {selectedChild.displayName}. Once the paired Child Android phone syncs UsageStats telemetry, top active apps appear here automatically.
                  </p>
                ) : (
                  <div className="divide-y divide-slate-800">
                    {topAppsList.map((app) => (
                      <div
                        key={app.packageName}
                        className="py-2.5 flex items-center justify-between gap-3 text-xs"
                      >
                        <div className="min-w-0">
                          <div className="font-semibold text-white truncate">{app.appName}</div>
                          <div className="font-mono text-[11px] text-slate-500 truncate">
                            {app.packageName} · {app.category}
                          </div>
                        </div>
                        <span className="font-mono tabular-nums text-indigo-300 shrink-0">
                          {app.minutes}m
                        </span>
                      </div>
                    ))}
                  </div>
                )}
              </section>
            </div>
          </div>
        );
      })()}

      {/* SECTION: RULES, BEDTIME, CATEGORY LIMITS & REAL INSTALLED APP PICKER */}
      {activeSection === 'rules' && selectedChild && (
        <div className="space-y-6">
          {/* Daily Limit + Bedtime Schedule Editor */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-bold text-white">Daily &amp; Category Screen-Time Limits</h3>
                <span className="font-mono text-xs tabular-nums text-indigo-300">
                  Total: {selectedChild.dailyTotalLimitMinutes}m/day
                </span>
              </div>

              <div className="space-y-2">
                <div className="flex justify-between text-xs text-slate-400">
                  <span>Daily Total Cap (15m – 480m)</span>
                  <span className="font-mono tabular-nums text-white">
                    {selectedChild.dailyTotalLimitMinutes} min
                  </span>
                </div>
                <input
                  type="range"
                  min={15}
                  max={480}
                  step={15}
                  value={selectedChild.dailyTotalLimitMinutes}
                  onChange={(e) =>
                    void updateChildPolicy(
                      { dailyTotalLimitMinutes: Number(e.target.value) },
                      'DAILY_LIMIT_UPDATED',
                      `Set daily total limit to ${e.target.value}m`
                    )
                  }
                  className="w-full accent-indigo-500"
                />
              </div>

              <div className="space-y-3 pt-2 border-t border-slate-800">
                <div className="text-xs font-semibold text-slate-300">
                  Category Daily Quotas (Minutes)
                </div>
                {(['GAMES', 'SOCIAL', 'ENTERTAINMENT', 'EDUCATION'] as const).map((cat) => {
                  const val = selectedChild.categoryLimits?.[cat] ?? 60;
                  return (
                    <div key={cat} className="flex items-center justify-between gap-4 text-xs">
                      <span className="font-mono text-slate-300 w-32">{cat}</span>
                      <input
                        type="range"
                        min={0}
                        max={240}
                        step={10}
                        value={val}
                        onChange={(e) =>
                          void updateChildPolicy(
                            {
                              categoryLimits: {
                                ...selectedChild.categoryLimits,
                                [cat]: Number(e.target.value),
                              },
                            },
                            'CATEGORY_LIMIT_UPDATED',
                            `Set ${cat} daily limit to ${e.target.value}m`
                          )
                        }
                        className="flex-1 accent-emerald-500"
                      />
                      <span className="font-mono tabular-nums text-white w-14 text-right">
                        {val === 0 ? 'Block' : `${val}m`}
                      </span>
                    </div>
                  );
                })}
              </div>
            </section>

            {/* Bedtime Curfew Editor */}
            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Moon className="w-4 h-4 text-indigo-400" />
                  <h3 className="text-sm font-bold text-white">Bedtime Curfew Schedule</h3>
                </div>
                <button
                  type="button"
                  onClick={() =>
                    void updateChildPolicy(
                      { bedtimeEnabled: !selectedChild.bedtimeEnabled },
                      'BEDTIME_TOGGLED',
                      `Bedtime curfew ${!selectedChild.bedtimeEnabled ? 'enabled' : 'disabled'}`
                    )
                  }
                  className={`px-3 py-1 rounded-lg text-xs font-semibold cursor-pointer ${
                    selectedChild.bedtimeEnabled
                      ? 'bg-emerald-600/20 text-emerald-300 border border-emerald-500/30'
                      : 'bg-slate-800 text-slate-400'
                  }`}
                >
                  {selectedChild.bedtimeEnabled ? 'Enabled' : 'Disabled'}
                </button>
              </div>

              <div className="grid grid-cols-2 gap-4 text-xs">
                <label className="space-y-1.5">
                  <span className="text-slate-400">Weekday Start (Sun–Thu)</span>
                  <input
                    type="time"
                    value={selectedChild.bedtimeWeekdayStart}
                    onChange={(e) =>
                      void updateChildPolicy(
                        { bedtimeWeekdayStart: e.target.value },
                        'BEDTIME_UPDATED',
                        `Weekday bedtime start set to ${e.target.value}`
                      )
                    }
                    className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 font-mono text-white"
                  />
                </label>

                <label className="space-y-1.5">
                  <span className="text-slate-400">Weekday Wake</span>
                  <input
                    type="time"
                    value={selectedChild.bedtimeWeekdayEnd}
                    onChange={(e) =>
                      void updateChildPolicy(
                        { bedtimeWeekdayEnd: e.target.value },
                        'BEDTIME_UPDATED',
                        `Weekday wake time set to ${e.target.value}`
                      )
                    }
                    className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 font-mono text-white"
                  />
                </label>

                <label className="space-y-1.5">
                  <span className="text-slate-400">Weekend Start (Fri–Sat)</span>
                  <input
                    type="time"
                    value={selectedChild.bedtimeWeekendStart}
                    onChange={(e) =>
                      void updateChildPolicy(
                        { bedtimeWeekendStart: e.target.value },
                        'BEDTIME_UPDATED',
                        `Weekend bedtime start set to ${e.target.value}`
                      )
                    }
                    className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 font-mono text-white"
                  />
                </label>

                <label className="space-y-1.5">
                  <span className="text-slate-400">Weekend Wake</span>
                  <input
                    type="time"
                    value={selectedChild.bedtimeWeekendEnd}
                    onChange={(e) =>
                      void updateChildPolicy(
                        { bedtimeWeekendEnd: e.target.value },
                        'BEDTIME_UPDATED',
                        `Weekend wake time set to ${e.target.value}`
                      )
                    }
                    className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 font-mono text-white"
                  />
                </label>
              </div>

              {/* VPN DNS Domains */}
              <div className="pt-4 border-t border-slate-800 space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2 text-xs font-semibold text-white">
                    <Globe className="w-3.5 h-3.5 text-emerald-400" />
                    <span>VPN Local DNS Filter</span>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      void updateChildPolicy(
                        { vpnFilterEnabled: !selectedChild.vpnFilterEnabled },
                        'VPN_FILTER_TOGGLED',
                        `VPN DNS Filter ${!selectedChild.vpnFilterEnabled ? 'enabled' : 'disabled'}`
                      )
                    }
                    className={`px-2.5 py-1 rounded text-xs font-semibold cursor-pointer ${
                      selectedChild.vpnFilterEnabled
                        ? 'bg-emerald-600/20 text-emerald-300'
                        : 'bg-slate-800 text-slate-400'
                    }`}
                  >
                    {selectedChild.vpnFilterEnabled ? 'Active' : 'Paused'}
                  </button>
                </div>

                <div className="flex gap-2">
                  <input
                    type="text"
                    placeholder="Add blocked domain (e.g. reddit.com)"
                    value={newBlockedDomain}
                    onChange={(e) => setNewBlockedDomain(e.target.value)}
                    className="flex-1 bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-xs text-white"
                  />
                  <button
                    type="button"
                    onClick={() => {
                      const clean = newBlockedDomain
                        .trim()
                        .toLowerCase()
                        .replace(/^https?:\/\//, '')
                        .split('/')[0];
                      if (!clean || selectedChild.blockedDomains.includes(clean)) return;
                      setNewBlockedDomain('');
                      void updateChildPolicy(
                        {
                          blockedDomains: [...selectedChild.blockedDomains, clean].slice(0, 50),
                        },
                        'DNS_DOMAIN_BLOCKED',
                        `Blocked domain ${clean}`
                      );
                    }}
                    className="px-3 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                  >
                    Block
                  </button>
                </div>

                <div className="flex flex-wrap gap-1.5">
                  {selectedChild.blockedDomains.map((dom) => (
                    <span
                      key={dom}
                      className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded bg-slate-950 border border-slate-800 text-xs font-mono text-red-300"
                    >
                      {dom}
                      <button
                        type="button"
                        onClick={() =>
                          void updateChildPolicy(
                            {
                              blockedDomains: selectedChild.blockedDomains.filter(
                                (d) => d !== dom
                              ),
                            },
                            'DNS_DOMAIN_UNBLOCKED',
                            `Unblocked domain ${dom}`
                          )
                        }
                        className="text-slate-500 hover:text-white cursor-pointer"
                      >
                        <X className="w-3 h-3" />
                      </button>
                    </span>
                  ))}
                </div>
              </div>
            </section>
          </div>

          {/* Real Installed App Picker */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white">
                  Installed App Picker &amp; Per-App Rules
                </h3>
                <p className="text-xs text-slate-400">
                  Apps synced directly from {selectedChild.displayName}&apos;s Android phone appear here automatically, or add any package manually.
                </p>
              </div>
              <div className="relative w-full sm:w-64">
                <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-2.5" />
                <input
                  type="text"
                  placeholder="Search apps or category..."
                  value={appSearch}
                  onChange={(e) => setAppSearch(e.target.value)}
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-8 pr-3 py-1.5 text-xs text-white"
                />
              </div>
            </div>

            <div className="overflow-x-auto border border-slate-800 rounded-lg">
              <table className="w-full text-left text-xs">
                <thead className="bg-slate-950 text-slate-400 border-b border-slate-800">
                  <tr>
                    <th className="px-4 py-2.5 font-semibold">Application</th>
                    <th className="px-4 py-2.5 font-semibold">Category</th>
                    <th className="px-4 py-2.5 font-semibold text-right">Today</th>
                    <th className="px-4 py-2.5 font-semibold text-right">Daily Cap</th>
                    <th className="px-4 py-2.5 font-semibold text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800">
                  {mergedAppRoster.map((app) => (
                    <tr key={app.packageName} className="hover:bg-slate-800/30">
                      <td className="px-4 py-2.5">
                        <div className="font-semibold text-white flex items-center gap-2">
                          <span>{app.appName}</span>
                          {app.fromChildDevice && (
                            <span className="text-[10px] font-mono text-emerald-400">
                              On Phone
                            </span>
                          )}
                        </div>
                        <div className="font-mono text-[11px] text-slate-500">
                          {app.packageName}
                        </div>
                      </td>
                      <td className="px-4 py-2.5">
                        <select
                          value={app.category}
                          onChange={(e) =>
                            void handleUpsertAppRule({
                              packageName: app.packageName,
                              appName: app.appName,
                              category: e.target.value as AppRuleItem['category'],
                              dailyLimitMinutes: app.dailyLimitMinutes,
                              blocked: app.blocked,
                            })
                          }
                          className="bg-slate-950 border border-slate-800 rounded px-2 py-1 text-[11px] font-mono text-slate-200"
                        >
                          <option value="GAMES">GAMES</option>
                          <option value="SOCIAL">SOCIAL</option>
                          <option value="ENTERTAINMENT">ENTERTAINMENT</option>
                          <option value="EDUCATION">EDUCATION</option>
                          <option value="GENERAL">GENERAL</option>
                        </select>
                      </td>
                      <td className="px-4 py-2.5 text-right font-mono tabular-nums text-slate-300">
                        {app.usedToday}m
                      </td>
                      <td className="px-4 py-2.5 text-right">
                        <select
                          value={app.dailyLimitMinutes === null ? '' : String(app.dailyLimitMinutes)}
                          disabled={app.blocked}
                          onChange={(e) =>
                            void handleUpsertAppRule({
                              packageName: app.packageName,
                              appName: app.appName,
                              category: app.category,
                              dailyLimitMinutes: e.target.value ? Number(e.target.value) : null,
                              blocked: app.blocked,
                            })
                          }
                          className="bg-slate-950 border border-slate-800 rounded px-2 py-1 text-[11px] font-mono text-slate-200 disabled:opacity-40"
                        >
                          <option value="">No Cap</option>
                          <option value="15">15 min</option>
                          <option value="30">30 min</option>
                          <option value="45">45 min</option>
                          <option value="60">60 min</option>
                          <option value="90">90 min</option>
                          <option value="120">120 min</option>
                        </select>
                      </td>
                      <td className="px-4 py-2.5 text-right">
                        <button
                          type="button"
                          onClick={() =>
                            void handleUpsertAppRule({
                              packageName: app.packageName,
                              appName: app.appName,
                              category: app.category,
                              dailyLimitMinutes: app.dailyLimitMinutes,
                              blocked: !app.blocked,
                            })
                          }
                          className={`px-3 py-1 rounded text-xs font-semibold cursor-pointer ${
                            app.blocked
                              ? 'bg-red-600/20 text-red-300 border border-red-500/30'
                              : 'bg-slate-800 hover:bg-slate-700 text-slate-200'
                          }`}
                        >
                          {app.blocked ? 'Blocked' : 'Block App'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {/* Add custom package rule */}
            <div className="flex flex-wrap items-center gap-2 pt-2">
              <input
                type="text"
                placeholder="App name (e.g. Minecraft)"
                value={newCustomAppName}
                onChange={(e) => setNewCustomAppName(e.target.value)}
                className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-xs text-white"
              />
              <input
                type="text"
                placeholder="Package ID (e.g. com.mojang.minecraftpe)"
                value={newCustomPkg}
                onChange={(e) => setNewCustomPkg(e.target.value)}
                className="flex-1 min-w-[200px] bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-xs font-mono text-white"
              />
              <select
                value={newCustomCategory}
                onChange={(e) =>
                  setNewCustomCategory(e.target.value as AppRuleItem['category'])
                }
                className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs font-mono text-white"
              >
                <option value="GAMES">GAMES</option>
                <option value="SOCIAL">SOCIAL</option>
                <option value="ENTERTAINMENT">ENTERTAINMENT</option>
                <option value="EDUCATION">EDUCATION</option>
                <option value="GENERAL">GENERAL</option>
              </select>
              <button
                type="button"
                onClick={() => {
                  const pkg = newCustomPkg.trim();
                  if (!pkg) return;
                  void handleUpsertAppRule({
                    packageName: pkg,
                    appName: newCustomAppName.trim() || pkg,
                    category: newCustomCategory,
                    dailyLimitMinutes: 30,
                    blocked: false,
                  });
                  setNewCustomPkg('');
                  setNewCustomAppName('');
                }}
                className="px-3.5 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
              >
                Add Rule
              </button>
            </div>
          </section>

          {/* App & Focus Schedules (FR-022) */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white flex items-center gap-2">
                  <CalendarClock className="w-4 h-4 text-indigo-400" />
                  <span>App &amp; Focus Schedules (FR-022)</span>
                </h3>
                <p className="text-xs text-slate-400">
                  Signed time windows enforced on the Child device. Overlapping windows automatically resolve to the strictest rule (Block All &gt; Education Only &gt; Block Games &amp; Social).
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                {SCHEDULE_PRESETS.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    disabled={busyAction === 'policy_update'}
                    onClick={() => void handleUpsertScheduleWindow(preset)}
                    className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-indigo-600 text-slate-200 hover:text-white text-[11px] font-semibold cursor-pointer"
                  >
                    + {preset.label}
                  </button>
                ))}
              </div>
            </div>

            {(() => {
              const activeWindows = selectedChild.scheduleWindows || [];
              const overlaps = findScheduleOverlaps(activeWindows);
              return (
                <>
                  {overlaps.length > 0 && (
                    <div className="rounded-lg bg-amber-950/40 border border-amber-500/40 px-4 py-2.5 text-xs text-amber-200 space-y-1">
                      <div className="font-semibold flex items-center gap-1.5">
                        <AlertTriangle className="w-3.5 h-3.5 text-amber-400" />
                        <span>Schedule Overlap Detected — Strictest Window Precedence Active</span>
                      </div>
                      {overlaps.map((msg) => (
                        <div key={msg} className="text-[11px] text-amber-300/90">
                          {msg}
                        </div>
                      ))}
                    </div>
                  )}

                  {activeWindows.length === 0 ? (
                    <p className="text-xs text-slate-400">
                      No focus schedules configured yet. Add a preset above or create a custom time window below.
                    </p>
                  ) : (
                    <div className="divide-y divide-slate-800 border-t border-slate-800">
                      {activeWindows.map((win) => (
                        <div
                          key={win.id}
                          className="py-3 flex flex-wrap items-center justify-between gap-3 text-xs"
                        >
                          <div className="space-y-0.5">
                            <div className="flex items-center gap-2 font-semibold text-white">
                              <span>{win.label}</span>
                              <span className="font-mono text-[11px] text-indigo-300">
                                {win.startTime}–{win.endTime}
                              </span>
                              <span className="font-mono text-[10px] px-1.5 py-0.5 rounded bg-slate-800 text-slate-300">
                                {win.mode === 'BLOCK_ALL'
                                  ? 'Block All'
                                  : win.mode === 'ALLOW_EDUCATION_ONLY'
                                  ? 'Education Only'
                                  : 'Block Games & Social'}
                              </span>
                            </div>
                            <div className="text-[11px] text-slate-400">
                              Days:{' '}
                              {win.days
                                .map((d) => DAY_LABELS.find((x) => x.num === d)?.short || d)
                                .join(', ')}
                            </div>
                          </div>
                          <div className="flex items-center gap-2">
                            <button
                              type="button"
                              onClick={() => void handleToggleScheduleWindow(win.id, !win.enabled)}
                              className={`px-2.5 py-1 rounded-lg text-[11px] font-semibold cursor-pointer ${
                                win.enabled
                                  ? 'bg-emerald-600/20 text-emerald-300 border border-emerald-500/30'
                                  : 'bg-slate-800 text-slate-400 border border-slate-700'
                              }`}
                            >
                              {win.enabled ? 'Enabled' : 'Paused'}
                            </button>
                            <button
                              type="button"
                              onClick={() => void handleRemoveScheduleWindow(win.id)}
                              className="p-1.5 rounded-lg bg-slate-800 hover:bg-red-600/80 text-slate-300 hover:text-white cursor-pointer"
                              aria-label={`Remove ${win.label}`}
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </button>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}
                </>
              );
            })()}

            <div className="pt-3 border-t border-slate-800 space-y-3">
              <div className="grid grid-cols-1 sm:grid-cols-4 gap-2 text-xs">
                <input
                  type="text"
                  placeholder="Window name (e.g., Piano Practice)"
                  value={newSchedLabel}
                  onChange={(e) => setNewSchedLabel(e.target.value)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-white"
                />
                <input
                  type="time"
                  value={newSchedStart}
                  onChange={(e) => setNewSchedStart(e.target.value)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 font-mono text-white"
                />
                <input
                  type="time"
                  value={newSchedEnd}
                  onChange={(e) => setNewSchedEnd(e.target.value)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 font-mono text-white"
                />
                <select
                  value={newSchedMode}
                  onChange={(e) =>
                    setNewSchedMode(
                      e.target.value as 'BLOCK_ALL' | 'ALLOW_EDUCATION_ONLY' | 'BLOCK_GAMES_SOCIAL'
                    )
                  }
                  className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-white"
                >
                  <option value="BLOCK_GAMES_SOCIAL">Block Games &amp; Social</option>
                  <option value="ALLOW_EDUCATION_ONLY">Allow Education Only</option>
                  <option value="BLOCK_ALL">Block All Non-Essential</option>
                </select>
              </div>
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex flex-wrap items-center gap-1.5">
                  {DAY_LABELS.map((d) => {
                    const selected = newSchedDays.includes(d.num);
                    return (
                      <button
                        key={d.num}
                        type="button"
                        onClick={() =>
                          setNewSchedDays((prev) =>
                            prev.includes(d.num)
                              ? prev.filter((x) => x !== d.num)
                              : [...prev, d.num].sort((a, b) => a - b)
                          )
                        }
                        className={`px-2 py-1 rounded text-[11px] font-semibold cursor-pointer ${
                          selected
                            ? 'bg-indigo-600 text-white'
                            : 'bg-slate-800 text-slate-400 hover:text-white'
                        }`}
                      >
                        {d.short}
                      </button>
                    );
                  })}
                </div>
                <button
                  type="button"
                  disabled={busyAction === 'policy_update' || !newSchedLabel.trim() || newSchedDays.length === 0}
                  onClick={() => {
                    const label = newSchedLabel.trim();
                    if (!label || newSchedDays.length === 0) return;
                    void handleUpsertScheduleWindow({
                      id: `sched-${Date.now()}`,
                      label,
                      days: newSchedDays,
                      startTime: newSchedStart,
                      endTime: newSchedEnd,
                      mode: newSchedMode,
                      enabled: true,
                    });
                    setNewSchedLabel('');
                  }}
                  className="px-3.5 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-white text-xs font-semibold cursor-pointer"
                >
                  Save Schedule Window
                </button>
              </div>
            </div>
          </section>

          {/* Domain Rules Bulk Import / Export (FR-033) */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white flex items-center gap-2">
                  <FileUp className="w-4 h-4 text-indigo-400" />
                  <span>Domain Rules Bulk Import &amp; Export (FR-033)</span>
                </h3>
                <p className="text-xs text-slate-400">
                  Import or export CSV (<span className="font-mono">domain,BLOCK|ALLOW</span>) or JSON domain lists. Mandatory safety domains remain blocked even if listed as ALLOW.
                </p>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => handleDownloadDomainRules('csv')}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export CSV</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleDownloadDomainRules('json')}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export JSON</span>
                </button>
              </div>
            </div>

            <textarea
              rows={3}
              value={bulkDomainText}
              onChange={(e) => setBulkDomainText(e.target.value)}
              placeholder={'example-games.com,BLOCK\nkhanacademy.org,ALLOW\n# Or paste JSON: {"blockedDomains":[...],"allowedDomains":[...]}'}
              className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono text-white"
            />
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="text-xs text-slate-400">
                {bulkDomainFeedback || 'Invalid hostnames and duplicate entries are automatically sanitized before publishing.'}
              </div>
              <button
                type="button"
                disabled={busyAction === 'policy_update' || !bulkDomainText.trim()}
                onClick={() => void handleImportDomainRules()}
                className="px-3.5 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-white text-xs font-semibold cursor-pointer"
              >
                Import &amp; Publish Rules
              </button>
            </div>
          </section>
        </div>
      )}

      {/* SECTION: TRANSACTIONAL POLICY HISTORY & ONE-CLICK ROLLBACK */}
      {activeSection === 'history' && selectedChild && (
        <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div>
              <h3 className="text-sm font-bold text-white">
                Immutable Policy History &amp; Rollback — {selectedChild.displayName}
              </h3>
              <p className="text-xs text-slate-400">
                Every policy publish writes an immutable signed snapshot. Restoring any prior revision publishes a new monotonic version (v{selectedChild.policyVersion + 1}) so Child devices never violate anti-rollback checks.
              </p>
            </div>
            <span className="font-mono text-xs tabular-nums text-indigo-300">
              Current Active: v{selectedChild.policyVersion}
            </span>
          </div>

          {selectedChildPolicyHistory.length === 0 ? (
            <div className="py-8 text-center text-xs text-slate-400 border-t border-slate-800">
              No immutable policy revisions recorded yet. Edit any daily cap, curfew, or app rule to create the first signed revision entry.
            </div>
          ) : (
            <div className="divide-y divide-slate-800 border-t border-slate-800">
              {selectedChildPolicyHistory.map((rev) => {
                const isCurrent = rev.version === selectedChild.policyVersion;
                return (
                  <div
                    key={rev.id}
                    className="py-4 flex flex-wrap items-center justify-between gap-4 text-xs"
                  >
                    <div className="space-y-1 min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-mono font-bold text-white">v{rev.version}</span>
                        <span className="font-mono text-[11px] text-slate-400">
                          {rev.publishedByActor}
                        </span>
                        <span className="text-slate-500">·</span>
                        <span className="font-mono tabular-nums text-slate-400">
                          {formatTimestamp(rev.createdAt)}
                        </span>
                        {isCurrent && (
                          <span className="font-mono text-[11px] text-emerald-400 font-semibold">
                            ACTIVE
                          </span>
                        )}
                        {rev.rollbackFromVersion > 0 && (
                          <span className="font-mono text-[11px] text-amber-300">
                            Restored from v{rev.rollbackFromVersion}
                          </span>
                        )}
                      </div>
                      <div className="text-slate-200">{rev.summary}</div>
                      <div className="font-mono tabular-nums text-[11px] text-slate-400">
                        Daily {rev.dailyTotalLimitMinutes}m · Lock {rev.instantLockActive ? 'ON' : 'OFF'} · Bedtime{' '}
                        {rev.bedtimeEnabled ? `${rev.bedtimeWeekdayStart}–${rev.bedtimeWeekdayEnd}` : 'OFF'} ·{' '}
                        {rev.appRules?.length || 0} app rules · {rev.blockedDomains?.length || 0} blocked domains
                        {rev.policyChecksum ? ` · SHA ${rev.policyChecksum.slice(0, 12)}` : ''}
                      </div>
                    </div>

                    {!isCurrent && (
                      <button
                        type="button"
                        disabled={busyAction === `rollback_${rev.id}`}
                        onClick={() => handleRollbackPolicy(rev)}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-indigo-600 text-slate-200 hover:text-white text-xs font-semibold transition-colors cursor-pointer shrink-0"
                      >
                        <RotateCcw className="w-3.5 h-3.5" />
                        <span>
                          {busyAction === `rollback_${rev.id}` ? 'Restoring...' : 'Restore Revision'}
                        </span>
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* SECTION: EXTRA-TIME REQUESTS */}
      {activeSection === 'requests' && (
        <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-bold text-white">
                Extra-Time Requests &amp; Direct Grants
              </h3>
              <p className="text-xs text-slate-400">
                Approving a child request immediately grants monotonic bonus time and locks the request outcome.
              </p>
            </div>
            <span className="font-mono text-xs tabular-nums text-slate-400">
              {pendingRequestCount} pending
            </span>
          </div>

          {requests.length === 0 ? (
            <div className="py-8 text-center text-xs text-slate-400 border-t border-slate-800">
              No extra-time requests yet. Requests submitted from the Child Android APK or direct grants will appear here in real time.
            </div>
          ) : (
            <div className="divide-y divide-slate-800 border-t border-slate-800">
              {requests.map((req) => {
                const createdMs = req.createdAt?.toMillis?.() ?? 0;
                const remainingMs =
                  req.status === 'PENDING' && createdMs > 0
                    ? createdMs + REQUEST_TTL_MS - nowMs
                    : null;
                const isExpired = remainingMs !== null && remainingMs <= 0;
                const remSec = remainingMs !== null && remainingMs > 0 ? Math.ceil(remainingMs / 1000) : 0;
                const remMm = String(Math.floor(remSec / 60)).padStart(2, '0');
                const remSs = String(remSec % 60).padStart(2, '0');

                return (
                  <div
                    key={req.id}
                    className="py-3.5 flex flex-wrap items-center justify-between gap-4 text-xs"
                  >
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-semibold text-white">{req.childName}</span>
                        <span className="font-mono tabular-nums text-indigo-300">
                          +{req.requestedMinutes}m
                        </span>
                        <span className="text-slate-300">for {req.appName}</span>
                        <span
                          className={`font-mono text-[10px] font-bold ${
                            req.status === 'PENDING'
                              ? isExpired
                                ? 'text-red-400'
                                : 'text-amber-400'
                              : req.status === 'DENIED'
                              ? 'text-red-400'
                              : 'text-emerald-400'
                          }`}
                        >
                          {req.status === 'PENDING' && isExpired ? 'EXPIRED (>15m TTL)' : req.status}
                        </span>
                        {req.status === 'PENDING' && !isExpired && remainingMs !== null && (
                          <span className="font-mono text-[10px] tabular-nums text-amber-300 bg-amber-950/50 border border-amber-500/30 px-1.5 py-0.5 rounded">
                            TTL {remMm}:{remSs}
                          </span>
                        )}
                      </div>
                      <div className="text-slate-400">
                        {req.reason || 'No reason provided'} · {formatTimestamp(req.createdAt)}
                      </div>
                    </div>

                    {req.status === 'PENDING' && (
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          disabled={busyAction === `req_${req.id}` || isExpired}
                          onClick={() => handleResolveRequest(req, 'APPROVED')}
                          title={isExpired ? 'Approval locked after 15-minute TTL (FR-025)' : 'Approve extra time'}
                          className="px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 disabled:bg-slate-800 disabled:text-slate-500 disabled:cursor-not-allowed text-white font-semibold cursor-pointer"
                        >
                          Approve
                        </button>
                        <button
                          type="button"
                          disabled={busyAction === `req_${req.id}`}
                          onClick={() => handleResolveRequest(req, 'DENIED')}
                          className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-red-600 text-slate-200 hover:text-white font-semibold cursor-pointer"
                        >
                          {isExpired ? 'Dismiss' : 'Deny'}
                        </button>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* SECTION: MULTI-DEVICE MANAGEMENT */}
      {activeSection === 'devices' && (
        <div className="space-y-4">
          <LiveAuthDiagnosticCard
            familyId={family?.id}
            familyName={family?.familyName}
            selectedChildId={selectedChild?.id}
          />
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-bold text-white">Enrolled Family Devices</h3>
              <p className="text-xs text-slate-400">
                Assign paired Android child phones to any child profile or remotely revoke/unpair a device.
              </p>
            </div>
            <button
              type="button"
              onClick={handleOpenChildPairModal}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
            >
              <QrCode className="w-3.5 h-3.5" />
              <span>Pair New Child Device</span>
            </button>
          </div>

          {devices.length === 0 ? (
            <div className="py-8 text-center text-xs text-slate-400 border-t border-slate-800">
              No devices enrolled yet. Issue a 15-minute single-use FGCHILD31 Pairing QR (here or directly in Android Parent Mode) and scan it in FamilyGuard™ v3.1 Child Mode.
            </div>
          ) : (
            <div className="divide-y divide-slate-800 border-t border-slate-800">
              {devices.map((dev) => {
                const conn = getConnectivityStatus(dev, nowMs);
                const permMatrix: DevicePermissionMatrix = dev.permissions || {
                  usageAccess: dev.usageAccessGranted ? 'GRANTED' : 'REQUIRED',
                  overlay: dev.overlayGranted ? 'GRANTED' : 'REQUIRED',
                  vpn: dev.vpnRunning ? 'GRANTED' : 'REQUIRED',
                  batteryOptimization: dev.batteryUnoptimized ? 'GRANTED' : 'REQUIRED',
                  accessibility: 'NOT_APPLICABLE',
                  deviceAdmin:
                    dev.provisioningMode === 'MANAGED_DEVICE_OWNER' ? 'GRANTED' : 'NOT_REQUESTED',
                };
                const permEntries: Array<[string, string]> = [
                  ['Usage Access', permMatrix.usageAccess],
                  ['Overlay', permMatrix.overlay],
                  ['Local VPN', permMatrix.vpn],
                  ['Battery Exemption', permMatrix.batteryOptimization],
                  ['Accessibility', permMatrix.accessibility],
                  ['Device Admin', permMatrix.deviceAdmin],
                ];
                return (
                  <div key={dev.id} className="py-4 space-y-3 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-4">
                      <div className="space-y-1">
                        <div className="flex flex-wrap items-center gap-2 font-semibold text-white">
                          {renamingDeviceId === dev.id ? (
                            <div className="flex items-center gap-2">
                              <input
                                type="text"
                                maxLength={80}
                                value={renameDeviceDraft}
                                onChange={(e) => setRenameDeviceDraft(e.target.value)}
                                className="bg-slate-950 border border-indigo-500 rounded px-2 py-1 text-xs text-white"
                              />
                              <button
                                type="button"
                                disabled={busyAction === `rename_${dev.id}`}
                                onClick={() => void handleRenameDevice(dev)}
                                className="px-2.5 py-1 rounded bg-indigo-600 hover:bg-indigo-500 text-white text-xs cursor-pointer"
                              >
                                Save
                              </button>
                              <button
                                type="button"
                                onClick={() => setRenamingDeviceId(null)}
                                className="px-2 py-1 rounded bg-slate-800 text-slate-300 text-xs cursor-pointer"
                              >
                                Cancel
                              </button>
                            </div>
                          ) : (
                            <>
                              <span>{dev.deviceLabel || dev.deviceName}</span>
                              {dev.status !== 'REVOKED' && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    setRenamingDeviceId(dev.id);
                                    setRenameDeviceDraft(dev.deviceLabel || dev.deviceName);
                                  }}
                                  className="text-slate-400 hover:text-indigo-300 cursor-pointer"
                                  title="Rename device"
                                >
                                  <Pencil className="w-3 h-3" />
                                </button>
                              )}
                            </>
                          )}
                          <span
                            className={`font-mono text-[10px] ${
                              dev.status === 'ACTIVE'
                                ? 'text-emerald-400'
                                : dev.status === 'DEGRADED'
                                ? 'text-amber-400'
                                : 'text-red-400'
                            }`}
                          >
                            {dev.status}
                          </span>
                          <span className="text-slate-500">·</span>
                          <span
                            className={`font-mono text-[10px] ${
                              conn.tone === 'emerald'
                                ? 'text-emerald-400'
                                : conn.tone === 'amber'
                                ? 'text-amber-400'
                                : 'text-red-400'
                            }`}
                          >
                            {dev.connectivity || conn.label}
                          </span>
                          <span className="text-slate-500">·</span>
                          <span className="font-mono text-[10px] text-slate-400">
                            {formatProvisioningMode(dev.provisioningMode)}
                          </span>
                        </div>
                        <div className="font-mono tabular-nums text-slate-400">
                          {dev.model ? `${dev.model} · ` : ''}
                          {dev.osVersion} · {dev.agentVersion} · Battery {dev.batteryPercent}%
                          {dev.charging ? ' ⚡' : ''} · Enforced v
                          {dev.enforcedPolicyVersion ?? dev.appliedPolicyVersion} ·{' '}
                          {dev.installedApps?.length || 0} apps
                          {dev.privateDnsActive
                            ? ` · Private DNS: ${dev.privateDnsServer || 'ON'}`
                            : ''}
                        </div>
                      </div>

                      <div className="flex items-center gap-2">
                        <select
                          value={dev.childId}
                          disabled={dev.status === 'REVOKED'}
                          onChange={(e) => void handleReassignDevice(dev, e.target.value)}
                          className="bg-slate-950 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs text-white disabled:opacity-50"
                        >
                          {children.map((c) => (
                            <option key={c.id} value={c.id}>
                              {c.displayName}
                            </option>
                          ))}
                        </select>

                        {dev.status !== 'REVOKED' && (
                          <button
                            type="button"
                            disabled={busyAction === `revoke_${dev.id}`}
                            onClick={() => void handleRevokeDevice(dev)}
                            className="px-3 py-1.5 rounded-lg bg-red-600/20 hover:bg-red-600 text-red-300 hover:text-white border border-red-500/30 font-semibold cursor-pointer"
                          >
                            Revoke / Unpair
                          </button>
                        )}
                      </div>
                    </div>

                    {/* 6-State Android OS Permission Matrix (FR-08) */}
                    <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-2 pt-1">
                      {permEntries.map(([label, state]) => (
                        <div
                          key={label}
                          className="rounded-lg bg-slate-950 border border-slate-800 px-2.5 py-1.5"
                        >
                          <div className="text-[10px] text-slate-500">{label}</div>
                          <div
                            className={`font-mono text-[11px] font-semibold ${
                              state === 'GRANTED'
                                ? 'text-emerald-400'
                                : state === 'REVOKED' || state === 'REQUIRED'
                                ? 'text-amber-300'
                                : 'text-slate-400'
                            }`}
                          >
                            {state}
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>
          )}

          {/* Hardware Capability & Removal Disclosure Matrix (FR-023 / FR-027 / FR-028) */}
          <div className="pt-4 border-t border-slate-800 space-y-3">
            <div>
              <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300">
                Truthful Hardware Capability &amp; Removal Disclosure (FR-023 / FR-027 / FR-028)
              </h4>
              <p className="text-xs text-slate-400 mt-0.5">
                FamilyGuard™ discloses exact Android OS enforcement boundaries based on each device&apos;s verified provisioning mode.
              </p>
            </div>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
              <div className="rounded-lg bg-slate-950 border border-slate-800 p-4 space-y-1.5">
                <div className="font-semibold text-white">Standard Companion Mode</div>
                <p className="text-slate-400">
                  Enforces UsageStats limits, Focus Schedules, full-screen Lock Overlay, Local VPN DNS filtering, and Guardian PIN lock inside the app.
                </p>
                <p className="text-amber-300/90 text-[11px]">
                  OS Limit: Android Settings still permits Force Stop, Uninstall, or Private DNS override; FamilyGuard™ detects these events and raises Guardian tamper alerts.
                </p>
              </div>
              <div className="rounded-lg bg-slate-950 border border-emerald-500/30 p-4 space-y-1.5">
                <div className="font-semibold text-emerald-300">Managed Device Owner Mode (Optional)</div>
                <p className="text-slate-400">
                  Verified via <span className="font-mono">DevicePolicyManager.isDeviceOwnerApp()</span>. Enables OS-level uninstall blocking, always-on VPN lockdown, and Safe Mode restrictions.
                </p>
                <p className="text-slate-400 text-[11px]">
                  Removal requires verified Guardian PIN inside Child Mode or a full device factory reset.
                </p>
              </div>
            </div>
          </div>
        </section>
        </div>
      )}

      {/* SECTION: PARENT FEEDBACK & OPT-IN DIAGNOSTICS CENTRE (FR-11, FR-12) */}
      {activeSection === 'feedback' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <form
            onSubmit={handleSubmitFeedback}
            className="lg:col-span-6 rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4"
          >
            <div>
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <MessageSquare className="w-4 h-4 text-indigo-400" />
                <span>Submit Product Feedback or Issue Report</span>
              </h3>
              <p className="text-xs text-slate-400 mt-0.5">
                Feedback routes to Support Triage with zero child activity exposure. Technical diagnostics are disabled by default and strictly opt-in per submission.
              </p>
            </div>

            <label className="block space-y-1">
              <span className="text-xs font-medium text-slate-300">Category</span>
              <select
                value={fbCategory}
                onChange={(e) => setFbCategory(e.target.value as FeedbackCategory)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
              >
                <option value="BUG_REPORT">Bug Report</option>
                <option value="FEATURE_REQUEST">Feature Request</option>
                <option value="USABILITY">Usability</option>
                <option value="PERFORMANCE">Performance</option>
                <option value="DEVICE_COMPATIBILITY">Device Compatibility</option>
                <option value="GENERAL_FEEDBACK">General Feedback</option>
              </select>
            </label>

            <label className="block space-y-1">
              <span className="text-xs font-medium text-slate-300">
                Description (5–2,000 characters)
              </span>
              <textarea
                rows={4}
                required
                minLength={5}
                maxLength={2000}
                placeholder="Describe what happened, expected behavior, or your suggestion..."
                value={fbDescription}
                onChange={(e) => setFbDescription(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
              />
            </label>

            {/* Opt-In Sanitized Diagnostics Toggle & Preview (FR-12) */}
            <div className="rounded-lg bg-slate-950 border border-slate-800 p-4 space-y-3">
              <label className="flex items-center justify-between gap-3 cursor-pointer">
                <span className="text-xs font-semibold text-white">
                  Attach Optional Sanitized Technical Diagnostics (OFF by default)
                </span>
                <input
                  type="checkbox"
                  checked={fbDiagnosticsOptIn}
                  onChange={(e) => {
                    const checked = e.target.checked;
                    setFbDiagnosticsOptIn(checked);
                    if (checked) {
                      setFbDiagCapturedAtIso(new Date().toISOString().slice(0, 30));
                    } else {
                      setFbDiagnosticsConsent(false);
                      setFbDiagCapturedAtIso('');
                    }
                  }}
                  className="rounded border-slate-700 bg-slate-900 text-indigo-600"
                />
              </label>

              {fbDiagnosticsOptIn && (
                <div className="space-y-3 pt-2 border-t border-slate-800 text-xs">
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    <input
                      type="text"
                      maxLength={80}
                      placeholder="Optional error code (e.g. SYNC_409)"
                      value={fbErrorCode}
                      onChange={(e) => setFbErrorCode(e.target.value)}
                      className="bg-slate-900 border border-slate-800 rounded px-2.5 py-1.5 text-xs text-white"
                    />
                    <input
                      type="text"
                      maxLength={300}
                      placeholder="Optional technical note (auto-scrubbed)"
                      value={fbDiagnosticNote}
                      onChange={(e) => setFbDiagnosticNote(e.target.value)}
                      className="bg-slate-900 border border-slate-800 rounded px-2.5 py-1.5 text-xs text-white"
                    />
                  </div>

                  <div className="space-y-1">
                    <div className="text-[11px] font-semibold text-indigo-300">
                      Exact Redacted Payload Preview (Committed Byte-for-Byte · 90-Day Retention)
                    </div>
                    <pre className="p-2.5 rounded bg-slate-900 border border-slate-800 font-mono text-[11px] text-slate-300 overflow-x-auto">
                      {JSON.stringify(previewedDiagnosticPayload, null, 2)}
                    </pre>
                    <p className="text-[11px] text-slate-400">
                      Excluded automatically: emails, Bearer/JWT tokens, phone numbers, URLs, hex secrets, Guardian PINs, child names, messages, and browsing history.
                    </p>
                  </div>

                  <label className="flex items-start gap-2 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={fbDiagnosticsConsent}
                      onChange={(e) => setFbDiagnosticsConsent(e.target.checked)}
                      className="mt-0.5 rounded border-slate-700 bg-slate-900 text-indigo-600"
                    />
                    <span className="text-[11px] text-slate-200">
                      I have reviewed the exact redacted diagnostic preview above and explicitly consent to attach it to this submission (90-day retention window; owner-deletable anytime, manual operator purge after expiry).
                    </span>
                  </label>
                </div>
              )}
            </div>

            <button
              type="submit"
              disabled={busyAction === 'submit_feedback'}
              className="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white text-xs font-semibold cursor-pointer"
            >
              <Send className="w-3.5 h-3.5" />
              <span>{busyAction === 'submit_feedback' ? 'Submitting...' : 'Submit Feedback'}</span>
            </button>
          </form>

          {/* My Family Feedback History (Paginated) */}
          <section className="lg:col-span-6 rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex items-start justify-between gap-2">
              <div>
                <h3 className="text-sm font-bold text-white">
                  My Feedback History ({feedbackList.length})
                </h3>
                <p className="text-xs text-slate-400 mt-0.5">
                  Showing {Math.min(fbVisibleLimit, feedbackList.length)} of {feedbackList.length} family submission(s) from Android Parent Mode and this companion console.
                </p>
              </div>
            </div>

            {feedbackList.length === 0 ? (
              <div className="py-10 text-center text-xs text-slate-500 border-t border-slate-800">
                No feedback submissions yet for this family workspace.
              </div>
            ) : (
              <>
                <div className="divide-y divide-slate-800 border-t border-slate-800">
                  {feedbackList.slice(0, fbVisibleLimit).map((item) => (
                    <div key={item.id} className="py-3.5 space-y-1.5 text-xs">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2 font-mono text-[11px] text-slate-400">
                          <span className="text-white font-semibold">{item.category}</span>
                          <span>·</span>
                          <span>{item.platform}</span>
                          <span>·</span>
                          <span>v{item.appVersion}</span>
                          {item.diagnosticsOptIn && (
                            <>
                              <span>·</span>
                              <span className="text-indigo-300">Diagnostics attached</span>
                            </>
                          )}
                        </div>
                        <span
                          className={`font-mono text-[11px] font-semibold ${
                            item.status === 'RESOLVED' || item.status === 'CLOSED'
                              ? 'text-emerald-400'
                              : item.status === 'IN_PROGRESS' || item.status === 'PLANNED'
                              ? 'text-indigo-300'
                              : 'text-amber-300'
                          }`}
                        >
                          {item.status}
                        </span>
                      </div>
                      <p className="text-slate-300 leading-relaxed">{item.description}</p>
                      {item.triageNote && (
                        <div className="rounded bg-slate-950 border border-slate-800 px-3 py-2 text-[11px] text-emerald-300">
                          Support Note: {item.triageNote}
                        </div>
                      )}
                      <div className="text-[11px] font-mono tabular-nums text-slate-500">
                        Submitted {formatTimestamp(item.createdAt)}
                      </div>
                    </div>
                  ))}
                </div>
                {feedbackList.length > fbVisibleLimit && (
                  <button
                    type="button"
                    onClick={() => setFbVisibleLimit((prev) => prev + 10)}
                    className="w-full py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
                  >
                    Load More Feedback ({feedbackList.length - fbVisibleLimit} remaining)
                  </button>
                )}
              </>
            )}
          </section>
        </div>
      )}

      {/* SECTION: IMMUTABLE AUDIT LOG & GUARDIAN PIN */}
      {activeSection === 'audit' && (
        <div className="space-y-6">
          {/* Multi-Guardian Membership Lifecycle (FR-04, Phase 7) */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h3 className="text-sm font-bold text-white flex items-center gap-2">
                  <Users className="w-4 h-4 text-indigo-400" />
                  <span>Multi-Guardian Memberships &amp; Role Governance (FR-04)</span>
                </h3>
                <p className="text-xs text-slate-400 mt-0.5">
                  Server-enforced RBAC across this tenant boundary. Schema v{family.schemaVersion || 31}
                  {family.pilotInvitationId ? ` · Pilot Invite ${family.pilotInvitationId}` : ' · Grandfathered v3.0 / Owner Workspace'}.
                </p>
              </div>
              <span className="font-mono text-[11px] px-2.5 py-1 rounded-md bg-slate-950 border border-slate-700 text-indigo-300">
                Your Role: {currentGuardianRole}
              </span>
            </div>

            {members.length === 0 ? (
              <div className="rounded-lg bg-slate-950 border border-slate-800 px-4 py-3 text-xs text-slate-300 flex items-center justify-between">
                <span>{family.guardianDisplayName} ({user.email})</span>
                <span className="font-mono text-emerald-400">PRIMARY_GUARDIAN · ACTIVE</span>
              </div>
            ) : (
              <div className="divide-y divide-slate-800 border border-slate-800 rounded-lg bg-slate-950">
                {members.map((m) => (
                  <div
                    key={m.id}
                    className="px-4 py-3 flex flex-wrap items-center justify-between gap-3 text-xs"
                  >
                    <div>
                      <span className="font-semibold text-white">
                        {m.displayName || m.uid}
                      </span>
                      <span className="text-slate-500 font-mono ml-2">({m.uid.slice(0, 12)}…)</span>
                    </div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-[11px] text-indigo-300">{m.role}</span>
                      <span className="text-slate-600">·</span>
                      <span
                        className={`font-mono text-[11px] ${
                          m.status === 'ACTIVE'
                            ? 'text-emerald-400'
                            : m.status === 'REVOKED'
                            ? 'text-red-400'
                            : 'text-amber-300'
                        }`}
                      >
                        {m.status}
                      </span>
                      {isPrimaryGuardian &&
                        m.role !== 'PRIMARY_GUARDIAN' &&
                        m.status !== 'REVOKED' && (
                          <>
                            <button
                              type="button"
                              disabled={busyAction === `role_${m.uid}`}
                              onClick={() =>
                                handleUpdateMemberRole(
                                  m,
                                  m.role === 'GUARDIAN' ? 'READ_ONLY_GUARDIAN' : 'GUARDIAN'
                                )
                              }
                              className="ml-2 px-2.5 py-1 rounded bg-slate-800 hover:bg-slate-700 text-slate-200 text-[11px] font-medium cursor-pointer"
                            >
                              {m.role === 'GUARDIAN' ? 'Set Read-Only' : 'Promote to Guardian'}
                            </button>
                            <button
                              type="button"
                              disabled={busyAction === `revoke_member_${m.uid}`}
                              onClick={() => handleRevokeMember(m)}
                              className="px-2.5 py-1 rounded bg-red-950/60 hover:bg-red-900/70 border border-red-500/30 text-red-300 text-[11px] font-semibold cursor-pointer"
                            >
                              Revoke Access
                            </button>
                          </>
                        )}
                    </div>
                  </div>
                ))}
              </div>
            )}

            {/* Primary Guardian Only: Single-Use Secondary Guardian Invitations */}
            {isPrimaryGuardian && (
              <div className="border-t border-slate-800 pt-4 space-y-4">
                <form
                  onSubmit={handleCreateGuardianInvite}
                  className="grid grid-cols-1 md:grid-cols-12 gap-3 items-end"
                >
                  <label className="md:col-span-4 space-y-1 block">
                    <span className="text-[11px] font-semibold text-slate-300">
                      Invited Role (72h single-use)
                    </span>
                    <select
                      value={inviteRole}
                      onChange={(e) =>
                        setInviteRole(e.target.value as 'GUARDIAN' | 'READ_ONLY_GUARDIAN')
                      }
                      className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
                    >
                      <option value="GUARDIAN">GUARDIAN (Manage children, policies &amp; requests)</option>
                      <option value="READ_ONLY_GUARDIAN">READ_ONLY_GUARDIAN (View-only oversight)</option>
                    </select>
                  </label>
                  <label className="md:col-span-5 space-y-1 block">
                    <span className="text-[11px] font-semibold text-slate-300">
                      Recipient Label / Email Hint (Optional)
                    </span>
                    <input
                      type="text"
                      maxLength={120}
                      value={inviteEmailHint}
                      onChange={(e) => setInviteEmailHint(e.target.value)}
                      placeholder="e.g. co-parent@example.com"
                      className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs text-white"
                    />
                  </label>
                  <div className="md:col-span-3">
                    <button
                      type="submit"
                      disabled={busyAction === 'guardian_invite_create'}
                      className="w-full inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                    >
                      <Plus className="w-3.5 h-3.5" />
                      <span>Issue Invite Token</span>
                    </button>
                  </div>
                </form>

                {latestGuardianInviteToken && (
                  <div className="rounded-lg bg-emerald-950/30 border border-emerald-500/30 p-3.5 space-y-2">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-semibold text-emerald-300">
                        Single-Use Guardian Invite Token (Share securely out-of-band)
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          void navigator.clipboard.writeText(latestGuardianInviteToken);
                          setCopiedGuardianInvite(true);
                          showToast('Guardian invite token copied.');
                        }}
                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-emerald-600 hover:bg-emerald-500 text-white text-[11px] font-semibold cursor-pointer"
                      >
                        {copiedGuardianInvite ? (
                          <Check className="w-3 h-3" />
                        ) : (
                          <Copy className="w-3 h-3" />
                        )}
                        <span>{copiedGuardianInvite ? 'Copied' : 'Copy Token'}</span>
                      </button>
                    </div>
                    <div className="font-mono text-[11px] text-slate-200 break-all bg-slate-950 rounded p-2 border border-slate-800">
                      {latestGuardianInviteToken}
                    </div>
                  </div>
                )}

                {guardianInvitations.length > 0 && (
                  <div className="space-y-1.5">
                    <div className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                      Issued Guardian Invitations ({guardianInvitations.length})
                    </div>
                    <div className="divide-y divide-slate-800 border border-slate-800 rounded-lg bg-slate-950">
                      {guardianInvitations.slice(0, 8).map((inv) => (
                        <div
                          key={inv.id}
                          className="px-3.5 py-2 flex flex-wrap items-center justify-between gap-2 text-xs"
                        >
                          <div className="space-y-0.5">
                            <div className="font-mono text-slate-200">
                              {inv.id}{' '}
                              <span className="text-indigo-300">· {inv.role}</span>
                              {inv.targetEmailHint ? (
                                <span className="text-slate-400 font-sans ml-2">
                                  ({inv.targetEmailHint})
                                </span>
                              ) : null}
                            </div>
                            <div className="text-[11px] text-slate-500 font-mono">
                              Expires {formatTimestamp(inv.expiresAt)}
                              {inv.claimedByUid ? ` · Accepted by ${inv.claimedByUid.slice(0, 12)}…` : ''}
                            </div>
                          </div>
                          <div className="flex items-center gap-2">
                            <span
                              className={`font-mono text-[11px] ${
                                inv.status === 'OPEN'
                                  ? 'text-emerald-400'
                                  : inv.status === 'ACCEPTED'
                                  ? 'text-indigo-300'
                                  : 'text-slate-500'
                              }`}
                            >
                              {inv.status}
                            </span>
                            {inv.status === 'OPEN' && (
                              <button
                                type="button"
                                disabled={busyAction === `revoke_inv_${inv.id}`}
                                onClick={() => handleRevokeGuardianInvite(inv.id)}
                                className="px-2 py-1 rounded bg-slate-800 hover:bg-red-900/60 text-red-300 text-[11px] font-medium cursor-pointer"
                              >
                                Revoke
                              </button>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )}
          </section>
          {/* Guardian Anti-Tamper PIN Update */}
          <form
            onSubmit={handleUpdateGuardianPin}
            className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col sm:flex-row sm:items-end justify-between gap-4"
          >
            <div className="space-y-1 max-w-xl">
              <div className="flex items-center gap-2 text-sm font-bold text-white">
                <KeyRound className="w-4 h-4 text-indigo-400" />
                <span>Guardian Security Vault PIN</span>
              </div>
              <p className="text-xs text-slate-400">
                Stored strictly as a salted PBKDF2-HMAC-SHA256 verifier inside your guardian-only security vault and never synced to Child profiles or pairing QR codes. Protected Child actions (unpairing, stopping the monitor, or pausing DNS filtering) require a short-lived, single-use Parent-signed unlock code issued in Parent Mode.
              </p>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              <input
                type="password"
                inputMode="numeric"
                placeholder="New 4–6 digit PIN"
                value={newGuardianPin}
                onChange={(e) =>
                  setNewGuardianPin(e.target.value.replace(/\D/g, '').slice(0, 6))
                }
                className="w-40 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono text-white"
              />
              <button
                type="submit"
                disabled={busyAction === 'pin_update'}
                className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
              >
                Update PIN
              </button>
            </div>
          </form>

          {/* Guardian Notification Preferences (FR-034) & Starter Tier Governance (FR-035) */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
            <form
              onSubmit={handleSaveNotificationPrefs}
              className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4"
            >
              <div>
                <h3 className="text-sm font-bold text-white flex items-center gap-2">
                  <Bell className="w-4 h-4 text-indigo-400" />
                  <span>Guardian Notification Preferences &amp; Quiet Hours (FR-034)</span>
                </h3>
                <p className="text-xs text-slate-400 mt-0.5">
                  Synced to your family document and honored by Parent Mode on Android without paid push servers.
                </p>
              </div>

              <div className="space-y-2.5 text-xs">
                {(
                  [
                    ['tamperAlerts', 'Tamper & Private DNS Bypass Alerts'],
                    ['extraTimeRequests', 'Child Extra-Time Request Notifications'],
                    ['heartbeatAlerts', 'Missing Heartbeat / Offline Alerts'],
                    ['quietHoursEnabled', 'Enable Guardian Quiet Hours'],
                    ['criticalOverride', 'Allow Critical Tamper Override During Quiet Hours'],
                  ] as Array<[keyof GuardianNotificationPrefs, string]>
                ).map(([key, label]) => (
                  <label key={key} className="flex items-center justify-between gap-3 cursor-pointer">
                    <span className="text-slate-200">{label}</span>
                    <input
                      type="checkbox"
                      checked={Boolean(notifPrefsDraft[key])}
                      onChange={(e) =>
                        setNotifPrefsDraft((prev) => ({ ...prev, [key]: e.target.checked }))
                      }
                      className="rounded border-slate-700 bg-slate-950 text-indigo-600 focus:ring-indigo-500"
                    />
                  </label>
                ))}
              </div>

              {notifPrefsDraft.quietHoursEnabled && (
                <div className="grid grid-cols-2 gap-3 text-xs pt-1">
                  <label className="space-y-1">
                    <span className="text-slate-400 block">Quiet Start</span>
                    <input
                      type="time"
                      value={notifPrefsDraft.quietStart}
                      onChange={(e) =>
                        setNotifPrefsDraft((prev) => ({ ...prev, quietStart: e.target.value }))
                      }
                      className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 font-mono text-white"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-400 block">Quiet End</span>
                    <input
                      type="time"
                      value={notifPrefsDraft.quietEnd}
                      onChange={(e) =>
                        setNotifPrefsDraft((prev) => ({ ...prev, quietEnd: e.target.value }))
                      }
                      className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 font-mono text-white"
                    />
                  </label>
                </div>
              )}

              <div className="flex justify-end pt-1">
                <button
                  type="submit"
                  disabled={busyAction === 'notif_prefs'}
                  className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-white text-xs font-semibold cursor-pointer"
                >
                  {busyAction === 'notif_prefs' ? 'Saving...' : 'Save Preferences'}
                </button>
              </div>
            </form>

            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
              <div className="flex items-center justify-between gap-3">
                <div>
                  <h3 className="text-sm font-bold text-white flex items-center gap-2">
                    <Shield className="w-4 h-4 text-emerald-400" />
                    <span>Plan &amp; Entitlement Governance (FR-035)</span>
                  </h3>
                  <p className="text-xs text-slate-400 mt-0.5">
                    Server-enforced immutable entitlement under ADR-001 Zero-Cost Firebase Starter Tier.
                  </p>
                </div>
                <span className="font-mono text-[11px] font-bold px-2.5 py-1 rounded bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">
                  {family?.planTier || 'FREE_STARTER'}
                </span>
              </div>

              <div className="rounded-lg bg-slate-950 border border-slate-800 p-4 space-y-2 text-xs">
                <div className="flex items-center justify-between">
                  <span className="text-slate-400">Active Tier</span>
                  <span className="font-semibold text-white">Zero-Cost Firebase Starter Tier</span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-slate-400">Cloud Functions / Blaze Triggers</span>
                  <span className="font-mono text-emerald-400">0 (Strictly Disabled)</span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-slate-400">Client Tier Escalation Guard</span>
                  <span className="font-mono text-emerald-400">Immutable in firestore.rules</span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-slate-400">All P0 + P1 + P2 Features</span>
                  <span className="font-semibold text-emerald-300">Included at $0/mo</span>
                </div>
              </div>

              <p className="text-[11px] text-slate-400 leading-relaxed">
                Copyright © 2026 Gunjan Bhatjiwale. All rights reserved. FamilyGuard™ operates strictly on zero-cost Firebase Starter Tier quotas and local encrypted LAN peer sync with zero external billing gateways.
              </p>
            </section>
          </div>

          {/* P0-2 Live Sync Cursors & FG30-FR-030 Privacy Export / Verifiable Family Deletion */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3">
              <h3 className="text-sm font-bold text-white">
                P0-2 Two-Way Sync Cursors ({syncCursors.length})
              </h3>
              <p className="text-xs text-slate-400">
                Real-time reconciliation cursors reported by Parent Mode and Child Mode devices after reconnection.
              </p>
              {syncCursors.length === 0 ? (
                <p className="text-xs text-slate-500">
                  No device sync cursors recorded yet. Cursors appear automatically when v3.0 Android devices sync.
                </p>
              ) : (
                <div className="space-y-2">
                  {syncCursors.map((c) => (
                    <div
                      key={c.id}
                      className="rounded-lg bg-slate-950 border border-slate-800 px-3 py-2 text-xs flex items-center justify-between gap-2"
                    >
                      <div>
                        <div className="font-mono font-semibold text-white">
                          {c.role} · {c.deviceId}
                        </div>
                        <div className="text-slate-400">
                          Reconciled v{c.lastReconciledPolicyVersion} · Outbox: {c.pendingOutboxCount} · {c.transportMode}
                        </div>
                      </div>
                      <span className="font-mono text-[11px] text-slate-400">
                        {formatTimestamp(c.lastSyncAt)}
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3">
              <h3 className="text-sm font-bold text-white">
                DPDP / GDPR Privacy Controls (FG30-FR-030)
              </h3>
              <p className="text-xs text-slate-400">
                Export all family settings, children, devices, and audit logs as secret-scrubbed portable JSON (zero tokens or PIN hashes), lock &amp; verifiably delete your family workspace (all 14 subcollections), or separately delete your Firebase Auth login account.
              </p>
              <div className="flex flex-wrap gap-2.5 pt-1">
                <button
                  type="button"
                  onClick={handleExportPrivacyJson}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export Privacy JSON</span>
                </button>
                {isPrimaryGuardian && (
                  <button
                    type="button"
                    onClick={() => {
                      setShowDeleteAccountConfirm(false);
                      setShowDeleteFamilyConfirm(true);
                    }}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-red-600/20 hover:bg-red-600/30 border border-red-500/40 text-red-300 text-xs font-semibold cursor-pointer"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    <span>{family.status === 'CLOSING' ? 'Resume Family Deletion' : 'Delete Entire Family'}</span>
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => {
                    setShowDeleteFamilyConfirm(false);
                    setDeleteAccountError(null);
                    setDeleteAccountPassword('');
                    setShowDeleteAccountConfirm(true);
                  }}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 border border-red-500/30 text-red-200 text-xs font-semibold cursor-pointer"
                >
                  <ShieldAlert className="w-3.5 h-3.5" />
                  <span>Delete Firebase Account</span>
                </button>
              </div>
              {deleteFamilyProgress && (
                <p className="text-xs font-mono text-amber-300">{deleteFamilyProgress}</p>
              )}
              {showDeleteFamilyConfirm && isPrimaryGuardian && (
                <div className="rounded-lg bg-red-950/40 border border-red-500/40 p-3 space-y-2 text-xs">
                  <p className="text-red-200 font-semibold">
                    Confirm permanent erasure of your family workspace?
                  </p>
                  <p className="text-red-200/80">
                    This transitions the workspace to irreversible <span className="font-mono">CLOSING</span> lock, revokes all bound child devices, paginates &amp; deletes all 14 subcollections (including guardian PIN vault, invitations, feedback, and diagnostics), verifies empty, and erases the family root and ownership index. Your Firebase Auth login account stays intact unless you separately choose Delete Firebase Account.
                  </p>
                  <div className="flex gap-2">
                    <button
                      type="button"
                      onClick={() => void handleDeleteEntireFamily()}
                      disabled={busyAction === 'delete_family'}
                      className="px-3 py-1.5 rounded bg-red-600 hover:bg-red-500 text-white font-semibold cursor-pointer"
                    >
                      {busyAction === 'delete_family' ? 'Locking & Deleting...' : 'Yes, Lock & Delete Permanently'}
                    </button>
                    <button
                      type="button"
                      onClick={() => setShowDeleteFamilyConfirm(false)}
                      className="px-3 py-1.5 rounded bg-slate-800 text-slate-300 cursor-pointer"
                    >
                      Cancel
                    </button>
                  </div>
                </div>
              )}
              {showDeleteAccountConfirm && user && (
                <div className="rounded-lg bg-red-950/40 border border-red-500/40 p-3 space-y-2.5 text-xs">
                  <p className="text-red-200 font-semibold">
                    Delete Firebase Auth Account ({user.email || user.uid})
                  </p>
                  <p className="text-red-200/80">
                    This permanently deletes your Firebase Authentication login identity. Recent re-authentication is required immediately before deletion.
                  </p>
                  {isPrimaryGuardian && (
                    <label className="flex items-start gap-2 text-red-100 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={deleteOwnedFamilyWithAccount}
                        onChange={(e) => setDeleteOwnedFamilyWithAccount(e.target.checked)}
                        className="mt-0.5"
                      />
                      <span>
                        Also lock &amp; verifiably delete my owned family workspace and all 14 cloud subcollections first (recommended — aborts account removal if family erasure is incomplete).
                      </span>
                    </label>
                  )}
                  {user.providerData.some((p) => p.providerId === 'password') && (
                    <input
                      type="password"
                      value={deleteAccountPassword}
                      onChange={(e) => setDeleteAccountPassword(e.target.value)}
                      placeholder="Confirm current account password..."
                      className="w-full max-w-sm bg-slate-950 border border-slate-700 rounded-lg px-3 py-1.5 text-xs text-white"
                    />
                  )}
                  {deleteAccountError && (
                    <p className="text-red-300 font-medium">{deleteAccountError}</p>
                  )}
                  <div className="flex gap-2">
                    <button
                      type="button"
                      onClick={() => void handleDeleteAuthAccount()}
                      disabled={busyAction === 'delete_account'}
                      className="px-3 py-1.5 rounded bg-red-600 hover:bg-red-500 text-white font-semibold cursor-pointer"
                    >
                      {busyAction === 'delete_account'
                        ? 'Re-Authenticating & Deleting...'
                        : 'Re-Authenticate & Delete Account'}
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowDeleteAccountConfirm(false);
                        setDeleteAccountPassword('');
                        setDeleteAccountError(null);
                      }}
                      className="px-3 py-1.5 rounded bg-slate-800 text-slate-300 cursor-pointer"
                    >
                      Cancel
                    </button>
                  </div>
                </div>
              )}
            </section>
          </div>

          {/* Audit Trail Table */}
          <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
              <div>
                <h3 className="text-sm font-bold text-white">Immutable Guardian Audit Log</h3>
                <p className="text-xs text-slate-400">
                  Append-only governance log capturing policy edits, remote locks, bonus grants, and child anti-tamper alerts.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <input
                  type="text"
                  placeholder="Filter logs..."
                  value={auditSearch}
                  onChange={(e) => setAuditSearch(e.target.value)}
                  className="bg-slate-950 border border-slate-800 rounded-lg px-3 py-1.5 text-xs text-white w-44"
                />
                {(['ALL', 'INFO', 'WARNING', 'CRITICAL'] as const).map((sev) => (
                  <button
                    key={sev}
                    type="button"
                    onClick={() => setAuditSeverityFilter(sev)}
                    className={`px-2.5 py-1 rounded text-[11px] font-semibold cursor-pointer ${
                      auditSeverityFilter === sev
                        ? 'bg-indigo-600 text-white'
                        : 'bg-slate-800 text-slate-400'
                    }`}
                  >
                    {sev}
                  </button>
                ))}
              </div>
            </div>

            <div className="overflow-x-auto border border-slate-800 rounded-lg">
              <table className="w-full text-left text-xs">
                <thead className="bg-slate-950 text-slate-400 border-b border-slate-800">
                  <tr>
                    <th className="px-4 py-2.5">Timestamp</th>
                    <th className="px-4 py-2.5">Severity</th>
                    <th className="px-4 py-2.5">Action</th>
                    <th className="px-4 py-2.5">Target</th>
                    <th className="px-4 py-2.5">Details</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800">
                  {filteredAuditLogs.length === 0 ? (
                    <tr>
                      <td colSpan={5} className="px-4 py-6 text-center text-slate-400">
                        No audit records match the current filter.
                      </td>
                    </tr>
                  ) : (
                    filteredAuditLogs.map((log) => (
                      <tr key={log.id} className="hover:bg-slate-800/30">
                        <td className="px-4 py-2.5 font-mono tabular-nums text-slate-400 whitespace-nowrap">
                          {formatTimestamp(log.createdAt)}
                        </td>
                        <td className="px-4 py-2.5 font-mono font-bold whitespace-nowrap">
                          <span
                            className={
                              log.severity === 'CRITICAL'
                                ? 'text-red-400'
                                : log.severity === 'WARNING'
                                ? 'text-amber-400'
                                : 'text-emerald-400'
                            }
                          >
                            {log.severity}
                          </span>
                        </td>
                        <td className="px-4 py-2.5 font-mono text-white whitespace-nowrap">
                          {log.action}
                        </td>
                        <td className="px-4 py-2.5 text-slate-300 whitespace-nowrap">
                          {log.target}
                        </td>
                        <td className="px-4 py-2.5 text-slate-400">{log.details}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {/* MODAL: ADD CHILD PROFILE */}
      {showAddChild && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <form
            onSubmit={handleAddChild}
            className="w-full max-w-md rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-white">Add Child Profile</h3>
              <button
                type="button"
                onClick={() => setShowAddChild(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">Child Name</span>
              <input
                type="text"
                required
                maxLength={60}
                placeholder="e.g. Meera"
                value={newChildName}
                onChange={(e) => setNewChildName(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white"
              />
            </label>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">DPDP Age Band</span>
              <select
                value={newChildAgeBand}
                onChange={(e) => setNewChildAgeBand(e.target.value as AgeBand)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white"
              >
                {(Object.keys(AGE_BAND_PRESETS) as AgeBand[]).map((band) => (
                  <option key={band} value={band}>
                    {AGE_BAND_PRESETS[band].label} ({AGE_BAND_PRESETS[band].dailyLimit}m/day)
                  </option>
                ))}
              </select>
            </label>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setShowAddChild(false)}
                className="px-4 py-2 rounded-lg bg-slate-800 text-slate-300 text-xs font-semibold cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={busyAction === 'add_child'}
                className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
              >
                Create Profile
              </button>
            </div>
          </form>
        </div>
      )}

      {/* MODAL: EDIT / ARCHIVE CHILD PROFILE (FR-05) */}
      {editingChild && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <form
            onSubmit={handleSaveChildProfile}
            className="w-full max-w-md rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-white">Edit Child Profile</h3>
              <button
                type="button"
                onClick={() => setEditingChild(null)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">Child Name</span>
              <input
                type="text"
                required
                maxLength={60}
                value={editChildName}
                onChange={(e) => setEditChildName(e.target.value)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white"
              />
            </label>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">DPDP Age Band</span>
              <select
                value={editChildAgeBand}
                onChange={(e) => setEditChildAgeBand(e.target.value as AgeBand)}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white"
              >
                {(Object.keys(AGE_BAND_PRESETS) as AgeBand[]).map((band) => (
                  <option key={band} value={band}>
                    {AGE_BAND_PRESETS[band].label}
                  </option>
                ))}
              </select>
            </label>

            <label className="space-y-1.5 block">
              <span className="text-xs font-semibold text-slate-300">Profile Status</span>
              <select
                value={editChildStatus}
                onChange={(e) => setEditChildStatus(e.target.value as 'ACTIVE' | 'ARCHIVED')}
                className="w-full bg-slate-950 border border-slate-800 rounded-lg px-3 py-2 text-sm text-white"
              >
                <option value="ACTIVE">Active</option>
                <option value="ARCHIVED">Archived</option>
              </select>
            </label>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setEditingChild(null)}
                className="px-4 py-2 rounded-lg bg-slate-800 text-slate-300 text-xs font-semibold cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={busyAction === 'edit_child'}
                className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
              >
                {busyAction === 'edit_child' ? 'Saving...' : 'Save Changes'}
              </button>
            </div>
          </form>
        </div>
      )}

      {/* MODAL 1: ISOLATED 15-MINUTE SINGLE-USE CHILD PAIRING QR (FGCHILD31:) */}
      {showChildPairModal && selectedChild && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5 max-h-[92vh] overflow-y-auto">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-base font-bold text-white">
                  Pair Child Phone — 15-Min Single-Use Token
                </h3>
                <p className="text-xs text-slate-400">
                  Target Child: <span className="text-white font-semibold">{selectedChild.displayName}</span> · Zero Guardian Credentials
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowChildPairModal(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {activeChildPairingSession?.status === 'CLAIMED' ? (
              <div className="rounded-xl bg-emerald-950/40 border border-emerald-500/40 p-5 text-center space-y-2">
                <CheckCircle2 className="w-8 h-8 text-emerald-400 mx-auto" />
                <div className="text-sm font-bold text-emerald-200">
                  Child Device Paired &amp; Bound
                </div>
                <p className="text-xs text-emerald-300/80 font-mono">
                  Device ID: {activeChildPairingSession.claimedDeviceId}
                </p>
              </div>
            ) : (
              <>
                <div className="flex flex-col items-center gap-3 bg-white p-5 rounded-xl">
                  <QRCodeSVG value={activeChildPairPayload} size={220} level="L" />
                  <div className="text-center space-y-0.5">
                    <div className="text-[11px] font-semibold uppercase tracking-wider text-slate-600">
                      256-Bit Single-Use QR · Numeric Cloud Fallback Disabled
                    </div>
                    <div className="text-xs font-mono text-slate-500">
                      Zero Guardian credentials or PIN hashes embedded
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between text-xs font-mono tabular-nums px-1">
                  <span className="text-slate-400">
                    Session: {activeChildPairSessionId.slice(0, 18)}
                  </span>
                  <span className="text-amber-300">
                    {activeChildPairExpiresAtMs > nowMs
                      ? `Expires in ${Math.floor((activeChildPairExpiresAtMs - nowMs) / 60_000)}m ${String(
                          Math.floor(((activeChildPairExpiresAtMs - nowMs) % 60_000) / 1000)
                        ).padStart(2, '0')}s`
                      : 'Expired'}
                  </span>
                </div>

                <div className="rounded-lg bg-slate-950 border border-slate-800 p-3.5 space-y-2 text-xs text-slate-300">
                  <div className="flex items-center gap-2 text-emerald-300 font-semibold">
                    <Shield className="w-3.5 h-3.5 shrink-0" />
                    <span>256-Bit Single-Use Child Pairing (FGCHILD31)</span>
                  </div>
                  <p className="text-slate-400 leading-relaxed">
                    1. Scan this QR (or paste the <span className="font-mono text-slate-200">FGCHILD31:</span> payload) in <strong>FamilyGuard™ v3.1 (Child Mode)</strong>. You can also generate this exact 256-bit QR directly inside Parent Mode on Android with zero Web Console dependency.
                  </p>
                  <p className="text-slate-400 leading-relaxed">
                    2. Ensure <strong>Anonymous Sign-In</strong> and <strong>Email/Password</strong> are enabled in Firebase Console (Authentication &rarr; Sign-in method) for project <span className="font-mono text-slate-200">{FIREBASE_PROJECT_ID}</span>.
                  </p>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2.5">
                  <button
                    type="button"
                    onClick={() => void handleCopyToken(activeChildPairPayload)}
                    className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                  >
                    {copiedPair ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                    <span>{copiedPair ? 'FGCHILD31 Token Copied' : 'Copy FGCHILD31 Token'}</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleCancelActivePairingSession()}
                    className="px-3.5 py-2 rounded-lg bg-slate-800 hover:bg-red-600/80 text-slate-300 hover:text-white text-xs font-semibold cursor-pointer"
                  >
                    Cancel Session
                  </button>
                  <button
                    type="button"
                    onClick={() => setShowChildPairModal(false)}
                    className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
                  >
                    Close
                  </button>
                </div>
              </>
            )}
          </div>
        </div>
      )}

      {/* MODAL 2: GUARDIAN-ONLY PARENT ANDROID APK LINK QR (FGPARENT2:) */}
      {showParentLinkModal && selectedChild && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5 max-h-[92vh] overflow-y-auto">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-base font-bold text-white">
                  Link Guardian Parent Android APK
                </h3>
                <p className="text-xs text-slate-400">
                  Guardian-Only Renewable Session · Family Sync Code:{' '}
                  <span className="font-mono text-white">{family.syncCode}</span>
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowParentLinkModal(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex flex-col items-center gap-4 bg-white p-5 rounded-xl">
              <QRCodeSVG value={parentLinkPayload} size={220} level="L" />
            </div>

            <div className="rounded-lg bg-red-950/30 border border-red-500/30 p-3.5 space-y-2 text-xs text-slate-300">
              <div className="flex items-center gap-2 text-red-300 font-semibold">
                <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
                <span>Guardian Phone Only — Never Scan on Child Device</span>
              </div>
              <p className="text-slate-300/90 leading-relaxed">
                This <span className="font-mono text-white">FGPARENT2:</span> QR transfers a renewable Guardian Firebase refresh token into AndroidKeyStore on <strong>FamilyGuard Parent v2.1</strong> so your Parent phone can publish signed policies, issue child pairing QRs, and revoke devices over cellular. FamilyGuard Child v2.1 explicitly rejects Guardian tokens.
              </p>
            </div>

            <div className="flex items-center justify-between gap-3">
              <button
                type="button"
                onClick={() => void handleCopyToken(parentLinkPayload)}
                className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
              >
                {copiedPair ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copiedPair ? 'FGPARENT2 Token Copied' : 'Copy FGPARENT2 Token'}</span>
              </button>
              <button
                type="button"
                onClick={() => setShowParentLinkModal(false)}
                className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold cursor-pointer"
              >
                Done
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
