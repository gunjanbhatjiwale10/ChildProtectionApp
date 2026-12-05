/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Unified Release-Signed APK Downloads & Pilot Acceptance Runbook.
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
    id: 'step_install_v31_unified',
    phase: '01. Install Unified v3.1 APK',
    title: 'Install familyguard-v3.1-unified-release.apk on BOTH Phone A (Parent) and Phone B (Child)',
    instruction:
      'One release-signed APK (com.familyguard.app, v3.1.1, versionCode 8) includes full Cloud extra-time requests, direct parent bonus grants, policy checksum parity, and live 5-point Firebase Auth & Sync diagnostics. Verify the APK SHA-256 and Cert SHA-256 fingerprints below before sideloading.',
  },
  {
    id: 'step_independent_parent_pilot_gate',
    phase: '02. Independent Parent Onboarding & Pilot Gate',
    title: 'On Phone A (Parent Mode), Sign Up In-App with Pilot Invite Code — Zero Web Console Prerequisite',
    instruction:
      'Choose Parent / Guardian Mode on Phone A. Create a Guardian email/password account directly in-app (or test Forgot Password), verify email, and enter a single-use Pilot Invitation Code (existing v3.0 families recover automatically without an invite code). Confirm atomic invitation claim and family workspace creation.',
  },
  {
    id: 'step_child_pair_fgchild31',
    phase: '03. 15-Minute FGCHILD31 Pairing & 6-State Permissions',
    title: 'Generate FGCHILD31 QR on Phone A, Scan on Phone B, and Verify 6-State OS Permission Matrix',
    instruction:
      'Issue a 15-minute single-use 256-bit FGCHILD31 QR (with Cancel Session button; 6-digit numeric cloud fallback disabled for pilot) directly from Parent Mode. Scan on Phone B (Child Mode), confirm isolated Anonymous UID binding, and verify Parent Mode truthfully displays all 6 Android permission states (Usage Access, Overlay, Local VPN, Battery Optimization, Accessibility, Device Admin).',
  },
  {
    id: 'step_three_family_isolation',
    phase: '04. Multi-Family Isolation & Synchronous Revocation',
    title: 'Verify Three-Family Tenant Isolation (Family A vs Family B vs Family C) & Device Rename/Revoke',
    instruction:
      'Enroll a second family using a separate invite code and confirm neither family can read, list, or mutate the other\'s children, devices, policies, or feedback. Test Device Rename and Revoke/Unpair from Phone A and confirm Phone B loses Cloud access synchronously.',
  },
  {
    id: 'step_feedback_optin_diagnostics',
    phase: '05. In-App Feedback, Opt-In Diagnostics & Support Triage',
    title: 'Submit Feedback with Reviewed Scrubbed Diagnostics from Phone A & Triage in Support View',
    instruction:
      'Open Parent Settings -> Feedback & Support Centre on Phone A. Toggle optional Technical Diagnostics ON, verify the explicit payload preview redacts tokens/emails/PINs, confirm consent, submit, and verify the ticket appears in My Feedback History and in the Support Triage view.',
  },
];

