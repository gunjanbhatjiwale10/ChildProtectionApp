import React, { useState } from 'react';
import {
  Home,
  Smartphone,
  ShieldAlert,
  Bell,
  Settings,
  ArrowLeft,
  RefreshCw,
  Clock,
  CheckCircle2,
  AlertTriangle,
  Plus,
  Search,
  Filter,
  ExternalLink,
  Lock,
  ChevronRight,
  Eye,
  AlertCircle
} from 'lucide-react';

export type ParentNavTab = 'home' | 'devices' | 'rules' | 'requests' | 'settings';
export type ScreenState = 'data' | 'loading' | 'empty' | 'error';

export function ParentAppShell() {
  const [activeTab, setActiveTab] = useState<ParentNavTab>('home');
  const [screenState, setScreenState] = useState<ScreenState>('data');
  const [selectedChild, setSelectedChild] = useState<'Aarav' | 'Ananya'>('Aarav');
  const [activeSubScreen, setActiveSubScreen] = useState<string>('default');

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

        {/* Top App Bar (Section 2.3) */}
        <div className="bg-[#173B70] text-white px-4 py-3 flex items-center justify-between shadow-md">
          <div className="flex items-center gap-2.5">
            {activeSubScreen !== 'default' && (
              <button
                onClick={() => setActiveSubScreen('default')}
                className="p-1 hover:bg-white/10 rounded-full transition-colors"
                aria-label="Back"
              >
                <ArrowLeft className="w-4 h-4 text-white" />
              </button>
            )}
            <div>
              <div className="text-sm font-bold tracking-tight">FamilyGuard</div>
              <div className="text-[10px] text-blue-200 font-medium">Child: {selectedChild} (Age 11)</div>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <span className="px-1.5 py-0.5 text-[9px] font-bold rounded bg-amber-400 text-slate-950 uppercase tracking-wider">
              MOCK
            </span>
            <button
              onClick={() => setActiveSubScreen('notifications')}
              className="p-1.5 hover:bg-white/10 rounded-full text-white relative"
              aria-label="Notifications"
            >
              <Bell className="w-4 h-4" />
              <span className="absolute top-1 right-1 w-2 h-2 rounded-full bg-rose-400" />
            </button>
          </div>
        </div>

        {/* Scrollable Screen Content Area */}
        <div className="flex-1 bg-[#F2F6FC] overflow-y-auto p-4 space-y-3.5 text-xs text-[#172B4D]">
          {/* MOCK DATA DISCLAIMER BANNER */}
          <div className="p-2.5 bg-amber-50 border border-amber-300 rounded-xl text-[11px] text-amber-900 flex items-center gap-2">
            <AlertTriangle className="w-3.5 h-3.5 text-amber-600 shrink-0" />
            <span>
              <strong>Milestone 1 Preview:</strong> Data below is isolated mock data for UI testing. Zero device enforcement claimed.
            </span>
          </div>

          {/* STATE RENDERING */}
          {screenState === 'loading' ? (
            <div className="space-y-3 animate-pulse">
              <div className="h-28 bg-slate-200 rounded-2xl" />
              <div className="h-20 bg-slate-200 rounded-xl" />
              <div className="h-36 bg-slate-200 rounded-2xl" />
            </div>
          ) : screenState === 'empty' ? (
            <div className="py-16 text-center space-y-3">
              <Smartphone className="w-10 h-10 text-slate-400 mx-auto" />
              <div className="font-bold text-sm text-[#173B70]">No Devices Enrolled</div>
              <p className="text-slate-500 max-w-xs mx-auto text-[11px]">
                Pair your child's Android phone using a one-time short-lived QR code to activate family safety rules.
              </p>
              <button className="px-4 py-2.5 bg-[#2878D0] text-white font-semibold rounded-xl shadow-md text-xs">
                Pair Child Device (P06)
              </button>
            </div>
          ) : screenState === 'error' ? (
            <div className="p-4 bg-[#FDE8E8] border border-[#F8B4B4] rounded-2xl text-[#9B1C1C] space-y-2">
              <div className="font-bold text-sm flex items-center gap-1.5">
                <AlertCircle className="w-4 h-4" /> Network Sync Failed
              </div>
              <p className="text-[11px] leading-relaxed">
                Could not synchronize latest policy updates with the cloud backend. Device cache remains operational.
              </p>
              <div className="flex items-center gap-2 pt-2">
                <button
                  onClick={() => setScreenState('data')}
                  className="px-3 py-1.5 bg-[#9B1C1C] text-white rounded-lg font-semibold text-[11px]"
                >
                  Retry Connection
                </button>
                <button className="px-3 py-1.5 border border-[#9B1C1C] rounded-lg font-semibold text-[11px]">
                  View Diagnostics
                </button>
              </div>
            </div>
          ) : (
            /* DATA STATE */
            <>
              {activeTab === 'home' && (
                <div className="space-y-3">
                  {/* P09 Dashboard Device Summary Card */}
                  <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                    <div className="flex items-center justify-between">
                      <div className="flex items-center gap-2">
                        <span className="w-2.5 h-2.5 rounded-full bg-emerald-500" />
                        <span className="font-bold text-sm text-[#173B70]">Samsung Galaxy A54</span>
                      </div>
                      <span className="px-2 py-0.5 text-[10px] font-bold rounded-md bg-[#ECFDF3] text-[#027A48] border border-emerald-200">
                        Enforced
                      </span>
                    </div>
                    <div className="text-[11px] text-slate-500 flex items-center justify-between">
                      <span>Standard Companion Mode</span>
                      <span>Synced 2m ago</span>
                    </div>
                  </div>

                  {/* Today's Screen-Time Progress Card */}
                  <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                    <div className="flex items-center justify-between font-semibold text-xs">
                      <span className="text-[#173B70]">Today's Screen Time</span>
                      <span className="text-slate-500 font-mono">2h 15m / 3h 00m</span>
                    </div>
                    <div className="w-full bg-slate-100 rounded-full h-2.5 overflow-hidden">
                      <div className="bg-[#2878D0] h-full rounded-full" style={{ width: '75%' }} />
                    </div>
                    <div className="flex items-center justify-between text-[10px] text-slate-400">
                      <span>Reset: Midnight (Local Time)</span>
                      <span className="font-semibold text-emerald-600">45m Remaining</span>
                    </div>
                  </div>

                  {/* Top Applications */}
                  <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2.5">
                    <div className="flex items-center justify-between">
                      <span className="font-bold text-xs text-[#173B70]">Top Applications Today</span>
                      <button className="text-[11px] text-[#2878D0] font-semibold">View All (P13)</button>
                    </div>

                    {[
                      { name: 'YouTube', category: 'Entertainment', time: '55m', status: 'Enforced' },
                      { name: 'Chrome Browser', category: 'Browser', time: '40m', status: 'Enforced' },
                      { name: 'Roblox', category: 'Games', time: '30m', status: 'Pending' },
                    ].map((app, idx) => (
                      <div key={idx} className="flex items-center justify-between py-1 border-b border-slate-100 last:border-none">
                        <div>
                          <div className="font-semibold text-[#172B4D]">{app.name}</div>
                          <div className="text-[10px] text-slate-400">{app.category}</div>
                        </div>
                        <div className="text-right">
                          <div className="font-mono font-bold text-slate-700">{app.time}</div>
                          <span
                            className={`text-[9px] font-bold px-1.5 py-0.2 rounded ${
                              app.status === 'Enforced'
                                ? 'bg-[#ECFDF3] text-[#027A48]'
                                : 'bg-[#FEF0C7] text-[#93370D]'
                            }`}
                          >
                            {app.status}
                          </span>
                        </div>
                      </div>
                    ))}
                  </div>

                  {/* Web Protection Status Card */}
                  <div className="p-4 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                    <div className="flex items-center justify-between">
                      <span className="font-bold text-xs text-[#173B70]">Web Protection (P22)</span>
                      <span className="px-2 py-0.5 text-[10px] font-bold rounded-md bg-[#EFF8FF] text-[#175CD3] border border-blue-200">
                        Acknowledged
                      </span>
                    </div>
                    <p className="text-[11px] text-slate-600 leading-relaxed">
                      Default-Deny educational allowlist active. Adult content overrides enforced.
                    </p>
                  </div>
                </div>
              )}

              {activeTab === 'devices' && (
                <div className="space-y-3">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-xs text-[#173B70]">Enrolled Devices (P10)</span>
                    <button className="px-2.5 py-1 bg-[#2878D0] text-white rounded-lg font-semibold text-[11px] flex items-center gap-1">
                      <Plus className="w-3 h-3" /> Add Device
                    </button>
                  </div>

                  {[
                    {
                      name: "Aarav's Phone",
                      model: 'Samsung Galaxy A54',
                      os: 'Android 14 (API 34)',
                      mode: 'Standard Companion Mode',
                      status: 'Healthy',
                      sync: '2m ago'
                    },
                    {
                      name: "Ananya's Tablet",
                      model: 'Lenovo Tab M10',
                      os: 'Android 12 (API 31)',
                      mode: 'Managed Mode (Device Owner)',
                      status: 'Degraded',
                      sync: '4h ago'
                    }
                  ].map((dev, i) => (
                    <div key={i} className="p-3.5 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                      <div className="flex items-center justify-between">
                        <span className="font-bold text-sm text-[#173B70]">{dev.name}</span>
                        <span
                          className={`px-2 py-0.5 text-[10px] font-bold rounded-md ${
                            dev.status === 'Healthy'
                              ? 'bg-[#ECFDF3] text-[#027A48]'
                              : 'bg-[#FFF0D8] text-[#8C4A00]'
                          }`}
                        >
                          {dev.status}
                        </span>
                      </div>
                      <div className="text-[11px] text-slate-500">
                        <div>{dev.model} • {dev.os}</div>
                        <div className="text-indigo-600 font-medium">{dev.mode}</div>
                      </div>
                      <div className="pt-2 border-t border-slate-100 flex items-center justify-between text-[11px]">
                        <span className="text-slate-400">Last sync: {dev.sync}</span>
                        <span className="text-[#2878D0] font-semibold flex items-center gap-0.5">
                          Manage (P11) <ChevronRight className="w-3 h-3" />
                        </span>
                      </div>
                    </div>
                  ))}
                </div>
              )}

              {activeTab === 'rules' && (
                <div className="space-y-3">
                  <div className="font-bold text-xs text-[#173B70]">App & Web Rules (P17-P27)</div>
                  <div className="grid grid-cols-2 gap-2 text-center font-semibold text-xs">
                    <button className="p-3 bg-white rounded-xl border border-slate-200 shadow-sm text-[#173B70] hover:border-indigo-400">
                      App Rules (P17)
                      <span className="block text-[10px] text-slate-400 font-normal mt-0.5">Limits & Schedules</span>
                    </button>
                    <button className="p-3 bg-white rounded-xl border border-slate-200 shadow-sm text-[#173B70] hover:border-indigo-400">
                      Web Filter (P22)
                      <span className="block text-[10px] text-slate-400 font-normal mt-0.5">Allowlist & Blocks</span>
                    </button>
                  </div>

                  <div className="p-3.5 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                    <span className="font-bold text-xs text-[#173B70] block">Active Rule Policy v14</span>
                    <div className="text-[11px] text-slate-600 space-y-1">
                      <div className="flex justify-between py-0.5 border-b border-slate-100">
                        <span>Daily Limit:</span>
                        <span className="font-semibold text-slate-800">3h 00m Total</span>
                      </div>
                      <div className="flex justify-between py-0.5 border-b border-slate-100">
                        <span>Bedtime Schedule:</span>
                        <span className="font-semibold text-slate-800">21:00 - 07:00</span>
                      </div>
                      <div className="flex justify-between py-0.5">
                        <span>Web Allowlist:</span>
                        <span className="font-semibold text-slate-800">14 Approved Domains</span>
                      </div>
                    </div>
                  </div>
                </div>
              )}

              {activeTab === 'requests' && (
                <div className="space-y-3">
                  <div className="font-bold text-xs text-[#173B70]">Pending Requests (P28)</div>
                  {[
                    { app: 'Roblox (Games)', requested: '+30 minutes', child: 'Aarav', time: '10:32 AM', reason: 'Playing with school friends' },
                    { app: 'YouTube', requested: '+15 minutes', child: 'Aarav', time: '09:55 AM', reason: 'Finishing history tutorial' }
                  ].map((req, i) => (
                    <div key={i} className="p-3.5 bg-white rounded-2xl border border-slate-200 shadow-sm space-y-2">
                      <div className="flex items-center justify-between">
                        <span className="font-bold text-sm text-[#173B70]">{req.app}</span>
                        <span className="font-mono font-bold text-indigo-600 text-xs">{req.requested}</span>
                      </div>
                      <p className="text-[11px] text-slate-600 italic">"{req.reason}"</p>
                      <div className="flex items-center justify-between pt-2 border-t border-slate-100">
                        <span className="text-[10px] text-slate-400">{req.time}</span>
                        <div className="flex items-center gap-1.5">
                          <button className="px-2.5 py-1 rounded-lg border border-slate-300 font-semibold text-[11px] text-slate-700">
                            Deny
                          </button>
                          <button className="px-2.5 py-1 rounded-lg bg-[#2878D0] text-white font-semibold text-[11px]">
                            Approve (P30)
                          </button>
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              )}

              {activeTab === 'settings' && (
                <div className="space-y-2">
                  <div className="font-bold text-xs text-[#173B70] mb-2">Settings & Governance (P32-P38)</div>
                  {[
                    { title: 'Notifications & Quiet Hours', code: 'P32' },
                    { title: 'Family Members & Roles', code: 'P33' },
                    { title: 'DPDP Privacy & Consent Records', code: 'P34' },
                    { title: 'Security & Active Sessions', code: 'P35' },
                    { title: 'Subscription & Entitlements', code: 'P36' },
                    { title: 'Audit Ledger', code: 'P37' },
                    { title: 'Account & Data Deletion', code: 'P38', danger: true },
                  ].map((item, i) => (
                    <div
                      key={i}
                      className="p-3 bg-white rounded-xl border border-slate-200 flex items-center justify-between text-xs font-semibold cursor-pointer hover:bg-slate-50 transition-colors"
                    >
                      <span className={item.danger ? 'text-rose-600' : 'text-[#172B4D]'}>{item.title}</span>
                      <span className="font-mono text-[10px] text-slate-400">{item.code}</span>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
        </div>

        {/* 5-Destination Persistent Bottom Navigation (Section 4.1) */}
        <div className="bg-white border-t border-slate-200 px-2 py-2 flex items-center justify-around select-none">
          {[
            { id: 'home', label: 'Home', icon: Home, code: 'P09' },
            { id: 'devices', label: 'Devices', icon: Smartphone, code: 'P10' },
            { id: 'rules', label: 'Rules', icon: ShieldAlert, code: 'P17' },
            { id: 'requests', label: 'Requests', icon: Bell, code: 'P28', badge: 2 },
            { id: 'settings', label: 'Settings', icon: Settings, code: 'P32' },
          ].map((item) => {
            const Icon = item.icon;
            const isSelected = activeTab === item.id;
            return (
              <button
                key={item.id}
                onClick={() => {
                  setActiveTab(item.id as ParentNavTab);
                  setActiveSubScreen('default');
                }}
                className={`flex flex-col items-center gap-1 py-1 px-2.5 rounded-xl transition-all relative ${
                  isSelected ? 'text-[#2878D0]' : 'text-[#667085] hover:text-slate-800'
                }`}
              >
                <Icon className="w-4 h-4" />
                <span className="text-[10px] font-semibold">{item.label}</span>
                {item.badge && (
                  <span className="absolute top-0.5 right-2 w-4 h-4 rounded-full bg-[#2878D0] text-white text-[9px] font-bold flex items-center justify-center">
                    {item.badge}
                  </span>
                )}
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
              <Smartphone className="w-4 h-4 text-indigo-400" /> Parent App Shell Inspector (38 Screens)
            </h3>
            <span className="text-xs px-2 py-0.5 rounded bg-indigo-500/20 text-indigo-300 font-mono">
              Material 3 Navigation Shell
            </span>
          </div>
          <p className="text-xs text-slate-300 leading-relaxed">
            The Parent Application implements the 38-screen specification (P01–P38) with persistent 5-destination bottom
            navigation. Test the universal screen states below:
          </p>

          <div className="flex items-center gap-2 pt-1">
            <span className="text-xs text-slate-400 font-semibold">Test UI State:</span>
            {(['data', 'loading', 'empty', 'error'] as const).map((st) => (
              <button
                key={st}
                onClick={() => setScreenState(st)}
                className={`px-3 py-1 rounded-lg text-xs font-semibold uppercase transition-all ${
                  screenState === st
                    ? 'bg-indigo-600 text-white shadow'
                    : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                }`}
              >
                {st}
              </button>
            ))}
          </div>
        </div>

        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-2">
          <h4 className="text-xs font-bold text-slate-300 uppercase tracking-wider">
            Active Screen Mapping in Preview
          </h4>
          <div className="text-xs text-slate-300 space-y-1.5 font-mono">
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Destination:</span>
              <span className="text-white font-bold">{activeTab.toUpperCase()}</span>
            </div>
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Primary Spec ID:</span>
              <span className="text-indigo-400 font-bold">
                {activeTab === 'home' ? 'P09 (Dashboard)' : activeTab === 'devices' ? 'P10-P16 (Devices)' : activeTab === 'rules' ? 'P17-P21 (Rules)' : activeTab === 'requests' ? 'P28-P31 (Requests)' : 'P32-P38 (Settings)'}
              </span>
            </div>
            <div className="flex justify-between py-1 border-b border-slate-800">
              <span className="text-slate-500">Component Architecture:</span>
              <span className="text-cyan-300">Jetpack Compose + MVVM</span>
            </div>
            <div className="flex justify-between py-1">
              <span className="text-slate-500">Data Source:</span>
              <span className="text-amber-400 font-bold">MockParentRepository (Explicit Mock)</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
