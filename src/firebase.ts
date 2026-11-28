import { initializeApp } from 'firebase/app';
import {
  createUserWithEmailAndPassword,
  getAuth,
  GoogleAuthProvider,
  sendEmailVerification,
  sendPasswordResetEmail,
  signInWithEmailAndPassword,
} from 'firebase/auth';
import { doc, getDocFromServer, getFirestore } from 'firebase/firestore';
import firebaseConfig from '../firebase-applet-config.json';

export {
  createUserWithEmailAndPassword,
  sendEmailVerification,
  sendPasswordResetEmail,
  signInWithEmailAndPassword,
};

const app = initializeApp(firebaseConfig);

export const db = getFirestore(app, firebaseConfig.firestoreDatabaseId);
export const auth = getAuth(app);
export const googleProvider = new GoogleAuthProvider();
googleProvider.setCustomParameters({ prompt: 'select_account' });

export const FIREBASE_PROJECT_ID = firebaseConfig.projectId;
export const FIREBASE_DATABASE_ID = firebaseConfig.firestoreDatabaseId;
export const FIREBASE_API_KEY = firebaseConfig.apiKey;

export enum OperationType {
  CREATE = 'create',
  UPDATE = 'update',
  DELETE = 'delete',
  LIST = 'list',
  GET = 'get',
  WRITE = 'write',
}

export interface FirestoreErrorInfo {
  error: string;
  operationType: OperationType;
  path: string | null;
  authInfo: {
    userId?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    isAnonymous?: boolean | null;
    tenantId?: string | null;
    providerInfo?: {
      providerId?: string | null;
      email?: string | null;
    }[];
  };
}

export function handleFirestoreError(
  error: unknown,
  operationType: OperationType,
  path: string | null
): never {
  const errInfo: FirestoreErrorInfo = {
    error: error instanceof Error ? error.message : String(error),
    authInfo: {
      userId: auth.currentUser?.uid,
      email: auth.currentUser?.email,
      emailVerified: auth.currentUser?.emailVerified,
      isAnonymous: auth.currentUser?.isAnonymous,
      tenantId: auth.currentUser?.tenantId,
      providerInfo:
        auth.currentUser?.providerData?.map((provider) => ({
          providerId: provider.providerId,
          email: provider.email,
        })) || [],
    },
    operationType,
    path,
  };
  console.error('Firestore Error: ', JSON.stringify(errInfo));
  throw new Error(JSON.stringify(errInfo));
}

async function testConnection() {
  try {
    await getDocFromServer(doc(db, 'test', 'connection'));
  } catch (error) {
    if (error instanceof Error && error.message.includes('the client is offline')) {
      console.error('Please check your Firebase configuration.');
    }
  }
}

void testConnection();

export const PBKDF2_ITERATIONS = 120_000;

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input);
  const hashBuffer = await crypto.subtle.digest('SHA-256', data);
  return bytesToHex(new Uint8Array(hashBuffer));
}

