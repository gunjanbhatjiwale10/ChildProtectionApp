/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Interactive Parent & Child User Manual View.
 */
import React, { useState } from 'react';
import {
  AlertCircle,
  BookOpen,
  CheckCircle2,
  KeyRound,
  Lock,
  Printer,
  QrCode,
  Shield,
  Sliders,
  Smartphone,
  UserCheck,
  Wifi,
} from 'lucide-react';

type ManualRoleTab = 'parent' | 'child' | 'troubleshooting';

interface ManualStep {
  number: string;
  title: string;
  summary: string;
  bullets: string[];
  callout?: {
    tone: 'info' | 'warning';
    title: string;
    body: string;
  };
}

const PARENT_STEPS: ManualStep[] = [
  {
    number: '01',
    title: 'Install Unified APK & Choose Parent Mode',
    summary:
      'Install the single signed familyguard-v3.1-unified-release.apk (com.familyguard.app) on Phone A.',
    bullets: [
      'Download the APK from the Unified APK tab in this console and allow "Install unknown apps" if prompted by Android.',
      'Launch FamilyGuard™ and tap Continue as Parent / Guardian.',
      'Parent Mode and Child Mode are stored in separate encrypted local vaults on the device.',
    ],
  },
  {
    number: '02',
    title: 'Complete Local Guardian Onboarding',
    summary: 'Set up your family name, parent-only PIN, first child profile, and DPDP consent.',
    bullets: [
      'Enter your Family Name (e.g., "My Family") and set a 4–6 digit Guardian PIN (kept strictly in your parent-only vault; never synced to Child phones).',
      'Enter your First Child\'s Name and choose their DPDP Age Band (Under 9, 9 to 12, 13 to 15, or 16 to 17).',
      'Check the DPDP Act 2023 Verifiable Parental Consent confirmation and tap Complete Guardian Onboarding.',
    ],
  },
  {
    number: '03',
    title: 'Sign Up or Sign In to Guardian Cloud (Pilot Invitation Code)',
    summary: 'Connect your Parent phone directly to Cloud sync with zero Web Console prerequisite.',
    bullets: [
      'Open the Devices tab → Guardian Cloud Account (Independent Parent Access).',
      'Enter your Guardian Email and Password (6+ characters).',
      'For new v3.1 pilot families, enter your single-use Pilot Invitation Code (FG31-XXXX-XXXX-XXXX) and tap Create Account. For existing accounts, tap Sign In.',
      'Click the verification link sent to your email inbox, return to FamilyGuard™, and tap I Verified · Refresh until the header shows CONNECTED.',
    ],
    callout: {
      tone: 'info',
      title: 'Where to find the Pilot Invitation Code',
      body: 'Pilot Invitation Codes are issued by the pilot administrator by running "node scripts/generate-pilot-invitations.mjs --out-dir <external-folder>" and seeding the hash-only JSON into Firestore\'s pilotInvitations collection. Existing v3.0 families and allowlisted platformAdmin/{uid} accounts leave the invite code field blank.',
    },
  },
  {
    number: '04',
    title: 'Add Children & Pair Child Phone via 15-Min QR (FGCHILD31)',
    summary: 'Generate a high-entropy 256-bit single-use QR code for each child phone.',
    bullets: [
      'Use the top Child Switcher bar to select a child or tap + Add Child to create another child profile.',
      'On the Devices tab, tap Generate 15-Min Single-Use Child Pairing QR (FGCHILD31).',
      'Scan the displayed QR code on Phone B (Child Mode), or tap Copy FGCHILD31 Token to paste it manually. Tap Cancel Session anytime to invalidate an unused QR.',
      'Once paired, monitor live connectivity, battery, enforced policy version, and the 6-State Android OS Permission Matrix under Paired Cloud Devices. You can Rename or Revoke/Unpair devices at any time.',
    ],
    callout: {
      tone: 'warning',
      title: 'Offline LAN Fallback (Same Wi-Fi Only)',
      body: '6-digit numeric cloud pairing is disabled for pilot security. If you have no internet access, scroll to Pair <Child>\'s Phone (LAN / QR) on the Devices tab to pair locally over AES-256-GCM Wi-Fi using the FG1: QR code or 6-digit offline LAN code.',
    },
  },
  {
    number: '05',
    title: 'Manage Daily Limits, Bedtime, Focus Schedules & Web Shield',
    summary: 'Configure signed ECDSA P-256 safety policies on the Home, Rules, and Requests tabs.',
    bullets: [
      'Home tab: Tap Sync Now, toggle Instant Lock / Unlock, grant +15m / +30m direct bonus time, or inspect Policy History & Rollback.',
      'Rules tab: Set Daily Screen Time Limits, Weekday/Weekend Bedtime, Focus Schedules, per-app limits or Block/Unblock toggles, and toggle the Local VPN DNS Web Shield with custom Blocked and Always Allowed domains.',
      'Tap Push Policy to Child to sign and sync changes immediately, or tap Show Signed Policy QR (FGP1) for offline QR delivery.',
      'Requests tab: Approve or reject your child\'s +15m extra-time requests in real time.',
    ],
  },
  {
    number: '06',
    title: 'One-Time Child Unlock Codes, Feedback & Privacy Controls',
    summary: 'Authorize protected actions on the Child phone without ever exposing your Guardian PIN.',
    bullets: [
      'Settings → One-Time Child Unlock Authorization: Choose a scope (Any Protected Action, Pause VPN, Stop Monitor, Unpair Child, or Switch Mode) and tap Generate 5-Min Single-Use Unlock Code (FGUNLOCK1). Works 100% offline.',
      'Settings → Feedback & Support Centre: Submit bug reports or suggestions with optional, previewed, secret-scrubbed diagnostics.',
      'Settings → Privacy Export & Data Rights: Export secret-scrubbed Privacy JSON, run verified 5-stage Family Workspace deletion, or delete your Firebase Auth account after re-authentication.',
    ],
  },
];

