/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 (P0 + P1 + P2) — Unified Release-Signed APK Downloads & Physical Verification Runbook.
 */
import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  Check,
  CheckCircle2,
  CheckSquare,
  Copy,
  Download,
  KeyRound,
  RefreshCw,
  RotateCcw,
  Shield,
  Smartphone,
  Square,
  Terminal,
  Wifi,
} from 'lucide-react';

interface ApkArtifactEntry {
  id: 'unified' | 'parent' | 'child';
  appName: string;
  applicationId: string;
  versionName: string;
  versionCode: number;
  buildType: string;
  fileName: string;
  downloadPath: string;
  sizeBytes: number;
  sha256: string;
  signingCertSha256?: string;
  builtAtIso: string;
  minSdk: number;
  targetSdk: number;
  targetPhone: string;
  keyPermissions: string[];
}

interface ApkBuildManifest {
  generatedAtIso: string;
  releaseLine?: string;
  copyright?: string;
  connectivityMode: string;
  gradleVersion: string;
  firebaseProjectId?: string;
  signingCertSha256?: string;
  p0GatesPassed?: string[];
  artifacts: ApkArtifactEntry[];
}

interface ChecklistStep {
  id: string;
  phase: string;
  title: string;
  instruction: string;
}

const PHYSICAL_TEST_STEPS: ChecklistStep[] = [
  {
    id: 'step_install_unified',
    phase: '01. Install Unified v3.0 APK',
    title: 'Install familyguard-v3.0-unified-release.apk on BOTH Phone A (Parent) and Phone B (Child)',
    instruction:
      'One single release-signed APK (com.familyguard.app, v3.0.0, versionCode 6) installs on both phones. Verify the APK SHA-256 checksum and signing certificate fingerprint below before sideloading.',
  },
  {
    id: 'step_role_parent_auth',
    phase: '02. Parent Mode & Direct Sign-In',
    title: 'Select Parent Mode on Phone A, Sign In In-App & Generate 256-Bit FGCHILD30 QR',
    instruction:
      'Choose Parent / Guardian Mode on first launch, complete DPDP onboarding + Guardian PIN, then sign in with Email/Password directly in Devices tab (no Web Console required). Verify email once, tap "I Verified", and tap "Generate 256-Bit Child Pairing QR (FGCHILD30)".',
  },
  {
    id: 'step_role_child_pair',
    phase: '03. Child Mode & Isolated Claim',
    title: 'Select Child Mode on Phone B, Scan FGCHILD30 QR & Complete 5 Permissions',
    instruction:
      'Choose Child Device Mode on Phone B and scan Phone A\'s FGCHILD30 QR. Confirm Child claims the session using its own isolated Anonymous UID (zero Guardian tokens) and receives the Guardian ECDSA P-256 public key. Grant Usage Access, Overlay, Local VPN, Notifications, and Battery Exemption.',
  },
  {
    id: 'step_offline_resync',
    phase: '04. P0-2 Offline Reconnection & Two-Way Resync',
    title: 'Toggle Airplane Mode / Wi-Fi Off -> Edit Rules -> Reconnect & Verify Automatic Convergence',
    instruction:
      'Turn Airplane Mode ON on Phone A or Phone B. Confirm Sync Diagnostics flips truthfully to Offline. Edit a daily limit or toggle Instant Lock on Phone A, and trigger a blocked domain or extra-time request on Phone B. Turn Airplane Mode OFF: both phones must automatically transition Reconnecting -> Syncing -> In Sync and converge within seconds without manual re-pairing.',
  },
  {
    id: 'step_ecdsa_privacy_ip',
    phase: '05. ECDSA Integrity, Privacy Export/Delete & IP Notice',
    title: 'Verify ECDSA P-256 Policy Signing, Privacy JSON Export, PIN-Gated Role Switch & Copyright',
    instruction:
      'Verify Settings shows ECDSA P-256 policy verification and "Copyright © 2026 Gunjan Bhatjiwale. All rights reserved." Test Privacy JSON Export (zero secrets in payload), 5-attempt PIN lockout on Child role switch/unpair, and verifiable Family Deletion.',
  },
];

const CHECKLIST_STORAGE_KEY = 'familyguard_physical_test_checklist_v30';
const DPM_COMMAND =
  'adb shell dpm set-device-owner com.familyguard.app/.child.receiver.FamilyGuardAdminReceiver';

function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const mb = bytes / (1024 * 1024);
  if (mb >= 1) return `${mb.toFixed(2)} MB`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

function formatUtcTimestamp(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString(undefined, {
    year: 'numeric',
    month: 'short',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  });
}