export async function hmacSha256Hex(secretHex: string, data: string): Promise<string> {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey(
    'raw',
    enc.encode(secretHex),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const sig = await crypto.subtle.sign('HMAC', key, enc.encode(data));
  return bytesToHex(new Uint8Array(sig));
}

/**
 * Generates a 256-bit (64 lowercase hex char) family HMAC/LAN secret.
 */
export function generateHmacSecretHex(): string {
  const bytes = new Uint8Array(32);
  crypto.getRandomValues(bytes);
  return bytesToHex(bytes);
}

/**
 * Generates a cryptographically random 6-digit pairing code (100000..999999).
 */
export function generateSixDigitCode(): string {
  const arr = new Uint32Array(1);
  crypto.getRandomValues(arr);
  return String(100000 + (arr[0] % 900000));
}

/**
 * Generates a 256-bit (64 lowercase hex char) single-use pairing secret (Rev 1.2 FGCHILD30).
 */
export function generatePairingSecret256Hex(): string {
  const bytes = new Uint8Array(32);
  crypto.getRandomValues(bytes);
  return bytesToHex(bytes);
}

/**
 * Rev 1.2 proof-of-secret hash for FGCHILD30 single-use pairing sessions.
 * Byte-for-byte identical to Android OfflineCryptoHelper.computeV30PairingClaimHash().
 */
export async function computeV30PairingClaimHash(
  sessionId: string,
  secret256Hex: string
): Promise<string> {
  return sha256Hex(`FG30_PAIR:${sessionId.trim()}:${secret256Hex.trim().toLowerCase()}`);
}

/**
 * Legacy v2.1 proof-of-secret hash for FGCHILD21 pairing sessions.
 */
export async function computePairingClaimHash(
  sessionId: string,
  sixDigitCode: string
): Promise<string> {
  return sha256Hex(`FG21_PAIR:${sessionId.trim()}:${sixDigitCode.trim()}`);
}

/**
 * Phase 7: Proof-of-secret hash for single-use secondary guardian invitations (FGGUARD1).
 * Byte-for-byte identical to Android GuardianInvitePayload.computeGuardianInviteClaimHash().
 */
export async function computeGuardianInviteClaimHash(
  inviteId: string,
  secretHex: string
): Promise<string> {
  return sha256Hex(`FG31_GINV:${inviteId.trim()}:${secretHex.trim().toLowerCase()}`);
}

/**
 * Salted PBKDF2-HMAC-SHA256 Guardian PIN verifier interoperable with Android OfflineCryptoHelper.
 * Format: pbkdf2_sha256$120000$<32-hex-salt>$<64-hex-derived-key>
 */
export async function hashGuardianPin(pin: string): Promise<string> {
  const clean = pin.trim();
  if (!clean) return '';
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  const baseKey = await crypto.subtle.importKey(
    'raw',
    new TextEncoder().encode(clean),
    'PBKDF2',
    false,
    ['deriveBits']
  );
  const derivedBits = await crypto.subtle.deriveBits(
    {
      name: 'PBKDF2',
      hash: 'SHA-256',
      salt,
      iterations: PBKDF2_ITERATIONS,
    },
    baseKey,
    256
  );
  return `pbkdf2_sha256$${PBKDF2_ITERATIONS}$${bytesToHex(salt)}$${bytesToHex(
    new Uint8Array(derivedBits)
  )}`;
}

export interface CanonicalScheduleWindow {
  id: string;
  label: string;
  days: number[];
  startTime: string;
  endTime: string;
  mode: 'BLOCK_ALL' | 'BLOCK_GAMES_SOCIAL' | 'ALLOW_EDUCATION_ONLY';
  enabled: boolean;
}

export interface CanonicalPolicyInput {
  version: number;
  familyId: string;
  childId: string;
  dailyTotalLimitMinutes: number;
  instantLockActive: boolean;
  bedtimeEnabled: boolean;
  bedtimeWeekdayStart: string;
  bedtimeWeekdayEnd: string;
  bedtimeWeekendStart: string;
  bedtimeWeekendEnd: string;
  categoryLimits: {
    GAMES: number;
    SOCIAL: number;
    ENTERTAINMENT: number;
    EDUCATION: number;
  };
  appRules: Array<{
    packageName: string;
    category: string;
    dailyLimitMinutes: number | null;
    blocked: boolean;
  }>;
  scheduleWindows?: CanonicalScheduleWindow[];
  blockedDomains: string[];
  allowedDomains: string[];
  vpnFilterEnabled: boolean;
}

/**
 * Deterministic canonical policy string matching Kotlin OfflinePolicySnapshot.canonicalPayloadForSigning().
 */
export function canonicalPolicyPayload(input: CanonicalPolicyInput): string {
  const cats = input.categoryLimits || {
    EDUCATION: 0,
    ENTERTAINMENT: 0,
    GAMES: 0,
    SOCIAL: 0,
  };
  const sortedCats = (['EDUCATION', 'ENTERTAINMENT', 'GAMES', 'SOCIAL'] as const)
    .map((k) => `${k}=${cats[k] ?? 0}`)
    .join(',');
  const sortedRules = [...(input.appRules || [])]
    .sort((a, b) => a.packageName.localeCompare(b.packageName))
    .map(
      (r) =>
        `${r.packageName}:${Boolean(r.blocked)}:${
          r.dailyLimitMinutes === null || r.dailyLimitMinutes === undefined
            ? -1
            : r.dailyLimitMinutes
        }:${r.category}`
    )
    .join(';');
  const sortedBlocked = [...(input.blockedDomains || [])]
    .map((d) => d.toLowerCase().trim())
    .sort()
    .join(',');
  const sortedAllowed = [...(input.allowedDomains || [])]
    .map((d) => d.toLowerCase().trim())
    .sort()
    .join(',');

  const parts = [
    `v=${input.version}`,
    `fid=${input.familyId}`,
    `cid=${input.childId}`,
    `daily=${input.dailyTotalLimitMinutes}`,
    `lock=${Boolean(input.instantLockActive)}`,
    `bed=${Boolean(input.bedtimeEnabled)}|${input.bedtimeWeekdayStart}-${input.bedtimeWeekdayEnd}|${input.bedtimeWeekendStart}-${input.bedtimeWeekendEnd}`,
    `cats=${sortedCats}`,
    `rules=${sortedRules}`,
    `blk=${sortedBlocked}`,
    `allow=${sortedAllowed}`,
    `vpn=${Boolean(input.vpnFilterEnabled)}`,
  ];

  const windows = input.scheduleWindows || [];
  if (windows.length > 0) {
    const sortedWindows = [...windows]
      .sort((a, b) => a.id.localeCompare(b.id))
      .map((w) => {
        const sortedDays = [...(w.days || [])].sort((a, b) => a - b).join(',');
        return `${w.id}:${Boolean(w.enabled)}:${sortedDays}:${w.startTime}-${w.endTime}:${w.mode}`;
      })
      .join(';');
    parts.push(`sched=${sortedWindows}`);
  }

  return parts.join('|');
}

export async function signPolicySnapshot(
  input: CanonicalPolicyInput,
  hmacSecretHex: string
): Promise<{ policyChecksum: string; policySignature: string }> {
  const canonical = canonicalPolicyPayload(input);
  const policyChecksum = await sha256Hex(canonical);
  const policySignature = hmacSecretHex
    ? await hmacSha256Hex(hmacSecretHex, canonical)
    : '';
  return { policyChecksum, policySignature };
}

export function sanitizeFirestoreId(raw: string): string {
  const cleaned = raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 64);
  return cleaned || `id_${Date.now()}`;
}

