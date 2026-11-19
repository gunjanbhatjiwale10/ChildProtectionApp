import React, { useEffect, useState } from 'react';
import {
  Check,
  CheckSquare,
  Copy,
  Download,
  RefreshCw,
  RotateCcw,
  Shield,
  Smartphone,
  Square,
  Wifi
} from 'lucide-react';

interface ApkArtifactEntry {
  id: 'parent' | 'child';
  appName: string;
  applicationId: string;
  versionName: string;
  versionCode: number;
  buildType: string;
  fileName: string;
  downloadPath: string;
  sizeBytes: number;
  sha256: string;
  builtAtIso: string;
  minSdk: number;
  targetSdk: number;
  targetPhone: string;
  keyPermissions: string[];
}

interface ApkBuildManifest {
  generatedAtIso: string;
  connectivityMode: string;
  gradleVersion: string;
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
    id: 'step_install',
    phase: '01. Install v2.0',
    title: 'Install Parent v2.0 APK on Phone A and Child v2.0 APK on Phone B',
    instruction:
      'Download both v2.0.0-full-hybrid APKs below (they upgrade cleanly over v1.0.1). Complete the Guardian Onboarding, DPDP Act 2023 consent, and 4–6 digit anti-tamper PIN setup on Phone A.'
  },
  {
    id: 'step_pair',
    phase: '02. Hybrid Link',
    title: 'Pair via Cloud Sync QR (Web Console) or Offline LAN Wi-Fi QR / 6-digit PIN',
    instruction:
      'For remote cellular sync, scan the Cloud Link QR from the Live Cloud Console tab. For offline LAN sync, connect both phones to the same Wi-Fi/hotspot and pair via QR or 6-digit PIN; background auto-sync runs every 25 seconds.'
  },
  {
    id: 'step_perms',
    phase: '03. OS Permissions',
    title: 'Grant Usage Access, Overlay, VPN Shield, Notifications, and Battery Exemption on Phone B',
    instruction:
      'Complete the 5-item protection checklist on Phone B (including Exempt from Battery Optimization for MIUI/vivo background reliability).'
  },
  {
    id: 'step_limits',
    phase: '04. Apps, Categories & Bedtime',
    title: 'Test Real Installed App Picker, Category Quotas, Bedtime Editor, and Direct Bonus Grant',
    instruction:
      'Pick real installed apps synced from Phone B inside Phone A Rules, set Games/Social category limits and Weekday/Weekend bedtime curfews, and test Instant Lock + spontaneous +15m/+30m bonus grants.'
  },
  {
    id: 'step_tamper',
    phase: '05. Anti-Tamper PIN & Audit',
    title: 'Verify Guardian PIN Gate on Child Phone and Immutable Audit Log on Parent',
    instruction:
      'Try tapping Unpair, Stop Monitor, or Pause VPN on Phone B — verify the Guardian PIN dialog blocks unauthorized changes and logs failed PIN or permission-revocation alerts to Phone A Audit Log.'
  }
];

