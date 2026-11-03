import React, { useState } from 'react';
import {
  Shield,
  Clock,
  HelpCircle,
  Info,
  Lock,
  ArrowRight,
  AlertTriangle,
  CheckCircle2,
  XCircle,
  RefreshCw,
  Send,
  ExternalLink
} from 'lucide-react';

export function ChildAppShell() {
  const [activeScreen, setActiveScreen] = useState<'status' | 'usage' | 'lock_splash' | 'request_time' | 'help' | 'privacy'>('status');
  const [requestedMinutes, setRequestedMinutes] = useState<number>(15);
  const [requestReason, setRequestReason] = useState<string>('');
  const [requestSubmitted, setRequestSubmitted] = useState<boolean>(false);

  return (
    <div className="flex flex-col lg:flex-row gap-6">
      {/* Phone Simulator Frame */}
      <div className="w-full max-w-sm mx-auto bg-slate-900 border-4 border-slate-700 rounded-[38px] shadow-2xl overflow-hidden flex flex-col h-[740px] relative text-slate-900 font-sans">
        {/* Android Status Bar */}
        <div className="bg-[#173B70] px-6 pt-3 pb-2 text-white flex items-center justify-between text-[11px] font-mono select-none">
          <span>09:41</span>
          <div className="flex items-center gap-1.5">
            <span className="text-[10px]">5G</span>
            <span>100%</span>
          </div>
        </div>

        {/* Top Bar (Section 5.1) */}
        <div className="bg-[#173B70] text-white px-4 py-3 flex items-center justify-between shadow-md">
          <div className="flex items-center gap-2">
            <Shield className="w-4 h-4 text-emerald-400" />
            <span className="text-sm font-bold tracking-tight">FamilyGuard Companion</span>
          </div>
          <span className="px-1.5 py-0.5 text-[9px] font-bold rounded bg-amber-400 text-slate-950 uppercase tracking-wider">
            MOCK
          </span>
        </div>

        {/* Scrollable Screen Content */}
        <div className="flex-1 bg-[#F2F6FC] overflow-y-auto p-4 space-y-3.5 text-xs text-[#172B4D]">
          {/* Transparent Child Notice Banner */}
          <div className="p-2.5 bg-blue-50 border border-blue-200 rounded-xl text-[11px] text-blue-900 flex items-start gap-2">
            <Info className="w-3.5 h-3.5 text-blue-600 shrink-0 mt-0.5" />
            <span>
              <strong>Transparent Protection:</strong> Your parent sets rules to keep you safe online. We never read your private messages or photos.
            </span>
          </div>

          {activeScreen === 'status' && (
            <div className="space-y-3">
              {/* C04 Device Status Card */}
              <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <span className="w-2.5 h-2.5 rounded-full bg-emerald-500 animate-pulse" />
                    <span className="font-bold text-sm text-[#173B70]">Connected & Protected</span>
                  </div>
                  <span className="px-2 py-0.5 text-[10px] font-bold rounded-md bg-[#ECFDF3] text-[#027A48]">
                    Active v14
                  </span>
                </div>
                <div className="text-[11px] text-slate-500 space-y-1">
                  <div>Device: Samsung Galaxy A54 (Child Mode)</div>
                  <div>Last Synchronized: Just now</div>
                </div>
              </div>

              {/* Quick Screen Time Widget */}
              <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                <div className="flex items-center justify-between font-semibold text-xs">
                  <span className="text-[#173B70]">Screen Time Today</span>
                  <span className="text-emerald-700 font-bold">45m Remaining</span>
                </div>
                <div className="w-full bg-slate-100 rounded-full h-2.5 overflow-hidden">
                  <div className="bg-[#2878D0] h-full rounded-full" style={{ width: '75%' }} />
                </div>
                <div className="text-[10px] text-slate-400 flex items-center justify-between">
                  <span>Used: 2h 15m</span>
                  <span>Daily Cap: 3h 00m</span>
                </div>
              </div>

              {/* Quick Action Buttons */}
              <div className="grid grid-cols-2 gap-2">
                <button
                  onClick={() => setActiveScreen('usage')}
                  className="p-3 bg-white rounded-xl border border-slate-200 text-left font-semibold text-[#173B70] shadow-sm hover:border-indigo-400"
                >
                  Today's Apps (C05)
                  <span className="block text-[10px] text-slate-400 font-normal">View usage minutes</span>
                </button>
                <button
                  onClick={() => setActiveScreen('request_time')}
                  className="p-3 bg-white rounded-xl border border-slate-200 text-left font-semibold text-[#173B70] shadow-sm hover:border-indigo-400"
                >
                  Extra Time (C07)
                  <span className="block text-[10px] text-slate-400 font-normal">Ask for 15-60 min</span>
                </button>
              </div>

              {/* Simulation Triggers for Lock Splash */}
              <div className="p-3.5 bg-slate-100 rounded-2xl border border-slate-200 space-y-2">
                <span className="font-bold text-[11px] text-slate-700 block">Test Policy Splash Interceptors:</span>
                <div className="flex gap-2">
                  <button
                    onClick={() => setActiveScreen('lock_splash')}
                    className="flex-1 py-1.5 bg-rose-600 text-white font-semibold rounded-lg text-[10px]"
                  >
                    App Limit Reached (C06)
                  </button>
                </div>
              </div>
            </div>
          )}

          {activeScreen === 'usage' && (
            <div className="space-y-3">
              <div className="flex items-center justify-between">
                <span className="font-bold text-xs text-[#173B70]">Today's Usage (C05)</span>
                <span className="text-[10px] text-slate-400 font-mono">Reset: 00:00 Local</span>
              </div>

              <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-3">
                {[
                  { name: 'YouTube', time: '55m', limit: '60m limit', pct: '92%' },
                  { name: 'Chrome Browser', time: '40m', limit: '45m limit', pct: '88%' },
                  { name: 'Roblox', time: '30m', limit: '30m limit (Locked)', pct: '100%', locked: true },
                ].map((app, i) => (
                  <div key={i} className="space-y-1 py-1 border-b border-slate-100 last:border-none">
                    <div className="flex items-center justify-between font-semibold">
                      <span className={app.locked ? 'text-rose-600' : 'text-[#172B4D]'}>{app.name}</span>
                      <span className="font-mono text-slate-700">{app.time}</span>
                    </div>
                    <div className="w-full bg-slate-100 rounded-full h-1.5 overflow-hidden">
                      <div
                        className={`h-full rounded-full ${app.locked ? 'bg-rose-500' : 'bg-[#2878D0]'}`}
                        style={{ width: app.pct }}
                      />
                    </div>
                    <div className="text-[10px] text-slate-400 flex items-center justify-between">
                      <span>{app.limit}</span>
                      {app.locked && (
                        <button
                          onClick={() => setActiveScreen('request_time')}
                          className="text-[#2878D0] font-semibold underline"
                        >
                          Request Extra Time
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {activeScreen === 'lock_splash' && (
            <div className="p-4 bg-white rounded-2xl border border-rose-200 shadow-md space-y-3 text-center py-6">
              <div className="w-12 h-12 rounded-full bg-rose-100 text-rose-600 flex items-center justify-center mx-auto">
                <Lock className="w-6 h-6" />
              </div>
              <div className="font-bold text-sm text-[#173B70]">Daily Limit Reached (C06)</div>
              <p className="text-[11px] text-slate-600 leading-relaxed max-w-xs mx-auto">
                You have reached your 30-minute daily limit for <strong>Roblox</strong>. The limit resets at midnight.
              </p>

              <div className="pt-2 flex flex-col gap-2 max-w-xs mx-auto">
                <button
                  onClick={() => setActiveScreen('request_time')}
                  className="w-full py-2.5 bg-[#2878D0] text-white font-semibold rounded-xl text-xs"
                >
                  Request Extra Time
                </button>
                <button
                  onClick={() => setActiveScreen('status')}
                  className="w-full py-2 border border-slate-300 rounded-xl text-slate-700 text-xs font-semibold"
                >
                  Return to Home
                </button>
              </div>
            </div>
          )}

          {activeScreen === 'request_time' && (
            <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-3">
              <div className="font-bold text-sm text-[#173B70]">Request Extra Time (C07)</div>
              <p className="text-[11px] text-slate-500">
                Ask your parent for additional minutes on <strong>Roblox</strong>.
              </p>

              <div className="space-y-1.5">
                <span className="font-semibold text-[11px] text-[#172B4D] block">Duration:</span>
                <div className="grid grid-cols-3 gap-2">
                  {[15, 30, 60].map((mins) => (
                    <button
                      key={mins}
                      onClick={() => setRequestedMinutes(mins)}
                      className={`py-2 rounded-xl font-semibold text-xs transition-all ${
                        requestedMinutes === mins
                          ? 'bg-[#2878D0] text-white'
                          : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                      }`}
                    >
                      +{mins} min
                    </button>
                  ))}
                </div>
              </div>

              <div className="space-y-1">
                <span className="font-semibold text-[11px] text-[#172B4D] block">Optional Reason:</span>
                <input
                  type="text"
                  placeholder="e.g. Finishing a quest with classmates"
                  value={requestReason}
                  onChange={(e) => setRequestReason(e.target.value)}
                  className="w-full p-2.5 bg-slate-50 border border-slate-200 rounded-xl text-xs text-[#172B4D] focus:outline-none focus:border-[#2878D0]"
                />
              </div>

              {requestSubmitted ? (
                <div className="p-3 bg-emerald-50 border border-emerald-200 rounded-xl text-emerald-800 text-[11px] flex items-center gap-2">
                  <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
                  <span>Request sent to parent! Awaiting response (C08).</span>
                </div>
              ) : (
                <button
                  onClick={() => setRequestSubmitted(true)}
                  className="w-full py-2.5 bg-[#2878D0] text-white font-semibold rounded-xl text-xs flex items-center justify-center gap-1.5 shadow-md"
                >
                  <Send className="w-3.5 h-3.5" /> Send Request to Parent
                </button>
              )}
            </div>
          )}

          {activeScreen === 'help' && (
            <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-3">
              <div className="font-bold text-sm text-[#173B70]">Help & Support (C10)</div>
              <div className="space-y-2 text-[11px]">
                <div className="p-2.5 bg-slate-50 rounded-xl border border-slate-100">
                  <div className="font-semibold text-[#173B70]">Is my phone blocked?</div>
                  <p className="text-slate-500 mt-0.5">Emergency calls and educational apps remain available according to family rules.</p>
                </div>
                <div className="p-2.5 bg-slate-50 rounded-xl border border-slate-100">
                  <div className="font-semibold text-[#173B70]">Connection problem?</div>
                  <p className="text-slate-500 mt-0.5">Check if Wi-Fi or mobile data is turned on. The app syncs automatically.</p>
                </div>
              </div>
            </div>
          )}

          {activeScreen === 'privacy' && (
            <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-3">
              <div className="font-bold text-sm text-[#173B70]">Privacy Information (C11)</div>
              <p className="text-[11px] text-slate-600 leading-relaxed">
                FamilyGuard is committed to your privacy. Here is what is and is not collected:
              </p>
              <div className="space-y-1.5 text-[11px]">
                <div className="flex items-center gap-2 text-emerald-700">
                  <CheckCircle2 className="w-3.5 h-3.5 shrink-0" />
                  <span>Only app time and website names are checked</span>
                </div>
                <div className="flex items-center gap-2 text-rose-700">
                  <XCircle className="w-3.5 h-3.5 shrink-0" />
                  <span>NO messages, chats, passwords, or photos</span>
                </div>
              </div>
            </div>
          )}
        </div>

        {/* 4-Destination Bottom Navigation */}
        <div className="bg-white border-t border-slate-200 px-2 py-2 flex items-center justify-around select-none">
          {[
            { id: 'status', label: 'Status', icon: Shield, code: 'C04' },
            { id: 'usage', label: 'Usage', icon: Clock, code: 'C05' },
            { id: 'help', label: 'Help', icon: HelpCircle, code: 'C10' },
            { id: 'privacy', label: 'Privacy', icon: Info, code: 'C11' },
          ].map((item) => {
            const Icon = item.icon;
            const isSelected = activeScreen === item.id;
            return (
              <button
                key={item.id}
                onClick={() => {
                  setActiveScreen(item.id as any);
                  setRequestSubmitted(false);
                }}
                className={`flex flex-col items-center gap-1 py-1 px-3 rounded-xl transition-all ${
                  isSelected ? 'text-[#2878D0]' : 'text-[#667085] hover:text-slate-800'
                }`}
              >
                <Icon className="w-4 h-4" />
                <span className="text-[10px] font-semibold">{item.label}</span>
              </button>
            );
          })}
        </div>
      </div>

      {/* Screen Controls & Testing Controls Panel */}
      <div className="flex-1 space-y-4">
        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-bold text-white flex items-center gap-2">
              <Shield className="w-4 h-4 text-emerald-400" /> Child App Shell Inspector (11 Screens)
            </h3>
            <span className="text-xs px-2 py-0.5 rounded bg-emerald-500/20 text-emerald-300 font-mono">
              Transparent / Non-Covert
            </span>
          </div>
          <p className="text-xs text-slate-300 leading-relaxed">
            The Child Application emphasizes transparent digital wellness. Zero covert monitoring, zero keystroke logging.
            Test child controls and dialog interactions below:
          </p>

          <div className="flex flex-wrap gap-2 pt-1">
            {[
              { id: 'status', label: 'C04 Device Status' },
              { id: 'usage', label: 'C05 Today’s Usage' },
              { id: 'lock_splash', label: 'C06 App Limit Lock' },
              { id: 'request_time', label: 'C07 Request Time' },
              { id: 'help', label: 'C10 Help & Support' },
              { id: 'privacy', label: 'C11 Privacy Info' },
            ].map((sc) => (
              <button
                key={sc.id}
                onClick={() => {
                  setActiveScreen(sc.id as any);
                  setRequestSubmitted(false);
                }}
                className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-all ${
                  activeScreen === sc.id
                    ? 'bg-emerald-600 text-white shadow'
                    : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                }`}
              >
                {sc.label}
              </button>
            ))}
          </div>
        </div>

        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-2">
          <h4 className="text-xs font-bold text-slate-300 uppercase tracking-wider">
            Child Screen Contract Alignment
          </h4>
          <div className="text-xs text-slate-300 space-y-1.5 font-mono">
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Active View:</span>
              <span className="text-white font-bold">{activeScreen.toUpperCase()}</span>
            </div>
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Privacy Standard:</span>
              <span className="text-emerald-400 font-bold">DPDP Act Verifiable Disclosure</span>
            </div>
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Data Source:</span>
              <span className="text-amber-400 font-bold">MockChildRepository (Isolated)</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
