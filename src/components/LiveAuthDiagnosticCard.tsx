/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Live 5-Point Firebase Auth & Cloud Sync Diagnostic Panel.
 */
import React, { useState } from 'react';
import { sendEmailVerification } from 'firebase/auth';
import {
  Timestamp,
  collection,
  doc,
  getDoc,
  getDocs,
  limit,
  query,
} from 'firebase/firestore';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  MailCheck,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
import {
  FIREBASE_API_KEY,
  FIREBASE_PROJECT_ID,
  auth,
  db,
} from '../firebase';

export interface DiagnosticProbeItem {
  id: string;
  label: string;
  status: 'PASS' | 'WARN' | 'FAIL';
  detail: string;
  fixHint?: string;
}

interface LiveAuthDiagnosticCardProps {
  familyId?: string | null;
  familyName?: string | null;
  selectedChildId?: string | null;
  compact?: boolean;
}

export const LiveAuthDiagnosticCard: React.FC<LiveAuthDiagnosticCardProps> = ({
  familyId,
  familyName,
  selectedChildId,
  compact = false,
}) => {
  const [running, setRunning] = useState(false);
  const [sendingVerify, setSendingVerify] = useState(false);
  const [verifyNotice, setVerifyNotice] = useState<string | null>(null);
  const [lastRunAt, setLastRunAt] = useState<string | null>(null);
  const [results, setResults] = useState<DiagnosticProbeItem[]>([]);

  const handleSendVerificationEmail = async () => {
    const currentUser = auth.currentUser;
    if (!currentUser) return;
    setSendingVerify(true);
    setVerifyNotice(null);
    try {
      await sendEmailVerification(currentUser);
      setVerifyNotice(
        `Verification email sent to ${currentUser.email}. Open your inbox, click the link, then click Re-run Diagnostic.`
      );
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setVerifyNotice(`Unable to send verification email: ${msg}`);
    } finally {
      setSendingVerify(false);
    }
  };

  const runDiagnostics = async () => {
    setRunning(true);
    setVerifyNotice(null);
    const items: DiagnosticProbeItem[] = [];

    try {
      // 1. Guardian Auth & Email Verification Check
      const user = auth.currentUser;
      if (!user) {
        items.push({
          id: 'auth_verify',
          label: 'Guardian Sign-In & Email Verification',
          status: 'FAIL',
          detail: 'Not signed in on the Web Console.',
          fixHint: 'Sign in with your Guardian Google or Email/Password account.',
        });
      } else {
        try {
          await user.reload();
        } catch {
          // Proceed with cached user claims if reload temporarily unavailable
        }
        const refreshed = auth.currentUser || user;
        if (refreshed.emailVerified) {
          items.push({
            id: 'auth_verify',
            label: 'Guardian Sign-In & Email Verification',
            status: 'PASS',
            detail: `Verified Guardian (${refreshed.email || refreshed.uid})`,
          });
        } else {
          items.push({
            id: 'auth_verify',
            label: 'Guardian Sign-In & Email Verification',
            status: 'FAIL',
            detail: `Email (${refreshed.email}) is NOT verified yet. Firestore security rules block QR issuance and policy sync with HTTP 403 until emailVerified is true.`,
            fixHint: 'Click "Resend Verification Email" below, confirm the link in your inbox, then tap Sync Now on Android.',
          });
        }
      }

      // 2. Firebase Anonymous Sign-In Provider Probe (does NOT mutate local Firebase Auth session)
      try {
        const res = await fetch(
          `https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${encodeURIComponent(FIREBASE_API_KEY)}`,
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ returnSecureToken: true }),
          }
        );
        const body = await res.json().catch(() => ({}));
        if (res.ok && body?.idToken) {
          // Immediately delete the ephemeral probe account so it does not linger in Firebase Auth users
          fetch(
            `https://identitytoolkit.googleapis.com/v1/accounts:delete?key=${encodeURIComponent(FIREBASE_API_KEY)}`,
            {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ idToken: body.idToken }),
            }
          ).catch(() => {});
          items.push({
            id: 'anon_auth',
            label: 'Anonymous Sign-In Provider (Child QR Claiming)',
            status: 'PASS',
            detail: `Enabled on Firebase project ${FIREBASE_PROJECT_ID}. Child phones can claim 15-min FGCHILD31 QR sessions over the internet.`,
          });
        } else {
          const code = String(body?.error?.message || `HTTP_${res.status}`);
          const disabled =
            code.includes('OPERATION_NOT_ALLOWED') ||
            code.includes('ADMIN_ONLY_OPERATION');
          items.push({
            id: 'anon_auth',
            label: 'Anonymous Sign-In Provider (Child QR Claiming)',
            status: disabled ? 'FAIL' : 'WARN',
            detail: disabled
              ? `Anonymous Sign-In is DISABLED in Firebase Console (${code}). Child phones cannot complete Cloud QR pairing until enabled.`
              : `Anonymous Sign-In probe returned ${code}.`,
            fixHint: disabled
              ? `Open Firebase Console -> Authentication -> Sign-in method -> Enable "Anonymous" for project ${FIREBASE_PROJECT_ID}.`
              : 'Verify Firebase API key restrictions and internet connectivity.',
          });
        }
      } catch (err) {
        items.push({
          id: 'anon_auth',
          label: 'Anonymous Sign-In Provider (Child QR Claiming)',
          status: 'WARN',
          detail: `Could not reach Firebase Auth probe endpoint (${err instanceof Error ? err.message : String(err)}).`,
          fixHint: 'Check browser network access to identitytoolkit.googleapis.com.',
        });
      }

      // 3. Family Document & Guardian Membership Check
      if (familyId && auth.currentUser) {
        try {
          const famSnap = await getDoc(doc(db, 'families', familyId));
          const memSnap = await getDoc(
            doc(db, 'families', familyId, 'members', auth.currentUser.uid)
          ).catch(() => null);
          if (famSnap.exists()) {
            const famData = famSnap.data();
            const isOwner = famData.ownerUid === auth.currentUser.uid;
            const hasMem = Boolean(memSnap && memSnap.exists());
            items.push({
              id: 'family_integrity',
              label: 'Family & Guardian Membership',
              status: isOwner || hasMem ? 'PASS' : 'WARN',
              detail: `Family "${familyName || famData.familyName || familyId}" reachable · ownerUid ${
                isOwner ? 'matches' : 'external (admin/member)'
              } · member doc ${hasMem ? 'ACTIVE' : 'absent (owner doc fallback active)'}.`,
            });
          } else {
            items.push({
              id: 'family_integrity',
              label: 'Family & Guardian Membership',
              status: 'FAIL',
              detail: `Family document ${familyId} was not found in Firestore.`,
              fixHint: 'Complete Guardian onboarding to provision the family document.',
            });
          }
        } catch (err) {
          items.push({
            id: 'family_integrity',
            label: 'Family & Guardian Membership',
            status: 'FAIL',
            detail: `Firestore read blocked (${err instanceof Error ? err.message : String(err)}).`,
            fixHint: 'Verify email confirmation and ensure latest firestore.rules are deployed.',
          });
        }

        // 4. Child Profile & Legacy PIN Parity Check
        try {
          const childrenSnap = await getDocs(
            query(collection(db, 'families', familyId, 'children'), limit(10))
          );
          const children = childrenSnap.docs.map((d) => ({
            id: d.id,
            ...(d.data() as Record<string, unknown>),
          }));
          const legacyPinKids = children.filter((c) => Boolean(c.guardianPinHash));
          const activeTarget =
            children.find((c) => c.id === selectedChildId) || children[0];
          if (children.length === 0) {
            items.push({
              id: 'child_policy',
              label: 'Child Profile & Policy Parity',
              status: 'FAIL',
              detail: 'No child profiles exist in Cloud Firestore yet. FGCHILD31 QR generation requires an active child document.',
              fixHint: 'Add a child profile or tap Sync Now on the Parent phone.',
            });
          } else {
            const ver = Number(activeTarget?.policyVersion ?? 0);
            items.push({
              id: 'child_policy',
              label: 'Child Profile & Policy Parity',
              status: legacyPinKids.length > 0 ? 'WARN' : 'PASS',
              detail: `${children.length} child profile(s) in Cloud · Active child "${String(
                activeTarget?.displayName || activeTarget?.id
              )}" at Policy v${ver}${
                legacyPinKids.length > 0
                  ? ` · ${legacyPinKids.length} profile(s) still carry legacy v3.0 PIN field (auto-migrates on next Android Sync Now).`
                  : '.'
              }`,
              fixHint:
                legacyPinKids.length > 0
                  ? 'Tap Sync Now on Parent Android v3.1.1+ to migrate the legacy PIN field cleanly.'
                  : undefined,
            });
          }
        } catch (err) {
          items.push({
            id: 'child_policy',
            label: 'Child Profile & Policy Parity',
            status: 'FAIL',
            detail: `Could not list child profiles (${err instanceof Error ? err.message : String(err)}).`,
            fixHint: 'Confirm Guardian email verification and latest Firestore rules.',
          });
        }

        // 5. Active Child Devices & Two-Way Requests Channel Check
        try {
          const [devSnap, reqSnap] = await Promise.all([
            getDocs(query(collection(db, 'families', familyId, 'devices'), limit(15))),
            getDocs(query(collection(db, 'families', familyId, 'requests'), limit(15))),
          ]);
          const activeDevs = devSnap.docs
            .map((d) => ({ id: d.id, ...(d.data() as Record<string, unknown>) }))
            .filter((d) => d.status !== 'REVOKED');
          const nowMs = Date.now();
          const onlineDevs = activeDevs.filter((d) => {
            const ts = d.lastSeenAt as Timestamp | undefined;
            return ts && typeof ts.toMillis === 'function' && nowMs - ts.toMillis() <= 10 * 60_000;
          });
          const pendingReqs = reqSnap.docs.filter((d) => d.data().status === 'PENDING').length;

          if (activeDevs.length === 0) {
            items.push({
              id: 'sync_channel',
              label: 'Child Devices & Cloud Requests Channel',
              status: 'WARN',
              detail: `Devices & Requests collections are readable (${reqSnap.size} request(s), ${pendingReqs} pending), but 0 active Child devices are bound yet.`,
              fixHint: 'Generate a fresh 15-min FGCHILD31 QR and scan it on the Child phone (v3.1.1+ APK).',
            });
          } else {
            const latestDev = activeDevs[0];
            const recV = Number(latestDev.receivedPolicyVersion ?? 0);
            const enfV = Number(latestDev.enforcedPolicyVersion ?? 0);
            items.push({
              id: 'sync_channel',
              label: 'Child Devices & Cloud Requests Channel',
              status: onlineDevs.length > 0 ? 'PASS' : 'WARN',
              detail: `${activeDevs.length} bound device(s) (${onlineDevs.length} online in last 10m) · Child Received v${recV} / Enforced v${enfV} · Requests channel active (${pendingReqs} pending / ${reqSnap.size} total).`,
              fixHint:
                onlineDevs.length === 0
                  ? 'Child heartbeat is older than 10 minutes. Install the v3.1.1 APK on Child phone, confirm battery optimization is exempted, and tap Sync Now.'
                  : undefined,
            });
          }
        } catch (err) {
          items.push({
            id: 'sync_channel',
            label: 'Child Devices & Cloud Requests Channel',
            status: 'FAIL',
            detail: `Devices/Requests check failed (${err instanceof Error ? err.message : String(err)}).`,
            fixHint: 'Confirm latest Firestore security rules are deployed and your Guardian email is verified.',
          });
        }
      } else {
        items.push({
          id: 'family_context',
          label: 'Family Sync & Requests Scope',
          status: 'WARN',
          detail: 'Select or sign into a family workspace to inspect family documents, child policy parity, devices, and requests.',
        });
      }

      setResults(items);
      setLastRunAt(new Date().toLocaleTimeString());
    } finally {
      setRunning(false);
    }
  };

  const showResendVerify = results.some(
    (r) => r.id === 'auth_verify' && r.status === 'FAIL' && auth.currentUser && !auth.currentUser.emailVerified
  );

  return (
    <div
      className={`rounded-2xl border border-slate-800 bg-slate-900/70 ${
        compact ? 'p-4' : 'p-5'
      } space-y-3`}
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <div className="w-9 h-9 rounded-xl bg-sky-500/15 border border-sky-500/30 flex items-center justify-center text-sky-400">
            <Activity className="w-4 h-4" />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-white">
              Live 5-Point Firebase Auth & Cloud Sync Diagnostic
            </h3>
            <p className="text-xs text-slate-400">
              Checks Guardian email verification, Anonymous Sign-In (for Child QR), family rules, policy parity, and live requests.
              {lastRunAt ? ` · Last checked ${lastRunAt}` : ''}
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={runDiagnostics}
          disabled={running}
          className="inline-flex items-center gap-2 px-3.5 py-2 rounded-xl bg-sky-600 hover:bg-sky-500 disabled:opacity-60 text-white text-xs font-semibold transition-colors"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${running ? 'animate-spin' : ''}`} />
          {running ? 'Running Probe...' : results.length > 0 ? 'Re-run Diagnostic' : 'Run Live Auth & Sync Check'}
        </button>
      </div>

      {showResendVerify && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-amber-500/30 bg-amber-500/10 px-3.5 py-2.5">
          <span className="text-xs text-amber-200">
            Your Guardian email is still unverified in Firebase Auth. Verify it to unlock QR generation and Cloud Sync.
          </span>
          <button
            type="button"
            onClick={handleSendVerificationEmail}
            disabled={sendingVerify}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-amber-500 hover:bg-amber-400 text-slate-950 text-xs font-semibold"
          >
            <MailCheck className="w-3.5 h-3.5" />
            {sendingVerify ? 'Sending...' : 'Resend Verification Email'}
          </button>
        </div>
      )}

      {verifyNotice && (
        <div className="rounded-xl border border-sky-500/30 bg-sky-500/10 px-3.5 py-2 text-xs text-sky-200">
          {verifyNotice}
        </div>
      )}

      {results.length > 0 && (
        <div className="grid grid-cols-1 gap-2">
          {results.map((item) => {
            const Icon =
              item.status === 'PASS'
                ? CheckCircle2
                : item.status === 'WARN'
                ? AlertTriangle
                : XCircle;
            const tone =
              item.status === 'PASS'
                ? 'border-emerald-500/25 bg-emerald-500/5 text-emerald-300'
                : item.status === 'WARN'
                ? 'border-amber-500/30 bg-amber-500/10 text-amber-300'
                : 'border-rose-500/35 bg-rose-500/10 text-rose-300';
            return (
              <div
                key={item.id}
                className={`rounded-xl border px-3.5 py-2.5 flex items-start gap-2.5 ${tone}`}
              >
                <Icon className="w-4 h-4 mt-0.5 shrink-0" />
                <div className="min-w-0 flex-1 space-y-0.5">
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-semibold text-white">{item.label}</span>
                    <span className="text-[10px] font-bold uppercase tracking-wider opacity-90">
                      {item.status}
                    </span>
                  </div>
                  <p className="text-xs text-slate-300 leading-relaxed">{item.detail}</p>
                  {item.fixHint && (
                    <p className="text-xs text-sky-300 font-medium flex items-center gap-1 pt-0.5">
                      <ShieldAlert className="w-3.5 h-3.5 shrink-0" />
                      <span>Fix: {item.fixHint}</span>
                    </p>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};