export function generateSyncCode(): string {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  for (let i = 0; i < bytes.length; i++) {
    out += chars[bytes[i] % chars.length];
  }
  return out;
}

export const SCHEMA_VERSION_V31 = 31;
export const PRIVACY_NOTICE_VERSION_V31 = 'v3.1-dpdp-2026-11';
export const DIAGNOSTIC_CONSENT_VERSION_V31 = 'v3.1-diag-optin-90d';

export type AndroidPermissionState =
  | 'NOT_REQUESTED'
  | 'REQUIRED'
  | 'GRANTED'
  | 'REVOKED'
  | 'NOT_APPLICABLE'
  | 'UNKNOWN';

export interface DevicePermissionMatrix {
  usageAccess: AndroidPermissionState;
  overlay: AndroidPermissionState;
  vpn: AndroidPermissionState;
  batteryOptimization: AndroidPermissionState;
  accessibility: AndroidPermissionState;
  deviceAdmin: AndroidPermissionState;
}

/**
 * Normalizes a human-typed pilot invite code (uppercase, stripped whitespace/hyphens).
 */
export function normalizePilotInviteCode(raw: string): string {
  return raw.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
}

/**
 * Computes the SHA-256 proof hash for a pilot invitation code (never stored in plaintext).
 * Byte-for-byte identical to Android PilotInvitationClaimHelper.computeInviteHash().
 */
export async function computePilotInviteHash(rawCode: string): Promise<string> {
  const normalized = normalizePilotInviteCode(rawCode);
  return sha256Hex(`FG31_PILOT_INVITE:${normalized}`);
}

/**
 * Derives a deterministic Firestore document ID for O(1) pilot invitation lookup without collection listing.
 * Byte-for-byte identical to Android PilotInvitationClaimHelper.deriveInvitationDocId().
 */
export async function derivePilotInviteDocId(rawCode: string): Promise<string> {
  const hash = await computePilotInviteHash(rawCode);
  return `inv_${hash.slice(0, 24)}`;
}

export const VALID_AGE_BANDS = ['UNDER_9', '9_TO_12', '13_TO_15', '16_PLUS'] as const;
export type ValidAgeBand = (typeof VALID_AGE_BANDS)[number];

export function isValidAgeBand(raw: string): raw is ValidAgeBand {
  return (VALID_AGE_BANDS as readonly string[]).includes(raw);
}

/**
 * Deterministic retry-safe familyId derived strictly from ownerUid.
 * Byte-for-byte identical to Android FamilyGovernanceConstants.deterministicFamilyIdForOwner().
 */
export async function deriveDeterministicFamilyId(ownerUid: string): Promise<string> {
  const hash = await sha256Hex(`FG31_FAM:${ownerUid.trim()}`);
  return `fam_${hash.slice(0, 20)}`;
}