const CHILD_STEPS: ManualStep[] = [
  {
    number: '01',
    title: 'Install Unified APK & Choose Child Device Mode',
    summary: 'Install the same familyguard-v3.1-unified-release.apk on Phone B.',
    bullets: [
      'Install familyguard-v3.1-unified-release.apk on the child\'s Android phone.',
      'Launch FamilyGuard™ and tap Continue as Child Device.',
      'Child Mode stores zero Guardian passwords, zero Guardian Cloud tokens, and zero Guardian PIN hashes.',
    ],
  },
  {
    number: '02',
    title: 'Scan Parent\'s 15-Minute Pairing QR (FGCHILD31)',
    summary: 'Link the child device securely using an isolated single-use device identity.',
    bullets: [
      'Tap Scan Child Pairing QR (Cloud or LAN) and point the camera at the 15-minute FGCHILD31 QR code displayed on Phone A (Parent Mode).',
      'Alternatively, paste a copied FGCHILD31: (Cloud) or FG1: (offline LAN) token under Alternative: Paste 256-Bit Cloud Token and tap Claim Cloud / LAN Pairing Token.',
      'For offline local Wi-Fi pairing without internet, enter the Parent phone\'s 6-digit offline LAN code and tap Pair Offline LAN with 6-Digit Code.',
    ],
  },
  {
    number: '03',
    title: 'Grant the Required Android OS Permissions',
    summary: 'Enable Android system permissions so screen time, bedtime, and DNS web filtering stay healthy.',
    bullets: [
      'Usage Access (PACKAGE_USAGE_STATS): Measures daily screen time and per-app limits accurately.',
      'Display Over Other Apps (SYSTEM_ALERT_WINDOW): Shows the lock screen when time limits or bedtime begin.',
      'Local VPN Web Shield (BIND_VPN_SERVICE): Runs local-only DNS domain filtering on-device with zero remote VPN proxy and zero TLS decryption.',
      'Ignore Battery Optimizations & Notifications: Keeps protection running reliably in the background.',
      'Optional Device Admin / Device Owner: Hardens anti-tamper protection on dedicated child phones.',
    ],
    callout: {
      tone: 'info',
      title: 'Live Permission Health Sync',
      body: 'All 6 Android OS permission states are reported automatically to the Parent phone\'s Devices tab so parents can see immediately if any permission is revoked.',
    },
  },
  {
    number: '04',
    title: 'Daily Screen Time, Extra-Time Requests & Emergency Call',
    summary: 'Transparent limits with quick extra-time requests and uninterrupted emergency calling.',
    bullets: [
      'Open the Child Dashboard anytime to see remaining screen time, active bedtime or focus schedules, and last sync status.',
      'When an app reaches its limit, tap Ask Parent for +15 Min on the lock overlay to notify Phone A immediately, or tap Return to Home Screen.',
      'Emergency Call remains accessible directly from the lock overlay at all times.',
      'If offline, open Device Status → Scan Policy QR to apply a Parent-signed FGP1: policy QR without internet.',
    ],
  },
  {
    number: '05',
    title: 'Authorizing Protected Actions (Parent Unlock Code)',
    summary: 'Pausing VPN, stopping protection, unpairing, or switching modes requires a 5-minute Parent unlock code.',
    bullets: [
      'When attempting to Pause VPN, Stop Monitor, Unpair, or Switch Device Mode, Child Mode prompts for a single-use Parent authorization.',
      'On Phone A (Parent Mode), open Settings → One-Time Child Unlock Authorization and tap Generate 5-Min Single-Use Unlock Code (FGUNLOCK1).',
      'Scan or paste the FGUNLOCK1 code on Phone B. Each code is cryptographically verified offline via ECDSA P-256, expires in 5 minutes, and cannot be reused.',
    ],
  },
];