const CHECKLIST_STORAGE_KEY = 'familyguard_physical_test_checklist_v2';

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
    minute: '2-digit'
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
          <h2 className="text-xl font-bold tracking-tight text-white">
            FamilyGuard v2.0 Hybrid Cloud &amp; Offline LAN APKs
          </h2>
          <p className="text-sm text-slate-300 leading-relaxed">
            Install the Parent v2.0 APK on Phone A and the Child v2.0 APK on Phone B. Both apps support full-scale multi-child policies, real installed app picking, bedtime curfews, anti-tamper Guardian PIN protection, automatic Firestore Cloud Sync, and offline Wi-Fi LAN + signed QR fallback.
          </p>
          {manifest && (
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400 font-mono tabular-nums pt-1">
              <span>{manifest.connectivityMode}</span>
              <span aria-hidden="true">·</span>
              <span>Gradle {manifest.gradleVersion}</span>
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

      {/* APK Download Cards */}
      {loading ? (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          {[0, 1].map((idx) => (
            <div
              key={idx}
              className="h-64 rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col justify-between animate-pulse"
            >
              <div className="space-y-3">
                <div className="h-5 w-48 bg-slate-800 rounded" />
                <div className="h-4 w-72 bg-slate-800 rounded" />
              </div>
              <div className="h-10 w-full bg-slate-800 rounded-lg" />
            </div>
          ))}
        </div>
      ) : loadError || !manifest || manifest.artifacts.length === 0 ? (
        <div className="rounded-xl bg-slate-900 border border-slate-800 p-8 text-center space-y-4">
          <div className="mx-auto w-11 h-11 rounded-lg bg-slate-800 flex items-center justify-center text-slate-300">
            <Smartphone className="w-5 h-5" />
          </div>
          <div className="space-y-1 max-w-lg mx-auto">
            <h3 className="text-base font-semibold text-white">APK Artifacts Not Found</h3>
            <p className="text-xs text-slate-400">
              {loadError || 'No debug APK builds have been published to the public downloads folder yet.'}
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
        <section className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          {manifest.artifacts.map((apk) => {
            const isParent = apk.id === 'parent';
            const fullUrl =
              typeof window !== 'undefined' ? `${window.location.origin}${apk.downloadPath}` : apk.downloadPath;

            return (
              <div
                key={apk.id}
                className="rounded-xl bg-slate-900 border border-slate-800 p-6 flex flex-col justify-between gap-6"
              >
                <div className="space-y-4">
                  <div className="flex items-start justify-between gap-4">
                    <div className="space-y-1 min-w-0">
                      <div className="flex items-center gap-2 text-xs text-slate-400 font-medium">
                        {isParent ? (
                          <Smartphone className="w-3.5 h-3.5 text-indigo-400 shrink-0" />
                        ) : (
                          <Shield className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                        )}
                        <span>{apk.targetPhone}</span>
                        <span aria-hidden="true">·</span>
                        <span>{apk.buildType}</span>
                      </div>
                      <h3 className="text-lg font-bold text-white truncate">{apk.appName}</h3>
                      <p className="text-xs font-mono text-slate-400 truncate">{apk.applicationId}</p>
                    </div>

                    <div className="text-right shrink-0">
                      <div className="text-base font-bold font-mono tabular-nums text-white">
                        {formatBytes(apk.sizeBytes)}
                      </div>
                      <div className="text-xs font-mono tabular-nums text-emerald-400">
                        v{apk.versionName}
                      </div>
                    </div>
                  </div>

                  {/* Metadata Line & Checksum */}
                  <div className="pt-3 border-t border-slate-800 space-y-2.5 text-xs">
                    <div className="flex flex-wrap items-center gap-2 text-slate-300 font-mono tabular-nums">
                      <span>Android {apk.minSdk}+ (Target API {apk.targetSdk})</span>
                      <span aria-hidden="true">·</span>
                      <span>{apk.sizeBytes.toLocaleString()} bytes</span>
                    </div>

                    <div className="flex items-center justify-between gap-3 bg-slate-950 border border-slate-800 rounded-lg px-3 py-2">
                      <div className="min-w-0">
                        <span className="text-slate-400 mr-2">SHA-256</span>
                        <span className="font-mono tabular-nums text-slate-200 truncate inline-block align-bottom max-w-[260px] sm:max-w-[340px]">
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

                    <p className="text-xs text-slate-400 leading-relaxed">
                      Permissions: {apk.keyPermissions.join(' · ')}
                    </p>
                  </div>
                </div>

                {/* Primary Download & Copy Link Actions */}
                <div className="flex flex-wrap items-center gap-3 pt-2 border-t border-slate-800">
                  <a
                    href={apk.downloadPath}
                    download={apk.fileName}
                    className={`flex-1 inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg text-xs font-semibold text-white transition-colors whitespace-nowrap shrink-0 ${
                      isParent
                        ? 'bg-indigo-600 hover:bg-indigo-500'
                        : 'bg-emerald-600 hover:bg-emerald-500'
                    }`}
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

      {/* Interactive Physical Two-Phone Test Checklist */}
      <section className="rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-800 pb-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-xs text-slate-400 font-medium">
              <Wifi className="w-3.5 h-3.5 text-indigo-400" />
              <span>Two-Phone Offline Verification</span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums text-slate-300">
                {completedCount} / {PHYSICAL_TEST_STEPS.length} Completed
              </span>
            </div>
            <h3 className="text-base font-bold text-white">Physical Mobile Test Runbook</h3>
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
