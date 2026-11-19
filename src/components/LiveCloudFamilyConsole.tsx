import React, { useEffect, useMemo, useState } from 'react';
import {
  User,
  onAuthStateChanged,
  signInWithPopup,
  signOut,
} from 'firebase/auth';
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
} from 'firebase/firestore';
import { QRCodeSVG } from 'qrcode.react';
import {
  AlertTriangle,
  Battery,
  Check,
  CheckCircle2,
  Clock,
  Cloud,
  Copy,
  Gift,
  Globe,
  KeyRound,
  Lock,
  LogIn,
  LogOut,
  Moon,
  Plus,
  QrCode,
  Search,
  Shield,
  ShieldAlert,
  Sliders,
  Smartphone,
  Trash2,
  Unlock,
  Users,
  X,
} from 'lucide-react';
import {
  FIREBASE_DATABASE_ID,
  FIREBASE_PROJECT_ID,
  OperationType,
  auth,
  db,
  generateSyncCode,
  googleProvider,
  handleFirestoreError,
  hashGuardianPin,
  sanitizeFirestoreId,
} from '../firebase';

type AgeBand = 'UNDER_9' | '9_TO_12' | '13_TO_15' | '16_PLUS';
type ConsoleSection = 'overview' | 'rules' | 'requests' | 'devices' | 'audit';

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

interface FamilyDoc {
  id: string;
  ownerUid: string;
  familyName: string;
  guardianDisplayName: string;
  dpdpConsentAccepted: boolean;
  dpdpConsentVersion: string;
  guardianPinHash: string;
  syncCode: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface ChildProfileDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  displayName: string;
  ageBand: AgeBand;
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
  blockedDomains: string[];
  allowedDomains: string[];
  vpnFilterEnabled: boolean;
  activeBonusMinutes: number;
  activeBonusExpiresAtMs: number;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

interface ChildDeviceDoc {
  id: string;
  familyId: string;
  ownerUid: string;
  childId: string;
  deviceName: string;
  osVersion: string;
  agentVersion: string;
  syncTransport: 'CLOUD' | 'LAN' | 'HYBRID' | 'OFFLINE';
  status: 'ACTIVE' | 'DEGRADED' | 'REVOKED';
  batteryPercent: number;
  todayUsedMinutes: number;
  usageAccessGranted: boolean;
  overlayGranted: boolean;
  vpnRunning: boolean;
  batteryUnoptimized: boolean;
  appliedPolicyVersion: number;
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
  actorType: 'GUARDIAN' | 'CHILD_DEVICE' | 'SYSTEM';
  action: string;
  severity: 'INFO' | 'WARNING' | 'CRITICAL';
  target: string;
  details: string;
  createdAt?: Timestamp;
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
  const [requests, setRequests] = useState<ExtraTimeRequestDoc[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogDoc[]>([]);

  const [selectedChildId, setSelectedChildId] = useState<string | null>(null);
  const [activeSection, setActiveSection] = useState<ConsoleSection>('overview');

  // Onboarding wizard state
  const [dpdpAccepted, setDpdpAccepted] = useState(false);
  const [onboardFamilyName, setOnboardFamilyName] = useState('My Family');
  const [onboardPin, setOnboardPin] = useState('2468');
  const [onboardChildName, setOnboardChildName] = useState('Aarav');
  const [onboardAgeBand, setOnboardAgeBand] = useState<AgeBand>('9_TO_12');
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  // Add Child Modal
  const [showAddChild, setShowAddChild] = useState(false);
  const [newChildName, setNewChildName] = useState('');
  const [newChildAgeBand, setNewChildAgeBand] = useState<AgeBand>('9_TO_12');

  // Pair Android Phones (Hybrid Cloud QR) Modal
  const [showPairModal, setShowPairModal] = useState(false);
  const [cloudPairQrPayload, setCloudPairQrPayload] = useState<string>('');
  const [copiedPair, setCopiedPair] = useState(false);

  // Rules & Search state
  const [appSearch, setAppSearch] = useState('');
  const [newCustomPkg, setNewCustomPkg] = useState('');
  const [newCustomAppName, setNewCustomAppName] = useState('');
  const [newCustomCategory, setNewCustomCategory] =
    useState<AppRuleItem['category']>('GAMES');
  const [newBlockedDomain, setNewBlockedDomain] = useState('');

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
    const unsub = onAuthStateChanged(auth, (nextUser) => {
      setUser(nextUser);
      setAuthReady(true);
      if (!nextUser) {
        setFamily(null);
        setFamilyLoaded(false);
        setChildren([]);
        setDevices([]);
        setRequests([]);
        setAuditLogs([]);
      }
    });
    return () => unsub();
  }, []);