const TROUBLESHOOTING_ITEMS = [
  {
    question: 'Pairing QR (FGCHILD31) does not appear after tapping Generate',
    answer:
      'Confirm that Phone A shows CONNECTED in green under Guardian Cloud Account (email verified), has an active internet connection, and has a child selected in the top switcher bar. The status line directly underneath the Generate button displays exact error details if Firestore rejects the request.',
  },
  {
    question: 'Where do I get the Pilot Invitation Code during Parent registration?',
    answer:
      'New v3.1 pilot families need a single-use FG31-XXXX-XXXX-XXXX code issued by the pilot coordinator (generated via "node scripts/generate-pilot-invitations.mjs --out-dir <external-dir>" and seeded into Firestore pilotInvitations). Existing v3.0 families and allowlisted platformAdmin/{uid} users leave this field blank.',
  },
  {
    question: 'Email verification is still pending after clicking the link',
    answer:
      'Return to the Devices tab in Parent Mode and tap "I Verified · Refresh". If the link expired, tap "Resend Verification" and check your spam folder.',
  },
  {
    question: 'Parent app shows "Permissions Degraded" for the Child device',
    answer:
      'Open FamilyGuard™ on the Child phone → Device Status / Permissions and re-grant Usage Access, Display Over Other Apps, Local VPN Web Shield, and Battery Optimization exclusion, then tap Sync Now.',
  },
  {
    question: 'Phones are offline or on Wi-Fi without internet',
    answer:
      'Keep both phones on the same Wi-Fi router for automatic AES-256-GCM peer-to-peer LAN sync, or use Parent Mode → Rules → Show Signed Policy QR (FGP1) and scan it on the Child phone.',
  },
];