/**
 * Phase 3: Hard 100-family pilot boundary (100 total cumulative claimed slots, non-reusable).
 * Invitation slot documents are seeded strictly out-of-band via Firebase Console runbook;
 * client SDK create/delete are permanently denied in firestore.rules (allow create: if false; allow delete: if false).
 */
export const PILOT_MAX_CUMULATIVE_SLOTS = 100;

export interface SanitizedDiagnosticPayload {
  appVersion: string;
  buildNumber: string;
  osVersion: string;
  deviceModelCoarse: string;
  syncState: string;
  connectivityState: string;
  policyVersionNumber: number;
  errorCode: string;
  scrubbedStackTrace: string;
  capturedAtIso: string;
}

export type PlatformAdminRole = 'PLATFORM_OWNER' | 'SUPPORT_ADMIN';

export const ALLOWED_PLATFORM_ADMIN_ROLES: readonly PlatformAdminRole[] = [
  'PLATFORM_OWNER',
  'SUPPORT_ADMIN',
];

/**
 * Phase 9: Server-authoritative UID allowlist check (mirrors firestore.rules isPlatformAdminDoc).
 * Zero hardcoded email bypasses — strictly requires active === true and role in [PLATFORM_OWNER, SUPPORT_ADMIN].
 */
export function resolveVerifiedPlatformAdminRole(
  data: Record<string, unknown> | undefined | null
): PlatformAdminRole | null {
  if (!data || data.active !== true) return null;
  const role = data.role;
  if (role === 'PLATFORM_OWNER' || role === 'SUPPORT_ADMIN') {
    return role;
  }
  return null;
}

/**
 * Automated sensitive-value scrubber for opt-in diagnostic reports (FR-12, Phase 9 parity with Android DiagnosticScrubber).
 * Strips emails, Bearer/JWT tokens, URLs, hex secrets, phone numbers, and credential key-value pairs before preview/upload.
 */
export function scrubSensitiveDiagnosticText(raw: string, maxLen = 1800): string {
  if (!raw) return '';
  return raw
    .replace(/Bearer\s+[A-Za-z0-9._\-+/=]+/gi, 'Bearer [REDACTED_TOKEN]')
    .replace(/\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b/g, '[REDACTED_JWT]')
    .replace(/\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g, '[REDACTED_EMAIL]')
    .replace(/https?:\/\/[^\s"'<>]+/gi, '[REDACTED_URL]')
    .replace(
      /\b(password|passwd|pin|secret|token|apikey|api_key|refreshToken|idToken|hmac|privateKey|pairingSecret)\s*[:=]\s*[^\s,;'"\}]+/gi,
      '$1=[REDACTED]'
    )
    .replace(/\b[a-f0-9]{32,128}\b/gi, '[REDACTED_SECRET]')
    .replace(/\b(?:\+?\d{1,3}[\s-]?)?(?:\d{10}|\d{3}[\s-]\d{3}[\s-]\d{4})\b/g, '[REDACTED_PHONE]')
    .trim()
    .slice(0, maxLen);
}

export function buildSanitizedDiagnosticPayload(
  input: Partial<SanitizedDiagnosticPayload>
): SanitizedDiagnosticPayload {
  return {
    appVersion: String(input.appVersion || '3.1.0').slice(0, 40),
    buildNumber: String(input.buildNumber || '7').slice(0, 20),
    osVersion: scrubSensitiveDiagnosticText(String(input.osVersion || 'Web Browser'), 40) || 'Web Browser',
    deviceModelCoarse: scrubSensitiveDiagnosticText(String(input.deviceModelCoarse || 'Desktop Web'), 80),
    syncState: scrubSensitiveDiagnosticText(String(input.syncState || 'IN_SYNC'), 40),
    connectivityState: scrubSensitiveDiagnosticText(String(input.connectivityState || 'CLOUD_ONLINE'), 40),
    policyVersionNumber: Math.max(0, Math.min(1_000_000, Math.trunc(input.policyVersionNumber ?? 0))),
    errorCode: scrubSensitiveDiagnosticText(String(input.errorCode || 'NONE'), 80) || 'NONE',
    scrubbedStackTrace: scrubSensitiveDiagnosticText(String(input.scrubbedStackTrace || ''), 1800),
    capturedAtIso: String(input.capturedAtIso || new Date().toISOString()).slice(0, 30),
  };
}