  // Listen to guardian's family document
  useEffect(() => {
    if (!authReady || !user) return;
    const familiesPath = 'families';
    const q = query(collection(db, familiesPath), where('ownerUid', '==', user.uid));
    const unsub = onSnapshot(
      q,
      (snap) => {
        if (!snap.empty) {
          const docSnap = snap.docs[0];
          setFamily({ id: docSnap.id, ...(docSnap.data() as Omit<FamilyDoc, 'id'>) });
        } else {
          setFamily(null);
        }
        setFamilyLoaded(true);
      },
      (err) => handleFirestoreError(err, OperationType.LIST, familiesPath)
    );
    return () => unsub();
  }, [authReady, user]);

  // Listen to subcollections once family exists
  useEffect(() => {
    if (!authReady || !user || !family) return;
    const fid = family.id;

    const childrenPath = `families/${fid}/children`;
    const unsubChildren = onSnapshot(
      query(
        collection(db, childrenPath),
        where('ownerUid', '==', user.uid),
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
        where('ownerUid', '==', user.uid),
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

    const requestsPath = `families/${fid}/requests`;
    const unsubRequests = onSnapshot(
      query(
        collection(db, requestsPath),
        where('ownerUid', '==', user.uid),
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
        where('ownerUid', '==', user.uid),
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

    return () => {
      unsubChildren();
      unsubDevices();
      unsubRequests();
      unsubAudit();
    };
  }, [authReady, user, family]);

  const selectedChild = useMemo(
    () => children.find((c) => c.id === selectedChildId) || children[0] || null,
    [children, selectedChildId]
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

  const handleSignOut = async () => {
    await signOut(auth);
  };

  const handleCompleteOnboarding = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user) return;
    if (!dpdpAccepted) {
      setAuthError('Please accept the DPDP Act 2023 parental notice to continue.');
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
      const fid = sanitizeFirestoreId(`fam_${user.uid.slice(0, 14)}`);
      const childId = sanitizeFirestoreId(`child_${Date.now()}`);
      const pinHash = await hashGuardianPin(cleanPin);
      const syncCode = generateSyncCode();
      const preset = AGE_BAND_PRESETS[onboardAgeBand];

      const familyPath = `families/${fid}`;
      try {
        await setDoc(doc(db, 'families', fid), {
          ownerUid: user.uid,
          familyName: (onboardFamilyName.trim() || 'My Family').slice(0, 80),
          guardianDisplayName: (user.displayName || 'Primary Guardian').slice(0, 80),
          dpdpConsentAccepted: true,
          dpdpConsentVersion: 'DPDP-IN-2023-v2',
          guardianPinHash: pinHash,
          syncCode,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      } catch (err) {
        handleFirestoreError(err, OperationType.CREATE, familyPath);
      }

      const childPath = `families/${fid}/children/${childId}`;
      try {
        await setDoc(doc(db, 'families', fid, 'children', childId), {
          familyId: fid,
          ownerUid: user.uid,
          displayName: (onboardChildName.trim() || 'Aarav').slice(0, 60),
          ageBand: onboardAgeBand,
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
          blockedDomains: ['tiktok.com', 'omegle.com'],
          allowedDomains: ['wikipedia.org', 'khanacademy.org', 'duolingo.com'],
          vpnFilterEnabled: true,
          activeBonusMinutes: 0,
          activeBonusExpiresAtMs: 0,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      } catch (err) {
        handleFirestoreError(err, OperationType.CREATE, childPath);
      }

      await appendAudit(
        fid,
        user.uid,
        'FAMILY_ONBOARDED',
        'INFO',
        onboardChildName.trim() || 'Aarav',
        `DPDP Act 2023 consent accepted, Guardian PIN configured, and initial child profile created (${onboardAgeBand}).`
      );
      showToast('Family workspace created and synced to Firestore.');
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

    try {
      await setDoc(doc(db, 'families', family.id, 'children', childId), {
        familyId: family.id,
        ownerUid: user.uid,
        displayName: newChildName.trim().slice(0, 60),
        ageBand: newChildAgeBand,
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
        blockedDomains: ['tiktok.com', 'omegle.com'],
        allowedDomains: ['wikipedia.org', 'khanacademy.org', 'duolingo.com'],
        vpnFilterEnabled: true,
        activeBonusMinutes: 0,
        activeBonusExpiresAtMs: 0,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'CHILD_PROFILE_CREATED',
        'INFO',
        newChildName.trim(),
        `Created child profile with age band ${newChildAgeBand} and daily limit ${preset.dailyLimit}m.`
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

  const handleDeleteChild = async (child: ChildProfileDoc) => {
    if (!user || !family || children.length <= 1) return;
    const path = `families/${family.id}/children/${child.id}`;
    setBusyAction(`del_${child.id}`);
    try {
      await deleteDoc(doc(db, 'families', family.id, 'children', child.id));
      await appendAudit(
        family.id,
        user.uid,
        'CHILD_PROFILE_REMOVED',
        'WARNING',
        child.displayName,
        `Removed child profile ${child.displayName} (${child.id}).`
      );
      showToast(`Removed child profile ${child.displayName}.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.DELETE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleToggleInstantLock = async () => {
    if (!user || !family || !selectedChild) return;
    const nextLocked = !selectedChild.instantLockActive;
    const path = `families/${family.id}/children/${selectedChild.id}`;
    setBusyAction('lock');
    try {
      await updateDoc(doc(db, 'families', family.id, 'children', selectedChild.id), {
        instantLockActive: nextLocked,
        instantLockReason: nextLocked ? 'Paused remotely by Guardian from Cloud Console' : '',
        policyVersion: selectedChild.policyVersion + 1,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        nextLocked ? 'INSTANT_LOCK_ENABLED' : 'INSTANT_LOCK_CLEARED',
        nextLocked ? 'WARNING' : 'INFO',
        selectedChild.displayName,
        nextLocked
          ? `Instant Lock activated (Policy v${selectedChild.policyVersion + 1}).`
          : `Instant Lock released (Policy v${selectedChild.policyVersion + 1}).`
      );
      showToast(
        nextLocked
          ? `${selectedChild.displayName}'s devices locked immediately.`
          : `${selectedChild.displayName}'s devices unlocked.`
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
    setBusyAction(`bonus_${minutes}`);
    try {
      await updateDoc(doc(db, 'families', family.id, 'children', selectedChild.id), {
        activeBonusMinutes: minutes,
        activeBonusExpiresAtMs: expiresAtMs,
        policyVersion: selectedChild.policyVersion + 1,
        updatedAt: serverTimestamp(),
      });

      const reqId = sanitizeFirestoreId(`grant_${Date.now()}`);
      await setDoc(doc(db, 'families', family.id, 'requests', reqId), {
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

      await appendAudit(
        family.id,
        user.uid,
        'DIRECT_BONUS_GRANTED',
        'INFO',
        selectedChild.displayName,
        `Granted +${minutes}m spontaneous bonus time (Policy v${selectedChild.policyVersion + 1}).`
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
    const nextVersion = selectedChild.policyVersion + 1;
    try {
      await updateDoc(doc(db, 'families', family.id, 'children', selectedChild.id), {
        ...patch,
        policyVersion: nextVersion,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        auditAction,
        'INFO',
        selectedChild.displayName,
        `${auditDetail} (Policy v${nextVersion}).`
      );
      showToast(`Policy v${nextVersion} pushed to Cloud Sync.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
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
    const reqPath = `families/${family.id}/requests/${req.id}`;
    setBusyAction(`req_${req.id}`);
    try {
      await updateDoc(doc(db, 'families', family.id, 'requests', req.id), {
        status: decision,
        updatedAt: serverTimestamp(),
      });

      if (decision === 'APPROVED') {
        const targetChild = children.find((c) => c.id === req.childId);
        if (targetChild) {
          await updateDoc(doc(db, 'families', family.id, 'children', targetChild.id), {
            activeBonusMinutes: req.requestedMinutes,
            activeBonusExpiresAtMs: Date.now() + req.requestedMinutes * 60_000,
            policyVersion: targetChild.policyVersion + 1,
            updatedAt: serverTimestamp(),
          });
        }
      }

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
      await updateDoc(doc(db, 'families', family.id, 'devices', dev.id), {
        status: 'REVOKED',
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'DEVICE_REVOKED',
        'CRITICAL',
        dev.deviceName,
        `Remotely unpaired and revoked device ${dev.deviceName} (${dev.id}).`
      );
      showToast(`Device ${dev.deviceName} revoked.`);
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleReassignDevice = async (dev: ChildDeviceDoc, nextChildId: string) => {
    if (!user || !family) return;
    const path = `families/${family.id}/devices/${dev.id}`;
    try {
      await updateDoc(doc(db, 'families', family.id, 'devices', dev.id), {
        childId: nextChildId,
        updatedAt: serverTimestamp(),
      });
      const childName = children.find((c) => c.id === nextChildId)?.displayName || nextChildId;
      await appendAudit(
        family.id,
        user.uid,
        'DEVICE_REASSIGNED',
        'INFO',
        dev.deviceName,
        `Assigned ${dev.deviceName} to child profile ${childName}.`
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
    const path = `families/${family.id}`;
    try {
      const hash = await hashGuardianPin(clean);
      await updateDoc(doc(db, 'families', family.id), {
        guardianPinHash: hash,
        updatedAt: serverTimestamp(),
      });
      await appendAudit(
        family.id,
        user.uid,
        'GUARDIAN_PIN_UPDATED',
        'WARNING',
        family.familyName,
        'Updated salted SHA-256 Guardian anti-tamper PIN for child devices.'
      );
      setNewGuardianPin('');
      showToast('Guardian anti-tamper PIN updated and synced.');
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, path);
    } finally {
      setBusyAction(null);
    }
  };

  const handleOpenPairModal = async () => {
    if (!user || !family || !selectedChild) return;
    setBusyAction('pair_qr');
    try {
      const idToken = await user.getIdToken(true);
      const payloadObj = {
        v: 2,
        pid: FIREBASE_PROJECT_ID,
        db: FIREBASE_DATABASE_ID,
        fid: family.id,
        fn: family.familyName,
        uid: user.uid,
        cid: selectedChild.id,
        cn: selectedChild.displayName,
        code: family.syncCode,
        pinHash: family.guardianPinHash,
        tok: idToken,
      };
      setCloudPairQrPayload(`FGCLOUD2:${JSON.stringify(payloadObj)}`);
      setShowPairModal(true);
    } catch {
      showToast('Unable to generate Cloud Sync token. Please re-sign in.');
    } finally {
      setBusyAction(null);
    }
  };

  const handleCopyPairToken = async () => {
    try {
      await navigator.clipboard.writeText(cloudPairQrPayload);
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
                FamilyGuard Live Cloud Console
              </h2>
              <p className="text-sm text-slate-300 leading-relaxed">
                Sign in with your Google Guardian account to manage multiple children, edit weekday and weekend bedtime curfews, set category quotas, approve extra-time requests, and sync live with your v2.0 Android Parent and Child phones over Cloud HTTPS or Offline LAN.
              </p>
            </div>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-4 border-t border-slate-800 pt-5 text-xs">
            <div className="space-y-1">
              <div className="font-semibold text-white">Zero-Trust Family Isolation</div>
              <p className="text-slate-400">
                Every family workspace is scoped strictly to your verified Guardian UID in Cloud Firestore.
              </p>
            </div>
            <div className="space-y-1">
              <div className="font-semibold text-white">Hybrid Cloud + LAN Sync</div>
              <p className="text-slate-400">
                Manage devices over cellular anywhere, with automatic Wi-Fi LAN &amp; QR fallback offline.
              </p>
            </div>
            <div className="space-y-1">
              <div className="font-semibold text-white">DPDP Act 2023 Ready</div>
              <p className="text-slate-400">
                Age-band profiles, explicit parental consent records, and append-only tamper audit logs.
              </p>
            </div>
          </div>

          {authError && (
            <div className="rounded-lg bg-red-500/10 border border-red-500/30 px-4 py-3 text-xs text-red-300">
              {authError}
            </div>
          )}

          <div className="flex flex-wrap items-center gap-3 pt-2">
            <button
              type="button"
              onClick={handleGoogleSignIn}
              disabled={busyAction === 'signin'}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white text-sm font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0"
            >
              <LogIn className="w-4 h-4" />
              <span>{busyAction === 'signin' ? 'Signing in...' : 'Sign in with Google'}</span>
            </button>
          </div>
        </section>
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
          </div>
        </div>

        {/* At most 2 primary action buttons + Sign Out */}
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
            onClick={handleOpenPairModal}
            disabled={!selectedChild || busyAction === 'pair_qr'}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0"
          >
            <QrCode className="w-3.5 h-3.5" />
            <span>Pair Android APKs</span>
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
          { id: 'overview', label: 'Overview & Bonus', icon: Shield },
          { id: 'rules', label: 'Rules, Bedtime & Apps', icon: Sliders },
          {
            id: 'requests',
            label: `Requests${pendingRequestCount > 0 ? ` (${pendingRequestCount})` : ''}`,
            icon: Clock,
          },
          { id: 'devices', label: `Devices (${devices.length})`, icon: Smartphone },
          { id: 'audit', label: `Audit & PIN (${auditLogs.length})`, icon: ShieldAlert },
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
          <div className="grid grid-cols-1 md:grid-cols-4 gap-4">
            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Enforcement State</div>
              <div
                className={`text-lg font-bold ${
                  selectedChild.instantLockActive ? 'text-red-400' : 'text-emerald-400'
                }`}
              >
                {selectedChild.instantLockActive ? 'Instant Lock Active' : 'Protected & Active'}
              </div>
              <div className="text-xs font-mono tabular-nums text-slate-400">
                Policy v{selectedChild.policyVersion}
              </div>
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
                {selectedChild.activeBonusExpiresAtMs > Date.now()
                  ? `+${selectedChild.activeBonusMinutes} min`
                  : 'None active'}
              </div>
              <div className="text-xs text-slate-400">
                Monotonic timer enforced on device
              </div>
            </div>

            <div className="rounded-xl bg-slate-900 border border-slate-800 p-5 space-y-1">
              <div className="text-xs text-slate-400">Linked Child Devices</div>
              <div className="text-lg font-bold font-mono tabular-nums text-white">
                {selectedChildDevices.length} active
              </div>
              <div className="text-xs text-slate-400">
                {selectedChildDevices.length > 0
                  ? `${selectedChildDevices[0].deviceName} (${selectedChildDevices[0].batteryPercent}%)`
                  : 'Pair a Child APK to see telemetry'}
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
              {children.length > 1 && (
                <button
                  type="button"
                  onClick={() => handleDeleteChild(selectedChild)}
                  className="inline-flex items-center gap-1 text-xs text-red-400 hover:text-red-300 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>Remove Profile</span>
                </button>
              )}
            </div>

            {selectedChildDevices.length === 0 ? (
              <div className="py-6 text-center space-y-3 border-t border-slate-800">
                <p className="text-xs text-slate-400">
                  No Android child device has synced to {selectedChild.displayName} yet. Click &quot;Pair Android APKs&quot; above to scan the Hybrid Cloud QR from the v2.0 Child or Parent APK.
                </p>
                <button
                  type="button"
                  onClick={handleOpenPairModal}
                  className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
                >
                  <QrCode className="w-3.5 h-3.5" />
                  <span>Open Pairing QR</span>
                </button>
              </div>
            ) : (
              <div className="divide-y divide-slate-800 border-t border-slate-800">
                {selectedChildDevices.map((dev) => (
                  <div
                    key={dev.id}
                    className="py-3.5 flex flex-wrap items-center justify-between gap-4 text-xs"
                  >
                    <div className="space-y-0.5">
                      <div className="font-semibold text-white flex items-center gap-2">
                        <span>{dev.deviceName}</span>
                        <span className="font-mono text-[11px] text-slate-400">
                          {dev.osVersion} · {dev.agentVersion}
                        </span>
                      </div>
                      <div className="text-slate-400 font-mono tabular-nums">
                        Used today: {dev.todayUsedMinutes}m · Policy v{dev.appliedPolicyVersion} · Last seen {formatTimestamp(dev.lastSeenAt)}
                      </div>
                    </div>
                    <div className="flex flex-wrap items-center gap-3 font-mono tabular-nums">
                      <span className="inline-flex items-center gap-1 text-slate-300">
                        <Battery className="w-3.5 h-3.5 text-emerald-400" />
                        {dev.batteryPercent}%
                      </span>
                      <span
                        className={
                          dev.usageAccessGranted ? 'text-emerald-400' : 'text-amber-400'
                        }
                      >
                        Usage: {dev.usageAccessGranted ? 'OK' : 'Missing'}
                      </span>
                      <span
                        className={dev.vpnRunning ? 'text-emerald-400' : 'text-amber-400'}
                      >
                        VPN: {dev.vpnRunning ? 'ON' : 'OFF'}
                      </span>
                      <span
                        className={
                          dev.batteryUnoptimized ? 'text-emerald-400' : 'text-amber-400'
                        }
                      >
                        Battery Opt: {dev.batteryUnoptimized ? 'Exempt' : 'Restricted'}
                      </span>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>
        </div>
      )}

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
        </div>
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
              {requests.map((req) => (
                <div
                  key={req.id}
                  className="py-3.5 flex flex-wrap items-center justify-between gap-4 text-xs"
                >
                  <div className="space-y-1">
                    <div className="flex items-center gap-2">
                      <span className="font-semibold text-white">{req.childName}</span>
                      <span className="font-mono tabular-nums text-indigo-300">
                        +{req.requestedMinutes}m
                      </span>
                      <span className="text-slate-300">for {req.appName}</span>
                      <span
                        className={`font-mono text-[10px] font-bold ${
                          req.status === 'PENDING'
                            ? 'text-amber-400'
                            : req.status === 'DENIED'
                            ? 'text-red-400'
                            : 'text-emerald-400'
                        }`}
                      >
                        {req.status}
                      </span>
                    </div>
                    <div className="text-slate-400">
                      {req.reason || 'No reason provided'} · {formatTimestamp(req.createdAt)}
                    </div>
                  </div>

                  {req.status === 'PENDING' && (
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        disabled={busyAction === `req_${req.id}`}
                        onClick={() => handleResolveRequest(req, 'APPROVED')}
                        className="px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white font-semibold cursor-pointer"
                      >
                        Approve
                      </button>
                      <button
                        type="button"
                        disabled={busyAction === `req_${req.id}`}
                        onClick={() => handleResolveRequest(req, 'DENIED')}
                        className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-red-600 text-slate-200 hover:text-white font-semibold cursor-pointer"
                      >
                        Deny
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* SECTION: MULTI-DEVICE MANAGEMENT */}
      {activeSection === 'devices' && (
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
              onClick={handleOpenPairModal}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
            >
              <QrCode className="w-3.5 h-3.5" />
              <span>Pair New Device</span>
            </button>
          </div>

          {devices.length === 0 ? (
            <div className="py-8 text-center text-xs text-slate-400 border-t border-slate-800">
              No devices enrolled yet. Open FamilyGuard Child v2.0 on your Android phone and scan the Hybrid Cloud Pairing QR.
            </div>
          ) : (
            <div className="divide-y divide-slate-800 border-t border-slate-800">
              {devices.map((dev) => (
                <div
                  key={dev.id}
                  className="py-4 flex flex-wrap items-center justify-between gap-4 text-xs"
                >
                  <div className="space-y-1">
                    <div className="flex items-center gap-2 font-semibold text-white">
                      <span>{dev.deviceName}</span>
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
                      <span className="font-mono text-[10px] text-slate-400">
                        {dev.syncTransport}
                      </span>
                    </div>
                    <div className="font-mono tabular-nums text-slate-400">
                      {dev.osVersion} · {dev.agentVersion} · Battery {dev.batteryPercent}% · {dev.installedApps?.length || 0} installed apps synced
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
                        onClick={() => handleRevokeDevice(dev)}
                        className="px-3 py-1.5 rounded-lg bg-red-600/20 hover:bg-red-600 text-red-300 hover:text-white border border-red-500/30 font-semibold cursor-pointer"
                      >
                        Revoke / Unpair
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* SECTION: IMMUTABLE AUDIT LOG & GUARDIAN PIN */}
      {activeSection === 'audit' && (
        <div className="space-y-6">
          {/* Guardian Anti-Tamper PIN Update */}
          <form
            onSubmit={handleUpdateGuardianPin}
            className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col sm:flex-row sm:items-end justify-between gap-4"
          >
            <div className="space-y-1 max-w-xl">
              <div className="flex items-center gap-2 text-sm font-bold text-white">
                <KeyRound className="w-4 h-4 text-indigo-400" />
                <span>Child Anti-Tamper Guardian PIN</span>
              </div>
              <p className="text-xs text-slate-400">
                Synced as a salted SHA-256 hash to Child devices. Required on the child&apos;s phone before unpairing, stopping the monitor service, or pausing VPN DNS filtering.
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

      {/* MODAL: HYBRID CLOUD PAIRING QR FOR ANDROID APKS */}
      {showPairModal && selectedChild && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-base font-bold text-white">
                  Link Android v2.0 APKs to Cloud Sync
                </h3>
                <p className="text-xs text-slate-400">
                  Target Child: {selectedChild.displayName} · Family Sync Code:{' '}
                  <span className="font-mono text-white">{family.syncCode}</span>
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowPairModal(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex flex-col items-center gap-4 bg-white p-5 rounded-xl">
              <QRCodeSVG value={cloudPairQrPayload} size={220} level="L" />
            </div>

            <div className="rounded-lg bg-slate-950 border border-slate-800 p-3.5 space-y-2 text-xs text-slate-300">
              <div className="flex items-center gap-2 text-amber-300 font-semibold">
                <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
                <span>How to Link Your Two Phones</span>
              </div>
              <p className="text-slate-400 leading-relaxed">
                1. Scan this QR (or paste the Cloud Link Token) in <strong>FamilyGuard Parent v2.0</strong> (Settings &rarr; Cloud Sync) or <strong>FamilyGuard Child v2.0</strong> (Link &rarr; Cloud Link) to enable remote HTTPS Firestore sync across any network.
              </p>
              <p className="text-slate-400 leading-relaxed">
                2. When offline or on the same Wi-Fi hotspot, both Android phones automatically continue syncing directly over LAN port 8765 and signed QR snapshots.
              </p>
            </div>

            <div className="flex items-center justify-between gap-3">
              <button
                type="button"
                onClick={handleCopyPairToken}
                className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
              >
                {copiedPair ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copiedPair ? 'Cloud Link Token Copied' : 'Copy Cloud Link Token'}</span>
              </button>
              <button
                type="button"
                onClick={() => setShowPairModal(false)}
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
