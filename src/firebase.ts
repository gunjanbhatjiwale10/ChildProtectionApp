import { initializeApp } from 'firebase/app';
import {
  createUserWithEmailAndPassword,
  getAuth,
  GoogleAuthProvider,
  sendEmailVerification,
  signInWithEmailAndPassword,
} from 'firebase/auth';
import { doc, getDocFromServer, getFirestore } from 'firebase/firestore';
import firebaseConfig from '../firebase-applet-config.json';

export {
  createUserWithEmailAndPassword,
  sendEmailVerification,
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