const CHECKLIST_STORAGE_KEY = 'familyguard_physical_test_checklist_v31';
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
  const [artifactAvailability, setArtifactAvailability] = useState<Record<string, boolean>>({});
  const [downloadingId, setDownloadingId] = useState<string | null>(null);
  const [downloadProgress, setDownloadProgress] = useState<number | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);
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
    setDownloadError(null);
    try {
      const resp = await fetch(`/downloads/apk-manifest.json?t=${Date.now()}`);
      if (!resp.ok) {
        throw new Error(`APK build manifest unavailable (HTTP ${resp.status})`);
      }
      const data: ApkBuildManifest = await resp.json();
      setManifest(data);

      const checks = await Promise.all(
        (data.artifacts || []).map(async (apk) => {
          try {
            const headResp = await fetch(`${apk.downloadPath}?t=${Date.now()}`, {
              method: 'HEAD',
            });
            const contentType = (headResp.headers.get('content-type') || '').toLowerCase();
            const contentLength = Number(headResp.headers.get('content-length') || '0');
            const isValidBinary =
              headResp.ok &&
              !contentType.includes('text/html') &&
              (contentLength === 0 || contentLength > 10000);
            return [apk.id, isValidBinary] as const;
          } catch {
            return [apk.id, false] as const;
          }
        })
      );
      setArtifactAvailability(Object.fromEntries(checks));
    } catch (err: unknown) {
      setManifest(null);
      setArtifactAvailability({});
      setLoadError(
        err instanceof Error ? err.message : 'Compiled APK manifest has not been generated yet.'
      );
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void fetchManifest();
  }, []);

  const handleDownloadApk = async (apk: ApkArtifactEntry) => {
    if (downloadingId) return;
    setDownloadingId(apk.id);
    setDownloadProgress(0);
    setDownloadError(null);

    try {
      const resp = await fetch(`${apk.downloadPath}?t=${Date.now()}`);
      const contentType = (resp.headers.get('content-type') || '').toLowerCase();
      if (!resp.ok || contentType.includes('text/html')) {
        throw new Error(
          `APK binary could not be retrieved (HTTP ${resp.status}). Try "Refresh Build" or the Direct File link.`
        );
      }

      const totalBytes = Number(resp.headers.get('content-length') || apk.sizeBytes || 0);
      let blob: Blob;

      if (resp.body && totalBytes > 0) {
        const reader = resp.body.getReader();
        const chunks: BlobPart[] = [];
        let received = 0;
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value) {
            chunks.push(new Uint8Array(value));
            received += value.byteLength;
            setDownloadProgress(Math.min(99, Math.round((received / totalBytes) * 100)));
          }
        }
        blob = new Blob(chunks, { type: 'application/vnd.android.package-archive' });
      } else {
        const rawBlob = await resp.blob();
        blob = new Blob([rawBlob], { type: 'application/vnd.android.package-archive' });
      }

      // Verify ZIP/APK magic header (PK\x03\x04) so an HTML error page is never saved as .apk
      const headerBytes = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
      if (
        headerBytes.length < 4 ||
        headerBytes[0] !== 0x50 ||
        headerBytes[1] !== 0x4b ||
        headerBytes[2] !== 0x03 ||
        headerBytes[3] !== 0x04
      ) {
        throw new Error('Downloaded response was not a valid Android APK package.');
      }

      setDownloadProgress(100);
      const objectUrl = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = objectUrl;
      anchor.download = apk.fileName;
      anchor.rel = 'noopener';
      document.body.appendChild(anchor);
      anchor.click();
      document.body.removeChild(anchor);
      setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000);
    } catch (err: unknown) {
      setDownloadError(
        err instanceof Error ? err.message : 'Unable to download the APK package.'
      );
    } finally {
      setDownloadingId(null);
      setDownloadProgress(null);
    }
  };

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
      // Clipboard unavailable
    }
  };

  const completedCount = PHYSICAL_TEST_STEPS.filter((s) => completedSteps[s.id]).length;

  return (
    <div className="space-y-8">
      {/* Header Summary Band */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-6">
        <div className="space-y-2 max-w-3xl">
          <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
            <span className="font-mono text-emerald-400">Release-Signed Single APK</span>
            <span aria-hidden="true">·</span>
            <span>v3.1.0 (versionCode 7)</span>
            <span aria-hidden="true">·</span>
            <span>Zero Web Console Prerequisite</span>
          </div>
          <h2 className="text-xl font-bold tracking-tight text-white">
            FamilyGuard™ v3.1 — Unified Android APK
          </h2>
          <p className="text-sm text-slate-300 leading-relaxed">
            Install one signed Android package (<span className="font-mono text-indigo-300">com.familyguard.app</span>) on both Parent and Child phones. Parent Mode runs independently on mobile — sign up, claim a single-use 100-family pilot invitation code, pair child phones via 256-bit <span className="font-mono">FGCHILD31</span> QR, monitor 6-state Android OS permissions, and submit feedback with optional scrubbed diagnostics without ever needing this Web Console.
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
            onClick={() => void fetchManifest()}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            <span>Refresh Build</span>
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
            <h3 className="text-base font-semibold text-white">Unified v3.1 APK Build Pending</h3>
            <p className="text-xs text-slate-400">
              {loadError || 'No release-signed unified APK build has been published to /downloads yet.'}
            </p>
          </div>
          <button
            type="button"
            onClick={() => void fetchManifest()}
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
              typeof window !== 'undefined'
                ? `${window.location.origin}${apk.downloadPath}`
                : apk.downloadPath;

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
                      <span>
                        Android {apk.minSdk}+ (Target API {apk.targetSdk})
                      </span>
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
                        onClick={() => void copyValue(`sha-${apk.id}`, apk.sha256)}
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
                          onClick={() => void copyValue(`cert-${apk.id}`, certSha)}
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
                            className="flex items-center gap-2 text-xs text-emerald-300 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2"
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
                <div className="space-y-3 pt-2 border-t border-slate-800">
                  {artifactAvailability[apk.id] === false && (
                    <div className="flex items-start gap-2 rounded-lg bg-amber-950/60 border border-amber-800/70 px-3 py-2 text-xs text-amber-200">
                      <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0 mt-0.5" />
                      <span>
                        APK binary is currently rebuilding or unavailable on the server. Click{' '}
                        <strong>Refresh Build</strong> in a moment.
                      </span>
                    </div>
                  )}

                  {downloadError && (
                    <div className="flex items-start gap-2 rounded-lg bg-rose-950/60 border border-rose-800/70 px-3 py-2 text-xs text-rose-200">
                      <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
                      <span>{downloadError}</span>
                    </div>
                  )}

                  <div className="flex flex-wrap items-center gap-3">
                    <button
                      type="button"
                      onClick={() => void handleDownloadApk(apk)}
                      disabled={downloadingId !== null}
                      className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 disabled:opacity-60 text-xs font-semibold text-white transition-colors whitespace-nowrap shrink-0 cursor-pointer"
                    >
                      {downloadingId === apk.id ? (
                        <>
                          <RefreshCw className="w-4 h-4 animate-spin" />
                          <span>
                            Downloading {apk.fileName}
                            {downloadProgress !== null ? ` (${downloadProgress}%)` : '…'}
                          </span>
                        </>
                      ) : (
                        <>
                          <Download className="w-4 h-4" />
                          <span>Download {apk.fileName}</span>
                        </>
                      )}
                    </button>

                    <a
                      href={apk.downloadPath}
                      download={apk.fileName}
                      className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium transition-colors whitespace-nowrap shrink-0"
                    >
                      <Download className="w-3.5 h-3.5" />
                      <span>Direct Link</span>
                    </a>

                    <button
                      type="button"
                      onClick={() => void copyValue(`url-${apk.id}`, fullUrl)}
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
              </div>
            );
          })}
        </section>
      )}

      {/* Continuity Upgrade & Optional Managed Device Owner Provisioning */}
      <section className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <div className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3 text-xs">
          <div className="flex items-center gap-2 text-sm font-bold text-white">
            <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0" />
            <span>v3.0 to v3.1 In-Place Upgrade &amp; Role Isolation</span>
          </div>
          <p className="text-slate-300 leading-relaxed">
            <strong>Seamless Continuity:</strong> v3.1.0 (<span className="font-mono">versionCode 7</span>) keeps <span className="font-mono text-indigo-300">com.familyguard.app</span> and the exact v3.0 release signing certificate so existing v3.0 pilot phones upgrade in place without losing paired child state or needing a new pilot invitation code.
          </p>
          <p className="text-slate-400 leading-relaxed">
            <strong>Strict Mode Isolation:</strong> Parent Mode stores credentials in <span className="font-mono">fg_v30_parent_store</span> with hardware-backed ECDSA P-256 signing keys. Child Mode uses <span className="font-mono">fg_v30_child_store</span>, zero Guardian tokens, and requires verified Guardian PIN before switching roles or unpairing.
          </p>
        </div>

        <div className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-3 text-xs">
          <div className="flex items-center gap-2 text-sm font-bold text-white">
            <Terminal className="w-4 h-4 text-emerald-400 shrink-0" />
            <span>Optional Managed Device Owner Provisioning</span>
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
              onClick={() => void copyValue('dpm-cmd', DPM_COMMAND)}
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
            Once provisioned, Child Mode automatically verifies <span className="font-mono text-slate-300">isDeviceOwnerApp()</span> and reports <strong>Managed Device Owner</strong> across the 6-state OS permission matrix.
          </p>
        </div>
      </section>

      {/* Interactive Physical Two-Phone + Three-Family Pilot Verification Checklist */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-800 pb-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-xs text-slate-400 font-medium">
              <Wifi className="w-3.5 h-3.5 text-indigo-400" />
              <span>Two-Phone &amp; Multi-Family Pilot Sign-Off</span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums text-slate-300">
                {completedCount} / {PHYSICAL_TEST_STEPS.length} Completed
              </span>
            </div>
            <h3 className="text-base font-bold text-white">
              Physical Mobile &amp; Three-Family Isolation Runbook (v3.1)
            </h3>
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
