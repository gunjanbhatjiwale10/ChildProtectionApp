import React, { useState } from 'react';
import {
  Shield,
  Layers,
  CheckCircle2,
  AlertTriangle,
  FileText,
  Database,
  Terminal,
  Activity,
  Lock,
  Compass,
  Search,
  Filter,
  Smartphone,
  Wifi,
  Server,
  Calendar,
  AlertOctagon,
  ChevronDown,
  ChevronRight,
  Info,
  FolderTree,
  Palette,
  Eye
} from 'lucide-react';
import {
  REQUIREMENTS,
  SCREEN_INVENTORY,
  UI_TEST_CASES,
  CAPABILITY_MATRIX,
  FILTERING_COMPARISON,
  MILESTONE_PLAN,
  Requirement,
  ScreenSpec
} from './data/specData';

type TabType =
  | 'overview'
  | 'rtm'
  | 'screens'
  | 'architecture'
  | 'feasibility'
  | 'filtering_poc'
  | 'database'
  | 'api_contracts'
  | 'security_privacy'
  | 'milestones';

export default function App() {
  const [activeTab, setActiveTab] = useState<TabType>('overview');
  const [searchQuery, setSearchQuery] = useState('');
  const [priorityFilter, setPriorityFilter] = useState<'ALL' | 'P0' | 'P1' | 'P2'>('ALL');
  const [selectedReq, setSelectedReq] = useState<Requirement | null>(null);
  const [selectedScreen, setSelectedScreen] = useState<ScreenSpec | null>(null);
  const [screenFilterApp, setScreenFilterApp] = useState<'ALL' | 'Parent' | 'Child'>('ALL');
  const [activeSeqDiagram, setActiveSeqDiagram] = useState<'pairing' | 'events' | 'policy' | 'extra_time'>('pairing');
  const [activeSchemaTab, setActiveSchemaTab] = useState<'families' | 'devices' | 'policy' | 'events' | 'audit'>('devices');

  const filteredRequirements = REQUIREMENTS.filter((req) => {
    const matchesSearch =
      req.id.toLowerCase().includes(searchQuery.toLowerCase()) ||
      req.area.toLowerCase().includes(searchQuery.toLowerCase()) ||
      req.summary.toLowerCase().includes(searchQuery.toLowerCase()) ||
      req.userStory.toLowerCase().includes(searchQuery.toLowerCase()) ||
      req.component.toLowerCase().includes(searchQuery.toLowerCase());
    const matchesPriority = priorityFilter === 'ALL' || req.priority === priorityFilter;
    return matchesSearch && matchesPriority;
  });

  const filteredScreens = SCREEN_INVENTORY.filter((screen) => {
    const matchesApp = screenFilterApp === 'ALL' || screen.app === screenFilterApp;
    const matchesSearch =
      screen.id.toLowerCase().includes(searchQuery.toLowerCase()) ||
      screen.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
      screen.module.toLowerCase().includes(searchQuery.toLowerCase()) ||
      screen.purpose.toLowerCase().includes(searchQuery.toLowerCase());
    return matchesApp && matchesSearch;
  });

  const parentScreensCount = SCREEN_INVENTORY.filter((s) => s.app === 'Parent').length;
  const childScreensCount = SCREEN_INVENTORY.filter((s) => s.app === 'Child').length;

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col font-sans selection:bg-indigo-600 selection:text-white">
      {/* Top Banner / Navigation Header */}
      <header className="border-b border-slate-800 bg-slate-900/90 backdrop-blur-md sticky top-0 z-50 px-6 py-3.5 flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-gradient-to-tr from-indigo-600 to-cyan-500 flex items-center justify-center shadow-lg shadow-indigo-500/20">
            <Shield className="w-5 h-5 text-white" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-base font-bold tracking-tight text-white">FamilyGuard Architecture Workbench</h1>
              <span className="px-2 py-0.5 text-xs font-semibold uppercase tracking-wider rounded-md bg-amber-500/20 text-amber-300 border border-amber-500/30">
                Milestone 0 Review
              </span>
            </div>
            <p className="text-xs text-slate-400">Android-First Parental Control Platform • Reconciled v2.1</p>
          </div>
        </div>

        {/* Global Navigation Tabs */}
        <nav className="flex items-center gap-1 overflow-x-auto py-1 scrollbar-none">
          {[
            { id: 'overview', label: 'Overview & Precedence', icon: Compass },
            { id: 'rtm', label: 'Requirements (RTM)', icon: FileText, badge: '36 FRs' },
            { id: 'screens', label: '49 Screens Inventory', icon: Smartphone, badge: `${parentScreensCount}P / ${childScreensCount}C` },
            { id: 'architecture', label: 'Architecture & Flows', icon: Layers },
            { id: 'feasibility', label: 'Android Feasibility', icon: AlertOctagon },
            { id: 'filtering_poc', label: 'VPN vs DNS POC', icon: Wifi },
            { id: 'database', label: 'Database Design', icon: Database },
            { id: 'api_contracts', label: 'API Outlines', icon: Terminal },
            { id: 'security_privacy', label: 'Security & DPDP', icon: Lock },
            { id: 'milestones', label: 'Milestones & Gates', icon: Calendar, badge: 'M0' },
          ].map((tab) => {
            const Icon = tab.icon;
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                onClick={() => setActiveTab(tab.id as TabType)}
                className={`flex items-center gap-2 px-3 py-1.5 rounded-lg text-xs font-medium transition-all whitespace-nowrap ${
                  isActive
                    ? 'bg-indigo-600 text-white shadow-md shadow-indigo-600/30'
                    : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/60'
                }`}
              >
                <Icon className="w-3.5 h-3.5" />
                <span>{tab.label}</span>
                {tab.badge && (
                  <span
                    className={`ml-1 px-1.5 py-0.2 text-[10px] font-bold rounded ${
                      isActive ? 'bg-indigo-700 text-indigo-100' : 'bg-slate-800 text-slate-300'
                    }`}
                  >
                    {tab.badge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>
      </header>

      {/* Main Content Area */}
      <main className="flex-1 max-w-7xl w-full mx-auto p-6 space-y-6">
        {/* TAB 1: OVERVIEW & PRECEDENCE */}
        {activeTab === 'overview' && (
          <div className="space-y-6">
            {/* Precedence Callout */}
            <div className="bg-gradient-to-r from-indigo-950/70 via-slate-900 to-slate-900 border border-indigo-500/30 rounded-2xl p-6 shadow-xl relative overflow-hidden">
              <div className="absolute top-0 right-0 w-80 h-80 bg-indigo-500/10 rounded-full blur-3xl pointer-events-none" />
              <div className="flex items-start gap-4">
                <div className="p-3 rounded-xl bg-indigo-500/20 text-indigo-400 border border-indigo-500/30">
                  <Info className="w-6 h-6" />
                </div>
                <div className="space-y-2">
                  <div className="flex items-center gap-2">
                    <h2 className="text-lg font-bold text-white tracking-wide">
                      FamilyGuard Platform — Reconciled Architectural Baseline
                    </h2>
                    <span className="text-[10px] bg-indigo-500/20 text-indigo-300 px-2 py-0.5 rounded font-mono font-semibold">
                      Milestone 0 Foundation
                    </span>
                  </div>
                  <p className="text-sm text-slate-300 leading-relaxed">
                    This specification reconciles all three governing baseline documents into a single actionable architecture:
                    the <strong>Full Architecture, Workflow & FRD (v1.0)</strong>, the <strong>Refined Codex Build Plan (v1.1)</strong>,
                    and the <strong>Screen-by-Screen UI Wireframe Specification (v1.0)</strong>. Per strict instruction, the
                    Refined Build Plan controls the three core decisions:
                  </p>
                  <div className="grid grid-cols-1 md:grid-cols-3 gap-4 pt-3">
                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-indigo-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 1. DUAL ENFORCEMENT MODES
                      </div>
                      <p className="text-xs text-slate-300">
                        Distinct <strong>Standard Companion</strong> and <strong>Managed-Device (Device Owner)</strong> capability profiles.
                        Privileges are verified via Android DPC proofs—never user-selected toggles.
                      </p>
                    </div>

                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-amber-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 2. GATED FILTERING POC
                      </div>
                      <p className="text-xs text-slate-300">
                        Neither VPN nor DNS filtering is pre-selected. Physical-device POC across Samsung & Pixel must measure
                        Private DNS, DoH, QUIC, and 3P VPN coexistence first. Zero HTTPS decryption.
                      </p>
                    </div>

                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-emerald-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 3. PRIVATE-FIRST ROLLOUT
                      </div>
                      <p className="text-xs text-slate-300">
                        Phased release: <strong>D0 Developer</strong> → <strong>D1 Internal Lab</strong> →{' '}
                        <strong>D2 Private Pilot (10–25 families)</strong> → <strong>D3 Controlled Beta</strong> →{' '}
                        <strong>D4 Google Play Readiness</strong>. Zero unverified claims.
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            {/* Quick Metrics Bar */}
            <div className="grid grid-cols-2 sm:grid-cols-5 gap-4">
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 flex flex-col justify-between">
                <span className="text-xs text-slate-400 uppercase font-semibold">Total Screens</span>
                <span className="text-2xl font-black text-white mt-1">49</span>
                <span className="text-[11px] text-slate-500">38 Parent / 11 Child</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 flex flex-col justify-between">
                <span className="text-xs text-slate-400 uppercase font-semibold">P0 Core Features</span>
                <span className="text-2xl font-black text-indigo-400 mt-1">19</span>
                <span className="text-[11px] text-indigo-400/70">Critical Baseline</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 flex flex-col justify-between">
                <span className="text-xs text-slate-400 uppercase font-semibold">P1 Conditional</span>
                <span className="text-2xl font-black text-amber-400 mt-1">15</span>
                <span className="text-[11px] text-amber-400/70">Spike & Mode Dependent</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 flex flex-col justify-between">
                <span className="text-xs text-slate-400 uppercase font-semibold">UI Test Matrix</span>
                <span className="text-2xl font-black text-emerald-400 mt-1">16</span>
                <span className="text-[11px] text-emerald-400/70">UI-001 through UI-016</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 flex flex-col justify-between">
                <span className="text-xs text-slate-400 uppercase font-semibold">Tech Baseline</span>
                <span className="text-base font-black text-white mt-1">Kotlin / Spring</span>
                <span className="text-[11px] text-slate-500">PostgreSQL + Compose</span>
              </div>
            </div>

            {/* Repository Blueprint & Multi-Module Architecture */}
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-sm">
                  <FolderTree className="w-4 h-4 text-indigo-400" />
                  <span>Proposed Multi-Module Repository Layout</span>
                </div>
                <span className="text-xs font-mono text-slate-400">Target Gradle + Spring Project Structure</span>
              </div>
              <div className="grid grid-cols-1 md:grid-cols-3 gap-4 text-xs font-mono">
                <div className="p-4 rounded-xl bg-slate-950 border border-indigo-500/30 space-y-1">
                  <span className="text-indigo-400 font-bold block">android/app-parent/</span>
                  <p className="text-slate-400">Kotlin, Jetpack Compose, Material 3, Navigation Compose, Hilt, Retrofit. Hosts 38 screens (P01-P38).</p>
                </div>
                <div className="p-4 rounded-xl bg-slate-950 border border-emerald-500/30 space-y-1">
                  <span className="text-emerald-400 font-bold block">android/app-child/</span>
                  <p className="text-slate-400">Kotlin, WorkManager, Room, DPC Adapters (Standard & Managed), TUN/DNS filtering engine. Hosts 11 screens (C01-C11).</p>
                </div>
                <div className="p-4 rounded-xl bg-slate-950 border border-cyan-500/30 space-y-1">
                  <span className="text-cyan-400 font-bold block">backend/spring-boot-api/</span>
                  <p className="text-slate-400">Java 21, Spring Boot 3.3, PostgreSQL 16, Flyway, Spring Security JWT, Transactional Outbox, FCM push hints.</p>
                </div>
              </div>
            </div>

            {/* Design System Tokens Preview */}
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-sm">
                  <Palette className="w-4 h-4 text-indigo-400" />
                  <span>Material 3 "Modern Premium" Design Tokens & UI Semantics</span>
                </div>
                <span className="text-xs text-slate-400">48-52dp Touch Targets • 12-16dp Corner Radii</span>
              </div>
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
                <div className="p-3 rounded-xl bg-[#173B70] text-white space-y-1 border border-indigo-400/30">
                  <span className="font-bold block">Primary Navy</span>
                  <span className="font-mono text-[11px] opacity-80">#173B70</span>
                  <p className="text-[10px] opacity-90">Brand, headers, primary surfaces</p>
                </div>
                <div className="p-3 rounded-xl bg-[#2878D0] text-white space-y-1 border border-blue-400/30">
                  <span className="font-bold block">Accent Blue</span>
                  <span className="font-mono text-[11px] opacity-80">#2878D0</span>
                  <p className="text-[10px] opacity-90">Primary actions, links, navigation</p>
                </div>
                <div className="p-3 rounded-xl bg-[#E8F5EF] text-[#0D6832] space-y-1 border border-emerald-300">
                  <span className="font-bold block">Success Surface</span>
                  <span className="font-mono text-[11px] opacity-80">#E8F5EF</span>
                  <p className="text-[10px] opacity-90">Verified healthy states only</p>
                </div>
                <div className="p-3 rounded-xl bg-[#FFF0D8] text-[#8C4A00] space-y-1 border border-amber-300">
                  <span className="font-bold block">Warning Surface</span>
                  <span className="font-mono text-[11px] opacity-80">#FFF0D8</span>
                  <p className="text-[10px] opacity-90">Attention required, permission loss</p>
                </div>
              </div>
            </div>
          </div>
        )}

        {/* TAB 2: REQUIREMENTS TRACEABILITY MATRIX */}
        {activeTab === 'rtm' && (
          <div className="space-y-4">
            <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3 bg-slate-900 p-4 rounded-xl border border-slate-800">
              <div className="relative w-full sm:w-80">
                <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  type="text"
                  placeholder="Search requirement ID, area, or story..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-9 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-indigo-500"
                />
              </div>

              <div className="flex items-center gap-2">
                <span className="text-xs text-slate-400 flex items-center gap-1">
                  <Filter className="w-3.5 h-3.5" /> Priority:
                </span>
                {(['ALL', 'P0', 'P1', 'P2'] as const).map((p) => (
                  <button
                    key={p}
                    onClick={() => setPriorityFilter(p)}
                    className={`px-2.5 py-1 text-xs font-semibold rounded-md transition-all ${
                      priorityFilter === p
                        ? 'bg-indigo-600 text-white shadow'
                        : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {p}
                  </button>
                ))}
              </div>
            </div>

            {/* RTM Data Table */}
            <div className="bg-slate-900 rounded-xl border border-slate-800 overflow-hidden shadow-xl">
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="bg-slate-950/80 text-slate-400 uppercase tracking-wider border-b border-slate-800 font-semibold">
                    <tr>
                      <th className="px-4 py-3">ID & Pri</th>
                      <th className="px-4 py-3">Area</th>
                      <th className="px-4 py-3">Requirement Summary</th>
                      <th className="px-4 py-3">Mapped Screens</th>
                      <th className="px-4 py-3">Target Component</th>
                      <th className="px-4 py-3">API Contract</th>
                      <th className="px-4 py-3">Test Case</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800 text-slate-300">
                    {filteredRequirements.map((req) => (
                      <tr
                        key={req.id}
                        onClick={() => setSelectedReq(req)}
                        className="hover:bg-slate-800/40 transition-colors cursor-pointer group"
                      >
                        <td className="px-4 py-3 whitespace-nowrap">
                          <div className="flex items-center gap-2">
                            <span className="font-bold text-white group-hover:text-indigo-400 transition-colors font-mono">
                              {req.id}
                            </span>
                            <span
                              className={`px-1.5 py-0.5 rounded text-[10px] font-bold ${
                                req.priority === 'P0'
                                  ? 'bg-indigo-500/20 text-indigo-300 border border-indigo-500/30'
                                  : req.priority === 'P1'
                                  ? 'bg-amber-500/20 text-amber-300 border border-amber-500/30'
                                  : 'bg-slate-800 text-slate-400'
                              }`}
                            >
                              {req.priority}
                            </span>
                          </div>
                        </td>
                        <td className="px-4 py-3 font-semibold text-slate-200 whitespace-nowrap">{req.area}</td>
                        <td className="px-4 py-3 max-w-xs truncate text-slate-300">{req.summary}</td>
                        <td className="px-4 py-3 whitespace-nowrap font-mono text-[11px] text-indigo-300">
                          {req.screenMapping}
                        </td>
                        <td className="px-4 py-3 text-slate-400 max-w-xs truncate">{req.component}</td>
                        <td className="px-4 py-3 font-mono text-[11px] text-cyan-300 max-w-xs truncate">
                          {req.apiOrSchema}
                        </td>
                        <td className="px-4 py-3 font-mono text-[11px] text-amber-300 whitespace-nowrap">{req.testId}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            {/* Requirement Detail Modal */}
            {selectedReq && (
              <div className="fixed inset-0 bg-black/70 backdrop-blur-sm z-50 flex items-center justify-center p-4">
                <div className="bg-slate-900 border border-slate-700 max-w-2xl w-full rounded-2xl p-6 shadow-2xl space-y-4">
                  <div className="flex items-center justify-between border-b border-slate-800 pb-3">
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-base font-bold text-indigo-400">{selectedReq.id}</span>
                      <span className="text-base font-bold text-white">— {selectedReq.area}</span>
                      <span className="px-2 py-0.5 text-xs font-bold rounded bg-indigo-500/20 text-indigo-300">
                        {selectedReq.priority}
                      </span>
                    </div>
                    <button
                      onClick={() => setSelectedReq(null)}
                      className="text-slate-400 hover:text-white text-lg font-bold p-1"
                    >
                      ✕
                    </button>
                  </div>

                  <div className="space-y-3 text-xs">
                    <div>
                      <span className="text-slate-400 uppercase font-semibold text-[10px]">User Story</span>
                      <p className="text-slate-200 text-sm mt-0.5 font-medium italic">"{selectedReq.userStory}"</p>
                    </div>

                    <div>
                      <span className="text-slate-400 uppercase font-semibold text-[10px]">Requirement Statement</span>
                      <p className="text-slate-300 mt-0.5">{selectedReq.summary}</p>
                    </div>

                    <div className="grid grid-cols-2 gap-4 pt-2">
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Mapped UI Screens</span>
                        <p className="font-mono text-indigo-300 mt-1">{selectedReq.screenMapping}</p>
                      </div>
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Target Component</span>
                        <p className="text-slate-200 font-medium mt-1">{selectedReq.component}</p>
                      </div>
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">API / Contract Target</span>
                        <p className="font-mono text-cyan-300 mt-1">{selectedReq.apiOrSchema}</p>
                      </div>
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Verification Tests</span>
                        <p className="font-mono text-amber-300 mt-1">{selectedReq.testId}</p>
                      </div>
                    </div>
                  </div>

                  <div className="flex justify-end pt-3 border-t border-slate-800">
                    <button
                      onClick={() => setSelectedReq(null)}
                      className="px-4 py-2 bg-indigo-600 hover:bg-indigo-500 text-white rounded-lg text-xs font-semibold"
                    >
                      Close Details
                    </button>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* TAB 3: 49 SCREENS INVENTORY */}
        {activeTab === 'screens' && (
          <div className="space-y-4">
            <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3 bg-slate-900 p-4 rounded-xl border border-slate-800">
              <div className="flex items-center gap-2">
                <span className="text-xs text-slate-400 font-semibold">Application:</span>
                {(['ALL', 'Parent', 'Child'] as const).map((app) => (
                  <button
                    key={app}
                    onClick={() => setScreenFilterApp(app)}
                    className={`px-3 py-1 text-xs font-semibold rounded-md transition-all ${
                      screenFilterApp === app
                        ? 'bg-indigo-600 text-white shadow'
                        : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {app} {app === 'Parent' ? '(38)' : app === 'Child' ? '(11)' : '(49)'}
                  </button>
                ))}
              </div>

              <div className="relative w-full sm:w-80">
                <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  type="text"
                  placeholder="Search screen ID, name, or purpose..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-9 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-indigo-500"
                />
              </div>
            </div>

            {/* Screen Inventory Grid */}
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
              {filteredScreens.map((screen) => (
                <div
                  key={screen.id}
                  onClick={() => setSelectedScreen(screen)}
                  className="p-4 rounded-xl bg-slate-900 border border-slate-800 hover:border-indigo-500/50 transition-all cursor-pointer group flex flex-col justify-between space-y-3"
                >
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between">
                      <div className="flex items-center gap-2">
                        <span className="font-mono font-bold text-sm text-indigo-400 group-hover:text-indigo-300">
                          {screen.id}
                        </span>
                        <span
                          className={`text-[10px] font-semibold px-1.5 py-0.5 rounded ${
                            screen.app === 'Parent' ? 'bg-blue-500/20 text-blue-300' : 'bg-emerald-500/20 text-emerald-300'
                          }`}
                        >
                          {screen.app}
                        </span>
                      </div>
                      <span className="text-[10px] text-slate-500 font-mono">{screen.module}</span>
                    </div>
                    <h4 className="text-sm font-bold text-white group-hover:text-indigo-200 transition-colors">
                      {screen.name}
                    </h4>
                    <p className="text-xs text-slate-300 line-clamp-2 leading-relaxed">{screen.purpose}</p>
                  </div>

                  <div className="pt-2 border-t border-slate-800/80 flex items-center justify-between text-[11px]">
                    <span className="font-mono text-cyan-300/80 truncate max-w-[200px]">{screen.apiTarget}</span>
                    <span className="text-indigo-400 font-semibold group-hover:translate-x-0.5 transition-transform flex items-center gap-0.5">
                      Details <ChevronRight className="w-3 h-3" />
                    </span>
                  </div>
                </div>
              ))}
            </div>

            {/* Screen Details Modal */}
            {selectedScreen && (
              <div className="fixed inset-0 bg-black/70 backdrop-blur-sm z-50 flex items-center justify-center p-4">
                <div className="bg-slate-900 border border-slate-700 max-w-2xl w-full rounded-2xl p-6 shadow-2xl space-y-4">
                  <div className="flex items-center justify-between border-b border-slate-800 pb-3">
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-lg font-bold text-indigo-400">{selectedScreen.id}</span>
                      <span className="text-base font-bold text-white">— {selectedScreen.name}</span>
                      <span
                        className={`text-xs font-bold px-2 py-0.5 rounded ${
                          selectedScreen.app === 'Parent'
                            ? 'bg-blue-500/20 text-blue-300'
                            : 'bg-emerald-500/20 text-emerald-300'
                        }`}
                      >
                        {selectedScreen.app} App • {selectedScreen.module}
                      </span>
                    </div>
                    <button
                      onClick={() => setSelectedScreen(null)}
                      className="text-slate-400 hover:text-white text-lg font-bold p-1"
                    >
                      ✕
                    </button>
                  </div>

                  <div className="space-y-4 text-xs">
                    <div>
                      <span className="text-slate-400 uppercase font-semibold text-[10px]">Purpose & User Context</span>
                      <p className="text-slate-200 text-sm mt-0.5 font-medium leading-relaxed">{selectedScreen.purpose}</p>
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1.5">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Primary User Actions</span>
                        <ul className="text-slate-300 space-y-1 list-disc list-inside">
                          {selectedScreen.primaryActions.map((act, i) => (
                            <li key={i}>{act}</li>
                          ))}
                        </ul>
                      </div>

                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1.5">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Required UI States</span>
                        <div className="flex flex-wrap gap-1.5 pt-1">
                          {selectedScreen.requiredStates.map((st, i) => (
                            <span key={i} className="px-2 py-0.5 rounded text-[10px] bg-slate-800 text-slate-300">
                              {st}
                            </span>
                          ))}
                        </div>
                      </div>
                    </div>

                    <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                      <span className="text-slate-400 uppercase font-semibold text-[10px]">Data & API Endpoint Target</span>
                      <p className="font-mono text-cyan-300 mt-1">{selectedScreen.apiTarget}</p>
                    </div>
                  </div>

                  <div className="flex justify-end pt-3 border-t border-slate-800">
                    <button
                      onClick={() => setSelectedScreen(null)}
                      className="px-4 py-2 bg-indigo-600 hover:bg-indigo-500 text-white rounded-lg text-xs font-semibold"
                    >
                      Close Details
                    </button>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* TAB 4: ARCHITECTURE & SEQUENCES */}
        {activeTab === 'architecture' && (
          <div className="space-y-6">
            {/* Component Layout */}
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div className="flex items-center justify-between">
                <div>
                  <h3 className="text-base font-bold text-white">System Component Architecture</h3>
                  <p className="text-xs text-slate-400">
                    Shared Cloud Control Plane with Separate Standard vs Managed Enforcement Profiles
                  </p>
                </div>
                <span className="px-2.5 py-1 text-xs rounded-md bg-indigo-500/20 text-indigo-300 font-mono">
                  Spring Boot + PostgreSQL + Kotlin Android
                </span>
              </div>

              {/* Graphical Component Topology */}
              <div className="grid grid-cols-1 md:grid-cols-3 gap-6 pt-2">
                {/* Parent App */}
                <div className="p-5 rounded-xl bg-slate-950 border border-indigo-500/30 space-y-3">
                  <div className="flex items-center gap-2 text-indigo-400 font-bold text-xs uppercase tracking-wider">
                    <Smartphone className="w-4 h-4" /> Parent Android App (Kotlin)
                  </div>
                  <ul className="text-xs text-slate-300 space-y-1.5 list-disc list-inside">
                    <li>38 Jetpack Compose Screens (P01–P38)</li>
                    <li>Guardian Auth & MFA Session</li>
                    <li>Device Pairing (P06) & Capability Explorer (P07)</li>
                    <li>Balanced Dashboard (P09) & App Catalog (P17)</li>
                    <li>Extra-Time Approval Desk (P28–P30)</li>
                    <li>Diagnostics & DPDP Consent (P27, P34)</li>
                  </ul>
                </div>

                {/* Shared Cloud Backend */}
                <div className="p-5 rounded-xl bg-slate-950 border border-slate-800 space-y-3">
                  <div className="flex items-center gap-2 text-cyan-400 font-bold text-xs uppercase tracking-wider">
                    <Server className="w-4 h-4" /> Shared Backend (Spring Boot)
                  </div>
                  <ul className="text-xs text-slate-300 space-y-1.5 list-disc list-inside">
                    <li>Identity & One-Time Pairing Service</li>
                    <li>Policy Versioning & Schema Validator</li>
                    <li>Transactional Event Outbox & Deduplication</li>
                    <li>Capability Compilation Engine</li>
                    <li>FCM Push Notification Dispatcher</li>
                    <li>PostgreSQL 16 Authoritative Store</li>
                  </ul>
                </div>

                {/* Child Agent */}
                <div className="p-5 rounded-xl bg-slate-950 border border-emerald-500/30 space-y-3">
                  <div className="flex items-center gap-2 text-emerald-400 font-bold text-xs uppercase tracking-wider">
                    <Shield className="w-4 h-4" /> Child Agent (Dual Adapters)
                  </div>
                  <div className="space-y-2">
                    <div className="p-2 rounded bg-slate-900 border border-slate-800 text-[11px]">
                      <span className="font-semibold text-amber-300 block">Standard Adapter (Consumer)</span>
                      UsageStatsManager, Package Broadcasts, Reactive Overlays, Best-Effort.
                    </div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800 text-[11px]">
                      <span className="font-semibold text-emerald-300 block">Managed Adapter (Device Owner)</span>
                      setPackagesSuspended(), DISALLOW_UNINSTALL, Always-On VPN Lockdown.
                    </div>
                  </div>
                </div>
              </div>
            </div>

            {/* Sequence Diagram Selector & Visualizer */}
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3 border-b border-slate-800 pb-4">
                <div>
                  <h3 className="text-base font-bold text-white">End-to-End Workflow Sequence Diagrams</h3>
                  <p className="text-xs text-slate-400">Step-by-step transaction flows and verification gates</p>
                </div>
                <div className="flex items-center gap-1.5">
                  {[
                    { id: 'pairing', label: '1. Pairing (WF-02)' },
                    { id: 'events', label: '2. App Events (WF-03)' },
                    { id: 'policy', label: '3. Policy Sync (WF-06)' },
                    { id: 'extra_time', label: '4. Extra Time (WF-07)' },
                  ].map((seq) => (
                    <button
                      key={seq.id}
                      onClick={() => setActiveSeqDiagram(seq.id as any)}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-all ${
                        activeSeqDiagram === seq.id
                          ? 'bg-indigo-600 text-white'
                          : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                      }`}
                    >
                      {seq.label}
                    </button>
                  ))}
                </div>
              </div>

              {/* Render Selected Sequence Flow */}
              <div className="bg-slate-950 p-5 rounded-xl border border-slate-800 font-mono text-xs text-slate-300 overflow-x-auto">
                {activeSeqDiagram === 'pairing' && (
                  <pre className="text-xs leading-relaxed text-cyan-300 whitespace-pre">
{`[PARENT GUARDIAN]                [PARENT APP (P06)]           [CLOUD CONTROL PLANE]              [CHILD AGENT (C02)]
       |                              |                                |                              |
       |--- 1. Authenticate Family -->|                                |                              |
       |                              |--- 2. POST /pairing-sessions ->|                              |
       |                              |       (15m TTL, 1-use token)   |                              |
       |                              |<-- 201 Created (Token + QR) ---|                              |
       |                                                                                              |
       |                  [Display Ephemeral QR / Code on Parent Screen (P06)]                        |
       |                                                                                              |
       |--- 3. Scan QR Code or Enter Token on Child Device (C02) ------------------------------------>|
       |                              |                                |                              |
       |                              |                                |                              |-- 4. Probe Hardware State:
       |                              |                                |                              |   - isDeviceOwner()
       |                              |                                |                              |   - API Level (SDK 34)
       |                              |                                |                              |   - Package Inventory Mode
       |                              |                                |                              |   - Usage Access Granted
       |                              |                                |                              |
       |                              |                                |<-- 5. POST /enrollments/claim
       |                              |                                |       (token, verified_profile)
       |                              |                                |
       |                              |                                |-- 6. Validate Token Hash in DB
       |                              |                                |-- Invalidate Token (1-use)
       |                              |                                |-- Bind Device & Issue Credential
       |                              |                                |
       |                              |                                |-- 200 OK (device_jwt, secret) --> [Store in Keystore]
       |                              |                                |
       |                              |                                |-- Trigger Outbox FCM Push --> [Parent Device]
       |                              |<-- FCM Notification: Paired ---|
       |--- 7. View Device Card (P10)>|
       |                              |--- 8. GET /v1/devices -------->|
       |                              |<-- 200 Render Device Profile --| (Shows: Standard or Managed Mode)`}
                  </pre>
                )}

                {activeSeqDiagram === 'events' && (
                  <pre className="text-xs leading-relaxed text-amber-300 whitespace-pre">
{`[CHILD ANDROID OS]              [CHILD AGENT ENGINE]             [EVENT SERVICE (API)]           [PARENT GUARDIAN]
       |                                  |                                |                             |
       |-- 1. App Installed / Removed --->|                                |                             |
       |   (ACTION_PACKAGE_ADDED)         |                                |                             |
       |                                  |-- 2. Stage in SQLite Outbox    |                             |
       |                                  |   (UUIDv4, status=PENDING)     |                             |
       |                                  |                                |                             |
       |                                  |=== 3. Network Outbox Worker ===|                             |
       |                                  |                                |                             |
       |                                  |-- 4. POST /events:batch ------>|                             |
       |                                  |   Header: Idempotency-Key      |                             |
       |                                  |   Body: [{event_id, app, ts}]  |                             |
       |                                  |                                |-- 5. Verify Dedupe Key In DB|
       |                                  |                                |   (If already seen, skip)   |
       |                                  |                                |-- 6. Persist to DB Ledger   |
       |                                  |                                |-- 7. Stage Notification     |
       |                                  |<-- 200 OK (processed: 1) ------|                             |
       |                                  |                                                              |
       |                                  |-- 8. Mark Sent in Local SQLite                               |
       |                                                                   |-- 9. FCM Push Hint -------->|
       |                                                                   |                             |
       |                                                                   |<-- 10. GET /events (fetch) -|
       |                                                                   |-- 11. Render Alert (P09/P15)|`}
                  </pre>
                )}

                {activeSeqDiagram === 'policy' && (
                  <pre className="text-xs leading-relaxed text-emerald-300 whitespace-pre">
{`[PARENT GUARDIAN]                [PARENT APP (P18)]           [POLICY SERVICE]                  [CHILD AGENT (C04)]
       |                              |                               |                              |
       |-- 1. Sets App Daily Limit -->|                               |                              |
       |   + Domain Allowlist         |                               |                              |
       |                              |--- 2. PUT /families/policy -->|                              |
       |                              |    (Version bump request)     |-- 3. Validate Precedence:    |
       |                              |                               |   1. System Critical URLs    |
       |                              |                               |   2. Mandatory Blocks (Adult)|
       |                              |                               |   3. Parent Deny Rules       |
       |                              |                               |   4. Parent Allow Rules      |
       |                              |                               |   5. Default Deny Policy     |
       |                              |                               |-- 4. Calculate Device Adapters
       |                              |                               |-- 5. Commit Policy v12 to DB |
       |                              |<-- 200 OK (Status: Pending) --|                              |
       |                              |                               |-- 6. Send FCM Wakeup Hint -->|
       |                              |                               |   ("sync_policy_v12")        |
       |                              |                               |                              |
       |                              |                               |                              |-- Agent Wakes Up
       |                              |                               |<-- 7. GET /devices/policy ---|
       |                              |                               |-- 200 Policy v12 + Hash ---->|
       |                              |                               |                              |
       |                              |                               |                              |-- 8. Verify Checksum
       |                              |                               |                              |-- 9. Write Local SQLite
       |                              |                               |                              |-- 10. Apply Local Filter
       |                              |                               |                              |
       |                              |                               |<-- 11. POST /policy-ack -----|
       |                              |                               |    {v: 12, status: "applied"}|
       |                              |<-- Live Refresh Stream -------|                              |
       |                              |    (Shows: Applied v12)       |                              |`}
                  </pre>
                )}

                {activeSeqDiagram === 'extra_time' && (
                  <pre className="text-xs leading-relaxed text-purple-300 whitespace-pre">
{`[CHILD USER]                    [CHILD AGENT (C07)]          [BACKEND CLOUD]                 [PARENT GUARDIAN (P29)]
       |                              |                              |                               |
       |-- 1. App Limit Reached (C06)>|                              |                               |
       |-- 2. Taps "Request 15m" (C07)|                              |                               |
       |                              |-- 3. POST /extra-time- ------>|                               |
       |                              |      requests (app, 15m)     |-- 4. FCM Alert to Parent ---->|
       |                              |                              |                               |
       |                              |                              |                               |-- 5. Biometric Prompt (P29)
       |                              |                              |<-- 6. POST /extra-time-grants-|
       |                              |                              |    (Approve: 15 min grant)    |
       |                              |                              |-- 7. Record in Audit Log      |
       |                              |<-- 8. High-Priority FCM -----|                               |
       |                              |    (grant_id, 15m, expiry)   |                               |
       |                              |                              |                               |
       |                              |-- 9. Add 15m to Local Monotonic Timer                        |
       |<-- 10. App Screen Unlocks ---|                                                              |
       |    (Floating countdown timer)|                                                              |
       |                              |                                                              |
       |  [15 Minutes Pass]           |                                                              |
       |-- 11. Timer Expires -------->|                                                              |
       |<-- 12. App Block Reapplied --|                                                              |`}
                  </pre>
                )}
              </div>
            </div>
          </div>
        )}

        {/* TAB 5: ANDROID FEASIBILITY & DUAL MODES */}
        {activeTab === 'feasibility' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center gap-2 text-white font-bold text-base">
                <Smartphone className="w-5 h-5 text-indigo-400" />
                <span>Feasibility Gate A: Standard vs Managed-Device Operating Modes</span>
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                Android's security architecture enforces hard sandboxing. An ordinary Google Play consumer application
                operates under standard Linux UID constraints. The platform guarantees strict honesty in UI labeling:
                features that require managed provisioning (Device Owner) are clearly segregated from best-effort standard
                companion mechanisms.
              </p>
            </div>

            {/* Feasibility Comparison Matrix */}
            <div className="bg-slate-900 rounded-xl border border-slate-800 overflow-hidden shadow-xl">
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="bg-slate-950/80 text-slate-400 uppercase tracking-wider border-b border-slate-800 font-semibold">
                    <tr>
                      <th className="px-4 py-3">Platform Capability</th>
                      <th className="px-4 py-3">Standard Android Mode</th>
                      <th className="px-4 py-3">Managed-Device Mode (Device Owner)</th>
                      <th className="px-4 py-3">Platform API / Mechanism</th>
                      <th className="px-4 py-3">Lab Proof Required</th>
                      <th className="px-4 py-3">Engineering Verdict</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800 text-slate-300">
                    {CAPABILITY_MATRIX.map((item, idx) => (
                      <tr key={idx} className="hover:bg-slate-800/40 transition-colors">
                        <td className="px-4 py-3 font-semibold text-white whitespace-nowrap">{item.feature}</td>
                        <td className="px-4 py-3 text-slate-300 max-w-xs">{item.standardMode}</td>
                        <td className="px-4 py-3 text-emerald-300 max-w-xs">{item.managedMode}</td>
                        <td className="px-4 py-3 font-mono text-[11px] text-cyan-300 max-w-xs">{item.apiMechanism}</td>
                        <td className="px-4 py-3 text-amber-300 text-[11px] max-w-xs">{item.physicalProofRequired}</td>
                        <td className="px-4 py-3 whitespace-nowrap">
                          <span
                            className={`px-2 py-0.5 rounded text-[10px] font-bold ${
                              item.verdict === 'Managed Only'
                                ? 'bg-indigo-500/20 text-indigo-300 border border-indigo-500/30'
                                : item.verdict === 'Best-Effort Only'
                                ? 'bg-amber-500/20 text-amber-300 border border-amber-500/30'
                                : 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/30'
                            }`}
                          >
                            {item.verdict}
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            {/* Gate A Pass Criteria & Fail Response */}
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="p-4 rounded-xl bg-slate-900 border border-emerald-500/30 space-y-2">
                <span className="text-xs font-bold text-emerald-400 uppercase tracking-wider flex items-center gap-1.5">
                  <CheckCircle2 className="w-4 h-4" /> Gate A Pass Criteria
                </span>
                <ul className="text-xs text-slate-300 space-y-1 list-disc list-inside">
                  <li>Written capability matrix approved by engineering and product owner.</li>
                  <li>Managed mode is verified strictly through real DPC provisioning state—not an in-app toggle.</li>
                  <li>Provisioning prerequisites, setup friction, deprovisioning, and reset paths documented.</li>
                  <li>Zero claims of hard enforcement without real-device test evidence.</li>
                </ul>
              </div>

              <div className="p-4 rounded-xl bg-slate-900 border border-amber-500/30 space-y-2">
                <span className="text-xs font-bold text-amber-400 uppercase tracking-wider flex items-center gap-1.5">
                  <AlertTriangle className="w-4 h-4" /> Gate A Fallback / Fail Response
                </span>
                <p className="text-xs text-slate-300 leading-relaxed">
                  If Managed Provisioning (Device Owner) proves too high-friction for the initial consumer audience,
                  the platform <strong>remains in Standard Companion Mode</strong> with explicit best-effort labeling.
                  The UI shall never simulate or falsely advertise unbreakable uninstall protection or instant blocking.
                </p>
              </div>
            </div>
          </div>
        )}

        {/* TAB 6: VPN VS DNS FILTERING POC */}
        {activeTab === 'filtering_poc' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center gap-2 text-white font-bold text-base">
                <Wifi className="w-5 h-5 text-cyan-400" />
                <span>Feasibility Gate B: VPN-Based vs DNS-Based Web Filtering Proof of Concept</span>
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                Neither filtering mechanism is pre-selected for production. Both candidates must be tested across real
                devices, browsers, and network transitions. <strong>Zero HTTPS decryption:</strong> No private root CA
                certificates are installed, and no encrypted page content is collected.
              </p>
            </div>

            {/* Scorecard Table */}
            <div className="bg-slate-900 rounded-xl border border-slate-800 overflow-hidden shadow-xl">
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="bg-slate-950/80 text-slate-400 uppercase tracking-wider border-b border-slate-800 font-semibold">
                    <tr>
                      <th className="px-4 py-3">Evaluation Criterion</th>
                      <th className="px-4 py-3">VPN Candidate (VpnService Local TUN)</th>
                      <th className="px-4 py-3">DNS Candidate (Encrypted DoH/DoT)</th>
                      <th className="px-4 py-3">Key Technical Tradeoff</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800 text-slate-300">
                    {FILTERING_COMPARISON.map((item, idx) => (
                      <tr key={idx} className="hover:bg-slate-800/40 transition-colors">
                        <td className="px-4 py-3 font-semibold text-white whitespace-nowrap">{item.criterion}</td>
                        <td className="px-4 py-3 text-slate-300 max-w-xs">{item.vpnCandidate}</td>
                        <td className="px-4 py-3 text-slate-300 max-w-xs">{item.dnsCandidate}</td>
                        <td className="px-4 py-3 font-semibold text-cyan-300 max-w-xs">{item.winnerOrTradeoff}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            {/* Required Proof-of-Concept Test Suite */}
            <div className="p-5 rounded-xl bg-slate-900 border border-slate-800 space-y-3">
              <span className="text-xs font-bold text-white uppercase tracking-wider flex items-center gap-2">
                <Activity className="w-4 h-4 text-indigo-400" /> Physical Lab Proof-of-Concept Test Cases (TC-B01 - TC-B10)
              </span>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B01:</span> Standard Browser Coverage (Chrome, Firefox, Brave).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B02:</span> Subdomain / Wildcard scoping (block sub.site.com without notsite.com).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B03:</span> Android Private DNS Evasion (DoT bypass measurement).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B04:</span> Browser Secure DNS / DoH Evasion (Chrome direct over HTTPS).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B05:</span> QUIC / HTTP3 UDP Port 443 handling (YouTube/Google fallback).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B06:</span> Direct IP web browsing (raw IP requests handling).
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B07:</span> IPv6 Dual-Stack carrier connection leakage tests.
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B08:</span> Third-Party VPN collision & degradation reporting.
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B09:</span> 4-Hour Battery & Thermal benchmark test.
                </div>
                <div className="p-3 bg-slate-950 rounded-lg border border-slate-800">
                  <span className="font-mono font-bold text-indigo-400">TC-B10:</span> Wi-Fi to 5G network handover stress testing.
                </div>
              </div>
            </div>
          </div>
        )}

        {/* TAB 7: DATABASE DESIGN */}
        {activeTab === 'database' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-base">
                  <Database className="w-5 h-5 text-indigo-400" />
                  <span>PostgreSQL 16 Relational Schema & Tenant Isolation</span>
                </div>
                <span className="text-xs font-mono px-2 py-1 rounded bg-slate-800 text-slate-300">
                  Strict Family Tenant Boundary
                </span>
              </div>
              <p className="text-xs text-slate-300">
                Authoritative persistence layer storing family tenants, verified device profiles, immutable policy
                revisions, idempotent device events, and append-only audit records.
              </p>
            </div>

            {/* Schema Entity Selector */}
            <div className="flex items-center gap-2 overflow-x-auto pb-1">
              {[
                { id: 'families', label: 'families & parent_accounts' },
                { id: 'devices', label: 'devices & pairing_sessions' },
                { id: 'policy', label: 'policy_versions & device_policy_status' },
                { id: 'events', label: 'device_events & app_inventory' },
                { id: 'audit', label: 'audit_records & extra_time_grants' },
              ].map((tab) => (
                <button
                  key={tab.id}
                  onClick={() => setActiveSchemaTab(tab.id as any)}
                  className={`px-3 py-1.5 rounded-lg text-xs font-semibold whitespace-nowrap transition-all ${
                    activeSchemaTab === tab.id
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-900 text-slate-400 hover:text-slate-200 border border-slate-800'
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>

            {/* Schema DDL & Field Inspector */}
            <div className="bg-slate-950 p-5 rounded-xl border border-slate-800 font-mono text-xs overflow-x-auto">
              {activeSchemaTab === 'families' && (
                <pre className="text-cyan-300 leading-relaxed">
{`-- Tenant Families Boundary
CREATE TABLE families (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Guardian Parent Accounts
CREATE TABLE parent_accounts (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    email VARCHAR(255) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'PRIMARY_GUARDIAN', -- PRIMARY_GUARDIAN, SECONDARY_GUARDIAN
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    mfa_secret VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_parents_family ON parent_accounts(family_id);`}
                </pre>
              )}

              {activeSchemaTab === 'devices' && (
                <pre className="text-emerald-300 leading-relaxed">
{`-- Enrolled Child Devices with Verified Hardware Profile
CREATE TABLE devices (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    device_name VARCHAR(100) NOT NULL,
    hardware_model VARCHAR(100) NOT NULL,
    os_version VARCHAR(50) NOT NULL,
    sdk_int INT NOT NULL,
    agent_version VARCHAR(50) NOT NULL,
    provisioning_mode VARCHAR(40) NOT NULL, -- STANDARD_COMPANION, DEVICE_OWNER, PROFILE_OWNER
    enrollment_status VARCHAR(40) NOT NULL, -- ENROLLED, SETUP_INCOMPLETE, REVOKED, DECOMMISSIONED
    capability_profile JSONB NOT NULL,     -- Verified hardware and API flags
    device_secret_hash VARCHAR(255) NOT NULL,
    last_seen_at TIMESTAMPTZ,
    health_status VARCHAR(30) NOT NULL DEFAULT 'SETUP_INCOMPLETE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_devices_family ON devices(family_id);

-- One-Time Ephemeral Pairing Sessions
CREATE TABLE pairing_sessions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    token_hash VARCHAR(255) UNIQUE NOT NULL,
    created_by_parent_id UUID NOT NULL REFERENCES parent_accounts(id),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    claimed_by_device_id UUID REFERENCES devices(id),
    attempts INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_pairing_lookup ON pairing_sessions(token_hash, expires_at);`}
                </pre>
              )}

              {activeSchemaTab === 'policy' && (
                <pre className="text-amber-300 leading-relaxed">
{`-- Versioned Immutable Policies
CREATE TABLE policy_versions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    version INT NOT NULL,
    schema_version VARCHAR(20) NOT NULL DEFAULT '1.0',
    policy_payload JSONB NOT NULL,
    checksum_sha256 VARCHAR(64) NOT NULL,
    created_by_parent_id UUID REFERENCES parent_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(family_id, version)
);
CREATE INDEX idx_policy_versions ON policy_versions(family_id, version DESC);

-- Granular Device Policy Acknowledgement State
CREATE TABLE device_policy_status (
    device_id UUID PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE,
    acknowledged_version INT NOT NULL,
    applied_version INT NOT NULL,
    effective_status VARCHAR(40) NOT NULL, -- APPLIED, DEGRADED, UNSUPPORTED_OVERRIDE
    degraded_reasons JSONB,
    acknowledged_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);`}
                </pre>
              )}

              {activeSchemaTab === 'events' && (
                <pre className="text-purple-300 leading-relaxed">
{`-- Device Operational & Lifecycle Events (Idempotent Ingestion)
CREATE TABLE device_events (
    id UUID PRIMARY KEY, -- Provided by agent (UUIDv4)
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    event_type VARCHAR(60) NOT NULL, -- APP_INSTALLED, APP_UNINSTALLED, PERMISSION_REVOKED
    dedupe_key VARCHAR(255) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_late BOOLEAN NOT NULL DEFAULT FALSE,
    payload JSONB NOT NULL,
    UNIQUE(device_id, dedupe_key)
);
CREATE INDEX idx_device_events_feed ON device_events(family_id, occurred_at DESC);

-- App Inventory Snapshots
CREATE TABLE app_inventory_snapshots (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    inventory_version INT NOT NULL,
    package_name VARCHAR(255) NOT NULL,
    app_label VARCHAR(255) NOT NULL,
    version_name VARCHAR(100),
    is_system_app BOOLEAN NOT NULL DEFAULT FALSE,
    first_detected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(device_id, package_name)
);`}
                </pre>
              )}

              {activeSchemaTab === 'audit' && (
                <pre className="text-sky-300 leading-relaxed">
{`-- Append-Only Audit Trail
CREATE TABLE audit_records (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    actor_id VARCHAR(100) NOT NULL,
    actor_type VARCHAR(30) NOT NULL, -- PARENT, DEVICE, SYSTEM
    action VARCHAR(80) NOT NULL,      -- PAIRING_CLAIMED, POLICY_PUBLISHED, EXTRA_TIME_GRANTED
    target_resource VARCHAR(100) NOT NULL,
    outcome VARCHAR(20) NOT NULL,     -- SUCCESS, REJECTED, FAILURE
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_audit_family ON audit_records(family_id, created_at DESC);

-- Temporary Extra-Time Grants
CREATE TABLE extra_time_grants (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    package_name VARCHAR(255) NOT NULL,
    granted_seconds INT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    approved_by UUID NOT NULL REFERENCES parent_accounts(id),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);`}
                </pre>
              )}
            </div>
          </div>
        )}

        {/* TAB 8: API CONTRACTS */}
        {activeTab === 'api_contracts' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center gap-2 text-white font-bold text-base">
                <Terminal className="w-5 h-5 text-emerald-400" />
                <span>REST API Specifications & Contract Standards</span>
              </div>
              <p className="text-xs text-slate-300">
                All endpoints operate under TLS 1.3, RFC 7807 problem details error formatting, and mandatory
                Idempotency-Key headers for batch mutations.
              </p>
            </div>

            {/* Endpoints Catalog */}
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {[
                {
                  method: 'POST',
                  path: '/v1/families/{id}/pairing-sessions',
                  desc: 'Generate one-time 15-minute pairing token and QR code representation.',
                  auth: 'Parent Session (Family Admin)',
                  screens: 'P06'
                },
                {
                  method: 'POST',
                  path: '/v1/device-enrollments/claim',
                  desc: 'Exchange pairing token and verified hardware capability profile for scoped device credentials.',
                  auth: 'Ephemeral Pairing Token',
                  screens: 'C02'
                },
                {
                  method: 'POST',
                  path: '/v1/devices/{id}/events:batch',
                  desc: 'Idempotent batch upload of app changes, permission shifts, and health signals.',
                  auth: 'Device Credential (HMAC)',
                  screens: 'P15, C03'
                },
                {
                  method: 'GET',
                  path: '/v1/devices/{id}/policy',
                  desc: 'Fetch effective policy version compiled against device verified capability profile.',
                  auth: 'Device Credential (HMAC)',
                  screens: 'P21, C04'
                },
                {
                  method: 'POST',
                  path: '/v1/devices/{id}/policy-ack',
                  desc: 'Acknowledge applied, degraded, or unsupported policy actions with error descriptors.',
                  auth: 'Device Credential (HMAC)',
                  screens: 'C04'
                },
                {
                  method: 'PUT',
                  path: '/v1/families/{id}/policy',
                  desc: 'Publish new family policy revision (triggers policy version increment and FCM push).',
                  auth: 'Parent Session (MFA)',
                  screens: 'P18, P19, P20'
                },
                {
                  method: 'POST',
                  path: '/v1/devices/{id}/extra-time-requests',
                  desc: 'Child submits time-bounded extra time request for blocked app.',
                  auth: 'Device Credential',
                  screens: 'C07, C08'
                },
                {
                  method: 'POST',
                  path: '/v1/devices/{id}/extra-time-grants',
                  desc: 'Approve time-bounded extra time for a specific application on a specific device.',
                  auth: 'Parent Session (MFA)',
                  screens: 'P29, P30'
                },
                {
                  method: 'DELETE',
                  path: '/v1/devices/{id}/enrollment',
                  desc: 'Immediately revoke device credentials and initiate unpair decommissioning.',
                  auth: 'Parent Session (MFA)',
                  screens: 'P16'
                },
              ].map((ep, i) => (
                <div key={i} className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                  <div className="flex items-center justify-between">
                    <span className="font-mono font-bold text-xs px-2 py-0.5 rounded bg-slate-950 border border-slate-800 text-white">
                      {ep.method}
                    </span>
                    <span className="text-[10px] text-indigo-300 font-mono">Screens: {ep.screens}</span>
                  </div>
                  <div className="font-mono text-xs font-semibold text-cyan-300">{ep.path}</div>
                  <p className="text-xs text-slate-300">{ep.desc}</p>
                </div>
              ))}
            </div>

            {/* RFC 7807 Error Response Sample */}
            <div className="p-5 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
              <span className="text-xs font-bold text-slate-300 uppercase tracking-wider">
                Standard RFC 7807 Error Envelope Sample
              </span>
              <pre className="p-4 rounded-xl bg-slate-950 border border-slate-800 font-mono text-xs text-rose-300 overflow-x-auto">
{`{
  "type": "https://api.familyguard.internal/errors/CAPABILITY_MISMATCH",
  "title": "Enforcement Capability Unavailable",
  "status": 422,
  "detail": "Requested action 'HARD_APP_SUSPEND' requires managed-device mode. Current device profile is 'STANDARD_COMPANION'.",
  "instance": "/v1/devices/8f6e4a2b/policy",
  "invalid_capabilities": ["setPackagesSuspended"]
}`}
              </pre>
            </div>
          </div>
        )}

        {/* TAB 9: SECURITY & DPDP ACT */}
        {activeTab === 'security_privacy' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center gap-2 text-white font-bold text-base">
                <Lock className="w-5 h-5 text-indigo-400" />
                <span>Security Threat Modeling & Indian DPDP Act Compliance</span>
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                Comprehensive STRIDE threat model covering credential hijacking, cross-family tampering, replay attacks,
                and regulatory data protection under India's Digital Personal Data Protection Act (DPDP) 2023.
              </p>
            </div>

            {/* STRIDE Threats & Controls */}
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-indigo-400 uppercase">Pairing Hijack & Replay (STRIDE: Spoofing)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Attacker scans or brute-forces pairing QR codes to inject a rogue device into a family.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> 256-bit cryptographically secure token, 15-minute TTL, single-use invalidation upon claim, rate-limited attempts (max 3), and stored only as SHA-256 hashes. Verified via `UI-007`.
                </p>
              </div>

              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-indigo-400 uppercase">Cross-Tenant Leakage (STRIDE: Info Disclosure)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Broken Object Level Authorization (BOLA) exposes one parent's child events to another user.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> Strict family tenant scoping in API security filters. Every device/event query explicitly verifies `family_id` against the parent's verified session.
                </p>
              </div>

              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-indigo-400 uppercase">Local Policy Tampering (STRIDE: Tampering)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Minor modifies local SQLite rule database or intercepts HTTP traffic to remove block rules.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> TLS 1.3 with certificate pinning. Policy payloads are signed with SHA-256 checksums verified before local cache storage in EncryptedSharedPreferences.
                </p>
              </div>

              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-indigo-400 uppercase">Event Flooding & Alert Fatigue (STRIDE: DoS)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Rapidly toggling apps generates millions of fake alerts to exhaust database and push quotas.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> Client-side rate limiting, bounded local outbox queue (max 500 events), batch API limits (max 50/call), and database deduplication on `(device_id, dedupe_key)`.
                </p>
              </div>
            </div>

            {/* UI Test Cases Matrix UI-001 through UI-016 */}
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-bold text-white uppercase tracking-wider flex items-center gap-2">
                  <CheckCircle2 className="w-4 h-4 text-emerald-400" /> UI Acceptance Test Cases (UI-001 to UI-016)
                </h3>
                <span className="text-xs text-slate-400">Mandatory Pass Conditions</span>
              </div>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
                {UI_TEST_CASES.map((tc) => (
                  <div key={tc.id} className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                    <div className="flex items-center justify-between">
                      <span className="font-mono font-bold text-indigo-400">{tc.id}</span>
                      <span className="text-[10px] text-slate-400 font-semibold">{tc.area}</span>
                    </div>
                    <p className="text-slate-300">{tc.passCondition}</p>
                  </div>
                ))}
              </div>
            </div>
          </div>
        )}

        {/* TAB 10: MILESTONES & ACCEPTANCE */}
        {activeTab === 'milestones' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-base">
                  <Calendar className="w-5 h-5 text-indigo-400" />
                  <span>Development Milestones & Strict Gating (M0 through M7)</span>
                </div>
                <span className="text-xs font-semibold px-2 py-1 rounded bg-amber-500/20 text-amber-300 border border-amber-500/30">
                  Milestone 0 Gated on Approval
                </span>
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                Development follows strict incremental execution. Development of <strong>Milestone 1</strong> shall
                commence only after the user/product owner reviews and explicitly signs off on these <strong>Milestone 0</strong> deliverables.
              </p>
            </div>

            {/* Milestones Accordion / Cards */}
            <div className="space-y-4">
              {MILESTONE_PLAN.map((m) => (
                <div
                  key={m.id}
                  className={`p-5 rounded-xl border transition-all ${
                    m.id === 'M0'
                      ? 'bg-indigo-950/30 border-indigo-500/50 shadow-xl'
                      : 'bg-slate-900 border-slate-800'
                  }`}
                >
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 pb-3 border-b border-slate-800/80">
                    <div className="flex items-center gap-3">
                      <span className="font-mono font-bold text-sm px-2.5 py-1 rounded-lg bg-slate-950 border border-slate-800 text-white">
                        {m.id}
                      </span>
                      <h4 className="text-sm font-bold text-white">{m.name}</h4>
                    </div>
                    <span
                      className={`px-2.5 py-1 text-xs font-semibold rounded-md ${
                        m.status === 'In Review'
                          ? 'bg-amber-500/20 text-amber-300 border border-amber-500/30'
                          : 'bg-slate-800 text-slate-400'
                      }`}
                    >
                      {m.status}
                    </span>
                  </div>

                  <div className="mt-3 space-y-3 text-xs">
                    <p className="text-slate-300 leading-relaxed">{m.scope}</p>

                    <div className="grid grid-cols-1 md:grid-cols-2 gap-4 pt-2">
                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Deliverables</span>
                        <ul className="text-slate-300 space-y-1 list-disc list-inside">
                          {m.deliverables.map((d, i) => (
                            <li key={i}>{d}</li>
                          ))}
                        </ul>
                      </div>

                      <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                        <span className="text-slate-400 uppercase font-semibold text-[10px]">Exit Acceptance Criteria</span>
                        <ul className="text-slate-300 space-y-1 list-disc list-inside">
                          {m.acceptanceCriteria.map((c, i) => (
                            <li key={i}>{c}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                </div>
              ))}
            </div>

            {/* Prompt for PO Approval */}
            <div className="p-6 bg-amber-950/20 border border-amber-500/30 rounded-2xl space-y-3">
              <span className="text-xs font-bold text-amber-400 uppercase tracking-wider flex items-center gap-1.5">
                <AlertTriangle className="w-4 h-4" /> Milestone 0 Approval Sign-Off Gated
              </span>
              <p className="text-xs text-slate-300 leading-relaxed">
                Per Rule 15 and Immediate Instructions, no application code will be generated until Milestone 0 is
                reviewed and explicitly approved. Please confirm approval of:
              </p>
              <ol className="text-xs text-slate-300 space-y-1 list-decimal list-inside font-medium">
                <li>Requirements Traceability Matrix with all 36 FRs mapped to 49 screens (P01–P38, C01–C11)</li>
                <li>Multi-module project repository layout (`app-parent`, `app-child`, `backend`, `core-model`)</li>
                <li>PostgreSQL 16 relational database schema & DDL</li>
                <li>API module breakdown & REST contracts</li>
                <li>Android Standard vs Managed capability matrix & honest limitations</li>
                <li>VPN vs DNS physical-device proof-of-concept test plan (TC-B01 to TC-B10)</li>
                <li>STRIDE threat model & Indian DPDP Act 2023 risk register</li>
              </ol>
            </div>
          </div>
        )}
      </main>

      {/* Footer Status Bar */}
      <footer className="border-t border-slate-800 bg-slate-900/60 px-6 py-3 flex flex-wrap items-center justify-between gap-3 text-xs text-slate-400">
        <div className="flex items-center gap-2">
          <span className="w-2 h-2 rounded-full bg-amber-400 animate-pulse" />
          <span>Milestone 0 Foundation Package Ready for Review</span>
        </div>
        <div className="flex items-center gap-4">
          <span className="text-slate-500">Spec File: <code className="text-slate-300">/docs/reconciled-specification.md</code></span>
          <span className="text-slate-500">Screens: 49 (38 Parent + 11 Child)</span>
          <span className="text-slate-500">Status: Gated on Approval</span>
        </div>
      </footer>
    </div>
  );
}