export const MobileApkDownloadsConsole: React.FC = () => {
  const [manifest, setManifest] = useState<ApkBuildManifest | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [completedSteps, setCompletedSteps] = useState<Record<string, boolean>>(() => {
    try {
      const saved = localStorage.getItem(CHECKLIST_STORAGE_KEY);
      return saved ? JSON.parse(saved) : {};
    } catch {
      return {};
    }
  });

  const fetchManifest = async () => {
    setLoading(true);
    setLoadError(null);
    try {
      const resp = await fetch(`/downloads/apk-manifest.json?t=${Date.now()}`);
      if (!resp.ok) {
        throw new Error(`APK build manifest unavailable (HTTP ${resp.status})`);
      }
      const data: ApkBuildManifest = await resp.json();
      setManifest(data);
    } catch (err: any) {
      setManifest(null);
      setLoadError(err?.message || 'Compiled APK manifest has not been generated yet.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchManifest();
  }, []);

  const toggleStep = (id: string) => {
    setCompletedSteps((prev) => {
      const next = { ...prev, [id]: !prev[id] };
      try {
        localStorage.setItem(CHECKLIST_STORAGE_KEY, JSON.stringify(next));
      } catch {
        // Ignore storage quota issues
      }
      return next;
    });
  };

  const resetChecklist = () => {
    setCompletedSteps({});
    try {
      localStorage.removeItem(CHECKLIST_STORAGE_KEY);
    } catch {
      // Ignore
    }
  };

  const copyValue = async (key: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedId(key);
      setTimeout(() => setCopiedId((cur) => (cur === key ? null : cur)), 1500);
    } catch {
      // Clipboard unavailable in insecure contexts
    }
  };

  const completedCount = PHYSICAL_TEST_STEPS.filter((s) => completedSteps[s.id]).length;

  return (
    <div className="space-y-8">
      {/* Header Summary Band */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-6">
        <div className="space-y-2 max-w-3xl">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-xl font-bold tracking-tight text-white">
              FamilyGuard™ v3.0 — Unified Release-Signed Android APK
            </h2>
            <span className="px-2 py-0.5 text-[11px] font-semibold rounded bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">
              Single APK · P0 + P1 + P2 Complete
            </span>
          </div>
          <p className="text-sm text-slate-300 leading-relaxed">
            One private release-signed Android APK (<span className="font-mono text-indigo-300">com.familyguard.app</span>) installed on both Parent and Child phones with strict encrypted role isolation, in-app Guardian auth &amp; 256-bit <span className="font-mono">FGCHILD30</span> QR pairing, hardware-backed ECDSA P-256 policy signing, automatic offline reconnection &amp; two-way resync, and Firebase Starter Tier zero-cost operation.
          </p>
          {manifest && (
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400 font-mono tabular-nums pt-1">
              <span>{manifest.connectivityMode}</span>
              <span aria-hidden="true">·</span>
              <span>Gradle {manifest.gradleVersion}</span>
              {manifest.firebaseProjectId && (
                <>
                  <span aria-hidden="true">·</span>
                  <span>Project {manifest.firebaseProjectId}</span>
                </>
              )}
              <span aria-hidden="true">·</span>
              <span>Built {formatUtcTimestamp(manifest.generatedAtIso)}</span>
            </div>
          )}
        </div>

        <div className="flex items-center gap-3 shrink-0">
          <button
            type="button"
            onClick={fetchManifest}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            <span>Refresh Builds</span>
          </button>
        </div>
      </section>

      {/* APK Download Card(s) */}
      {loading ? (
        <div className="h-64 rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col justify-between animate-pulse">
          <div className="space-y-3">
            <div className="h-5 w-64 bg-slate-800 rounded" />
            <div className="h-4 w-96 bg-slate-800 rounded" />
          </div>
          <div className="h-10 w-full bg-slate-800 rounded-lg" />
        </div>
      ) : loadError || !manifest || manifest.artifacts.length === 0 ? (
        <div className="rounded-xl bg-slate-900 border border-slate-800 p-8 text-center space-y-4">
          <div className="mx-auto w-11 h-11 rounded-lg bg-slate-800 flex items-center justify-center text-slate-300">
            <Smartphone className="w-5 h-5" />
          </div>
          <div className="space-y-1 max-w-lg mx-auto">
            <h3 className="text-base font-semibold text-white">Unified v3.0 APK Build Pending</h3>
            <p className="text-xs text-slate-400">
              {loadError || 'No release-signed unified APK build has been published to /downloads yet.'}
            </p>
          </div>
          <button
            type="button"
            onClick={fetchManifest}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors whitespace-nowrap cursor-pointer"
          >
            <RefreshCw className="w-3.5 h-3.5" />
            <span>Check Again</span>
          </button>
        </div>
      ) : (
        <section className="grid grid-cols-1 gap-6">
          {manifest.artifacts.map((apk) => {
            const certSha = apk.signingCertSha256 || manifest.signingCertSha256 || '';
            const fullUrl =
              typeof window !== 'undefined' ? `${window.location.origin}${apk.downloadPath}` : apk.downloadPath;

            return (
              <div
                key={apk.id}
                className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col justify-between gap-6"
              >
                <div className="space-y-4">
                  <div className="flex flex-wrap items-start justify-between gap-4">
                    <div className="space-y-1 min-w-0">
                      <div className="flex items-center gap-2 text-xs text-slate-400 font-medium">
                        <Shield className="w-4 h-4 text-emerald-400 shrink-0" />
                        <span>{apk.targetPhone}</span>
                        <span aria-hidden="true">·</span>
                        <span className="text-emerald-300 font-mono">{apk.buildType}</span>
                      </div>
                      <h3 className="text-lg font-bold text-white">{apk.appName}</h3>
                      <p className="text-xs font-mono text-indigo-300">{apk.applicationId}</p>
                    </div>

                    <div className="text-right shrink-0">
                      <div className="text-base font-bold font-mono tabular-nums text-white">
                        {formatBytes(apk.sizeBytes)}
                      </div>
                      <div className="text-xs font-mono tabular-nums text-emerald-400">
                        v{apk.versionName} (versionCode {apk.versionCode})
                      </div>
                    </div>
                  </div>

                  {/* Metadata Line, APK SHA-256 & Signing Certificate Fingerprint */}
                  <div className="pt-3 border-t border-slate-800 space-y-2.5 text-xs">
                    <div className="flex flex-wrap items-center gap-2 text-slate-300 font-mono tabular-nums">
                      <span>Android {apk.minSdk}+ (Target API {apk.targetSdk})</span>
                      <span aria-hidden="true">·</span>
                      <span>{apk.sizeBytes.toLocaleString()} bytes</span>
                      {manifest.copyright && (
                        <>
                          <span aria-hidden="true">·</span>
                          <span className="text-slate-400">{manifest.copyright}</span>
                        </>
                      )}
                    </div>

                    <div className="flex items-center justify-between gap-3 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2">
                      <div className="min-w-0">
                        <span className="text-slate-400 mr-2">APK SHA-256</span>
                        <span className="font-mono tabular-nums text-slate-200 break-all">
                          {apk.sha256}
                        </span>
                      </div>
                      <button
                        type="button"
                        onClick={() => copyValue(`sha-${apk.id}`, apk.sha256)}
                        className="inline-flex items-center gap-1 text-xs text-slate-300 hover:text-white whitespace-nowrap shrink-0 cursor-pointer"
                      >
                        {copiedId === `sha-${apk.id}` ? (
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

                    {certSha && (
                      <div className="flex items-center justify-between gap-3 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2">
                        <div className="min-w-0 flex items-center gap-1.5">
                          <KeyRound className="w-3.5 h-3.5 text-indigo-400 shrink-0" />
                          <span className="text-slate-400 shrink-0">Cert SHA-256</span>
                          <span className="font-mono tabular-nums text-indigo-200 break-all">
                            {certSha}
                          </span>
                        </div>
                        <button
                          type="button"
                          onClick={() => copyValue(`cert-${apk.id}`, certSha)}
                          className="inline-flex items-center gap-1 text-xs text-slate-300 hover:text-white whitespace-nowrap shrink-0 cursor-pointer"
                        >
                          {copiedId === `cert-${apk.id}` ? (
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
                    )}

                    {manifest.p0GatesPassed && manifest.p0GatesPassed.length > 0 && (
                      <div className="pt-2 grid grid-cols-1 md:grid-cols-2 gap-2">
                        {manifest.p0GatesPassed.map((gate, i) => (
                          <div
                            key={i}
                            className="flex items-center gap-2 text-xs text-emerald-300 bg-emerald-950/30 border border-emerald-500/20 rounded-lg px-3 py-2"
                          >
                            <CheckCircle2 className="w-3.5 h-3.5 shrink-0" />
                            <span>{gate}</span>
                          </div>
                        ))}
                      </div>
                    )}

                    <p className="text-xs text-slate-400 leading-relaxed pt-1">
                      Permissions: {apk.keyPermissions.join(' · ')}
                    </p>
                  </div>
                </div>

                {/* Primary Download & Copy Link Actions */}
                <div className="flex flex-wrap items-center gap-3 pt-2 border-t border-slate-800">
                  <a
                    href={apk.downloadPath}
                    download={apk.fileName}
                    className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-xs font-semibold text-white transition-colors whitespace-nowrap shrink-0"
                  >
                    <Download className="w-4 h-4" />
                    <span>Download {apk.fileName}</span>
                  </a>

                  <button
                    type="button"
                    onClick={() => copyValue(`url-${apk.id}`, fullUrl)}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    {copiedId === `url-${apk.id}` ? (
                      <>
                        <Check className="w-3.5 h-3.5 text-emerald-400" />
                        <span>Link Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3.5 h-3.5" />
                        <span>Copy URL</span>
                      </>
                    )}
                  </button>
                </div>
              </div>
            );
          })}
        </section>
      )}

      {/* Upgrade Safety & Optional Managed Device Owner Provisioning */}
      <section className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <div className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3 text-xs">
          <div className="flex items-center gap-2 text-sm font-bold text-white">
            <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0" />
            <span>Rev 1.1 Unified Single-APK &amp; Role Isolation</span>
          </div>
          <p className="text-slate-300 leading-relaxed">
            <strong>Replacing dual v2.x APKs:</strong> FamilyGuard™ v3.0 consolidates Parent and Child apps into a single signed package (<span className="font-mono text-indigo-300">com.familyguard.app</span>). Uninstall legacy <span className="font-mono">com.familyguard.parent</span> / <span className="font-mono">com.familyguard.child</span> packages once before installing v3.0.
          </p>
          <p className="text-slate-400 leading-relaxed">
            <strong>Strict Mode Isolation:</strong> Parent Mode stores credentials in <span className="font-mono">fg_v30_parent_store</span> with hardware-backed ECDSA P-256 signing keys. Child Mode uses <span className="font-mono">fg_v30_child_store</span>, zero Guardian tokens, and requires verified Guardian PIN before switching roles or unpairing.
          </p>
        </div>

        <div className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3 text-xs">
          <div className="flex items-center gap-2 text-sm font-bold text-white">
            <Terminal className="w-4 h-4 text-emerald-400 shrink-0" />
            <span>Optional Managed Device Owner Provisioning (v3.0)</span>
          </div>
          <p className="text-slate-300 leading-relaxed">
            On a freshly factory-reset child Android device (with no Google/OEM accounts added yet), optionally activate OS-level app suspension and uninstall lock via ADB:
          </p>
          <div className="flex items-center justify-between gap-2 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2.5">
            <code className="font-mono text-[11px] text-emerald-300 overflow-x-auto whitespace-nowrap">
              {DPM_COMMAND}
            </code>
            <button
              type="button"
              onClick={() => copyValue('dpm-cmd', DPM_COMMAND)}
              className="inline-flex items-center gap-1 text-xs text-slate-300 hover:text-white shrink-0 cursor-pointer"
            >
              {copiedId === 'dpm-cmd' ? (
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
          <p className="text-slate-400 leading-relaxed">
            Once provisioned, Child Mode automatically verifies <span className="font-mono text-slate-300">isDeviceOwnerApp()</span> and reports <strong>Managed Device Owner</strong>.
          </p>
        </div>
      </section>

      {/* Interactive Physical Two-Phone Test Checklist */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-800 pb-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-xs text-slate-400 font-medium">
              <Wifi className="w-3.5 h-3.5 text-indigo-400" />
              <span>Two-Phone v3.0 (P0 + P1 + P2) Acceptance Verification</span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums text-slate-300">
                {completedCount} / {PHYSICAL_TEST_STEPS.length} Completed
              </span>
            </div>
            <h3 className="text-base font-bold text-white">Physical Mobile Test Runbook (v3.0 Release Sign-Off)</h3>
          </div>

          <button
            type="button"
            onClick={resetChecklist}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            <span>Reset Progress</span>
          </button>
        </div>

        <div className="divide-y divide-slate-800">
          {PHYSICAL_TEST_STEPS.map((step) => {
            const done = Boolean(completedSteps[step.id]);
            return (
              <button
                key={step.id}
                type="button"
                onClick={() => toggleStep(step.id)}
                className="w-full py-4 first:pt-1 last:pb-1 flex items-start gap-4 text-left hover:bg-slate-800/30 px-2 rounded-lg transition-colors cursor-pointer"
              >
                <span className="mt-0.5 text-slate-400 shrink-0">
                  {done ? (
                    <CheckSquare className="w-4 h-4 text-emerald-400" />
                  ) : (
                    <Square className="w-4 h-4" />
                  )}
                </span>
                <div className="space-y-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-xs font-mono text-indigo-400">{step.phase}</span>
                    <span
                      className={`text-sm font-semibold ${
                        done ? 'text-slate-400 line-through' : 'text-white'
                      }`}
                    >
                      {step.title}
                    </span>
                  </div>
                  <p className="text-xs text-slate-400 leading-relaxed">{step.instruction}</p>
                </div>
              </button>
            );
          })}
        </div>
      </section>
    </div>
  );
};