export const UserManualConsole: React.FC = () => {
  const [activeTab, setActiveTab] = useState<ManualRoleTab>('parent');

  const steps = activeTab === 'parent' ? PARENT_STEPS : CHILD_STEPS;

  return (
    <div className="space-y-6">
      {/* Header Banner */}
      <section className="rounded-xl border border-slate-800 bg-slate-900 p-6 flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div className="space-y-1.5">
          <div className="inline-flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-indigo-400">
            <BookOpen className="w-4 h-4" />
            <span>FamilyGuard™ v3.1 Official User Manual</span>
          </div>
          <h1 className="text-2xl font-bold tracking-tight text-white">
            Parent &amp; Child Step-by-Step Setup and Operating Guide
          </h1>
          <p className="text-sm text-slate-400 max-w-3xl">
            Complete instructions for installing the unified Android APK (<span className="font-mono text-slate-200">com.familyguard.app</span>), onboarding Parent Mode, pairing Child Mode with 15-minute single-use <span className="font-mono text-slate-200">FGCHILD31</span> QR codes, configuring rules, and managing offline unlock codes.
          </p>
        </div>

        <button
          type="button"
          onClick={() => window.print()}
          className="inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-100 text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer print:hidden"
        >
          <Printer className="w-4 h-4" />
          <span>Print / Save PDF</span>
        </button>
      </section>

      {/* Quick Architecture Highlights */}
      <section className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4 space-y-1.5">
          <div className="flex items-center gap-2 text-indigo-400 text-xs font-semibold uppercase tracking-wide">
            <Smartphone className="w-4 h-4" />
            <span>One Unified APK</span>
          </div>
          <p className="text-xs text-slate-300 leading-relaxed">
            Install the same signed APK on Phone A (Parent Mode) and Phone B (Child Mode), then pick each phone&apos;s role on first launch.
          </p>
        </div>

        <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4 space-y-1.5">
          <div className="flex items-center gap-2 text-emerald-400 text-xs font-semibold uppercase tracking-wide">
            <QrCode className="w-4 h-4" />
            <span>Zero-Credential Child Pairing</span>
          </div>
          <p className="text-xs text-slate-300 leading-relaxed">
            15-minute single-use 256-bit <span className="font-mono">FGCHILD31</span> QR codes bind Child phones without storing any Guardian email, password, or PIN hash.
          </p>
        </div>

        <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4 space-y-1.5">
          <div className="flex items-center gap-2 text-sky-400 text-xs font-semibold uppercase tracking-wide">
            <Wifi className="w-4 h-4" />
            <span>Hybrid Cloud + Offline LAN</span>
          </div>
          <p className="text-xs text-slate-300 leading-relaxed">
            Rules signed with ECDSA P-256 keys sync over Starter-Tier Cloud, local AES-256-GCM Wi-Fi LAN, or offline <span className="font-mono">FGP1</span> QR codes.
          </p>
        </div>
      </section>

      {/* Role Switcher */}
      <div className="flex flex-wrap items-center gap-2 border-b border-slate-800 pb-3 print:hidden">
        <button
          type="button"
          onClick={() => setActiveTab('parent')}
          className={`inline-flex items-center gap-2 px-4 py-2 rounded-lg text-sm font-semibold transition-colors cursor-pointer ${
            activeTab === 'parent'
              ? 'bg-indigo-600 text-white'
              : 'bg-slate-900 text-slate-300 hover:bg-slate-800 border border-slate-800'
          }`}
        >
          <UserCheck className="w-4 h-4" />
          <span>Parent / Guardian Manual (Phone A)</span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('child')}
          className={`inline-flex items-center gap-2 px-4 py-2 rounded-lg text-sm font-semibold transition-colors cursor-pointer ${
            activeTab === 'child'
              ? 'bg-indigo-600 text-white'
              : 'bg-slate-900 text-slate-300 hover:bg-slate-800 border border-slate-800'
          }`}
        >
          <Lock className="w-4 h-4" />
          <span>Child Device Manual (Phone B)</span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('troubleshooting')}
          className={`inline-flex items-center gap-2 px-4 py-2 rounded-lg text-sm font-semibold transition-colors cursor-pointer ${
            activeTab === 'troubleshooting'
              ? 'bg-indigo-600 text-white'
              : 'bg-slate-900 text-slate-300 hover:bg-slate-800 border border-slate-800'
          }`}
        >
          <AlertCircle className="w-4 h-4" />
          <span>Troubleshooting &amp; FAQ</span>
        </button>
      </div>

      {/* Manual Steps Content */}
      {activeTab !== 'troubleshooting' ? (
        <div className="space-y-4">
          {steps.map((step) => (
            <article
              key={`${activeTab}-${step.number}`}
              className="rounded-xl border border-slate-800 bg-slate-900 p-5 space-y-3"
            >
              <div className="flex items-start gap-4">
                <div className="w-10 h-10 rounded-lg bg-indigo-600/20 border border-indigo-500/30 text-indigo-300 font-mono text-sm font-bold flex items-center justify-center shrink-0">
                  {step.number}
                </div>
                <div className="space-y-1 flex-1">
                  <h2 className="text-base font-bold text-white">{step.title}</h2>
                  <p className="text-xs text-slate-400">{step.summary}</p>
                </div>
              </div>

              <ul className="space-y-2 pl-14">
                {step.bullets.map((item, idx) => (
                  <li key={idx} className="flex items-start gap-2 text-sm text-slate-200 leading-relaxed">
                    <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0 mt-1" />
                    <span>{item}</span>
                  </li>
                ))}
              </ul>

              {step.callout && (
                <div
                  className={`ml-14 rounded-lg border p-3.5 text-xs leading-relaxed ${
                    step.callout.tone === 'warning'
                      ? 'bg-amber-950/30 border-amber-800/60 text-amber-200'
                      : 'bg-indigo-950/40 border-indigo-800/60 text-indigo-200'
                  }`}
                >
                  <div className="font-semibold flex items-center gap-1.5 mb-1">
                    {step.callout.tone === 'warning' ? (
                      <Shield className="w-3.5 h-3.5" />
                    ) : (
                      <KeyRound className="w-3.5 h-3.5" />
                    )}
                    <span>{step.callout.title}</span>
                  </div>
                  <p className="opacity-90">{step.callout.body}</p>
                </div>
              )}
            </article>
          ))}
        </div>
      ) : (
        <div className="space-y-3">
          {TROUBLESHOOTING_ITEMS.map((item, idx) => (
            <div
              key={idx}
              className="rounded-xl border border-slate-800 bg-slate-900 p-5 space-y-2"
            >
              <div className="flex items-start gap-2.5">
                <Sliders className="w-4 h-4 text-indigo-400 shrink-0 mt-0.5" />
                <h2 className="text-sm font-bold text-white">{item.question}</h2>
              </div>
              <p className="text-sm text-slate-300 leading-relaxed pl-6">{item.answer}</p>
            </div>
          ))}
        </div>
      )}
    </div>
  );
};
