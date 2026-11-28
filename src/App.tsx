/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Streamlined Zero-Mock Companion Web Console & Support Triage Shell.
 */
import React, { useEffect, useState } from 'react';
import { User, onAuthStateChanged } from 'firebase/auth';
import { doc, getDoc } from 'firebase/firestore';
import { Download, Shield, X } from 'lucide-react';
import {
  PlatformAdminRole,
  auth,
  db,
  resolveVerifiedPlatformAdminRole,
} from './firebase';
import { LiveCloudFamilyConsole } from './components/LiveCloudFamilyConsole';
import { MobileApkDownloadsConsole } from './components/MobileApkDownloadsConsole';
import { SupportTriageConsole } from './components/SupportTriageConsole';
import { UserManualConsole } from './components/UserManualConsole';
import { ErrorBoundary } from './components/ErrorBoundary';

type ConsoleView = 'live_cloud' | 'mobile_apks' | 'user_manual' | 'support_triage';

export default function App() {
  const [activeView, setActiveView] = useState<ConsoleView>('live_cloud');
  const [authUser, setAuthUser] = useState<User | null>(null);
  const [platformAdminRole, setPlatformAdminRole] = useState<PlatformAdminRole | null>(null);
  const isPlatformAdmin = platformAdminRole !== null;
  const [showLegalModal, setShowLegalModal] = useState(false);

  useEffect(() => {
    const unsub = onAuthStateChanged(auth, async (nextUser) => {
      setAuthUser(nextUser);
      if (!nextUser || !nextUser.emailVerified) {
        setPlatformAdminRole(null);
        return;
      }

      try {
        // Phase 9: Strict UID-only allowlist check (zero hardcoded email bypass)
        const snap = await getDoc(doc(db, 'platformAdmin', nextUser.uid));
        const role = snap.exists()
          ? resolveVerifiedPlatformAdminRole(snap.data() as Record<string, unknown>)
          : null;
        setPlatformAdminRole(role);
      } catch {
        setPlatformAdminRole(null);
      }
    });
    return () => unsub();
  }, []);

  useEffect(() => {
    if (!isPlatformAdmin && activeView === 'support_triage') {
      setActiveView('live_cloud');
    }
  }, [isPlatformAdmin, activeView]);

  const navItems: Array<{ id: ConsoleView; label: string }> = [
    { id: 'live_cloud', label: 'Live Cloud Console' },
    { id: 'mobile_apks', label: 'Unified APK' },
    { id: 'user_manual', label: 'User Manual' },
    ...(isPlatformAdmin ? [{ id: 'support_triage' as const, label: 'Support Triage' }] : []),
  ];

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col font-sans selection:bg-indigo-600 selection:text-white">
      {/* Strict 3-Zone Single-Row SaaS Top Bar */}
      <header className="border-b border-slate-800 bg-slate-900/95 backdrop-blur-md sticky top-0 z-40">
        <div className="max-w-7xl mx-auto px-6 h-16 flex items-center justify-between gap-8">
          {/* Zone 1: Single-line brand wordmark */}
          <button
            type="button"
            onClick={() => setActiveView('live_cloud')}
            className="text-lg font-bold tracking-tight text-white whitespace-nowrap shrink-0 cursor-pointer hover:text-indigo-200 transition-colors"
          >
            FamilyGuard™
          </button>

          {/* Zone 2: Concise single-line navigation links */}
          <nav
            aria-label="Primary navigation"
            className="flex items-center gap-6 overflow-x-auto scrollbar-none"
          >
            {navItems.map((item) => {
              const active = activeView === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setActiveView(item.id)}
                  className={`py-1 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer border-b-2 ${
                    active
                      ? 'text-white border-indigo-500'
                      : 'text-slate-400 border-transparent hover:text-slate-200 hover:border-slate-700'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          {/* Zone 3: Single primary action */}
          <div className="flex items-center shrink-0">
            <button
              type="button"
              onClick={() => setActiveView('mobile_apks')}
              className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Get Android APK</span>
            </button>
          </div>
        </div>
      </header>

      {/* Main Content Workspace */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-6 py-8">
        {activeView === 'live_cloud' && (
          <ErrorBoundary>
            <LiveCloudFamilyConsole />
          </ErrorBoundary>
        )}

        {activeView === 'mobile_apks' && <MobileApkDownloadsConsole />}

        {activeView === 'user_manual' && <UserManualConsole />}

        {activeView === 'support_triage' && (
          <ErrorBoundary>
            <SupportTriageConsole
              user={authUser}
              isPlatformAdmin={isPlatformAdmin}
              adminRole={platformAdminRole}
            />
          </ErrorBoundary>
        )}
      </main>

      {/* Quiet Footer */}
      <footer className="border-t border-slate-800/80 bg-slate-950">
        <div className="max-w-7xl mx-auto px-6 py-5 flex flex-wrap items-center justify-between gap-4 text-xs text-slate-500">
          <div className="flex flex-wrap items-center gap-2">
            <span>Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.</span>
            <span aria-hidden="true">·</span>
            <span>FamilyGuard™ v3.1</span>
          </div>
          <button
            type="button"
            onClick={() => setShowLegalModal(true)}
            className="text-slate-400 hover:text-white transition-colors whitespace-nowrap cursor-pointer"
          >
            About &amp; Legal Notice
          </button>
        </div>
      </footer>

      {/* IP & Legal Notice Modal */}
      {showLegalModal && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-slate-800 pb-3">
              <div className="flex items-center gap-2 text-sm font-bold text-white">
                <Shield className="w-4 h-4 text-indigo-400" />
                <span>About FamilyGuard™ v3.1 &amp; Legal Notice</span>
              </div>
              <button
                type="button"
                onClick={() => setShowLegalModal(false)}
                className="text-slate-400 hover:text-white cursor-pointer"
                aria-label="Close legal notice"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="space-y-3 text-xs text-slate-300 leading-relaxed">
              <p className="font-semibold text-white">
                Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
              </p>
              <p>
                FamilyGuard™ is a proprietary multi-family parental supervision platform authored and owned by Gunjan Bhatjiwale. The unregistered trademark symbol (™) is used exclusively.
              </p>
              <p className="text-slate-400">
                Zero-Cost Firebase Starter Tier architecture: all multi-tenant family boundaries, single-use pilot invitation claims, isolated child device bindings, and audited support triage are enforced by Cloud Firestore Security Rules without paid server infrastructure.
              </p>
            </div>
            <div className="flex justify-end pt-2">
              <button
                type="button"
                onClick={() => setShowLegalModal(false)}
                className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-white text-xs font-semibold cursor-pointer"
              >
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
