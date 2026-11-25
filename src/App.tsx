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
  Eye,
  Play,
  Sliders,
  MessageSquare,
  Globe,
  Award,
  Download,
  Cloud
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
import { ParentAppShell } from './components/ParentAppShell';
import { ChildAppShell } from './components/ChildAppShell';
import { DesignSystemGallery } from './components/DesignSystemGallery';
import { Milestone1TestRunner } from './components/Milestone1TestRunner';
import { BackendConsole } from './components/BackendConsole';
import { DeviceManagementConsole } from './components/DeviceManagementConsole';
import { PolicyConsole } from './components/PolicyConsole';
import { RequestsConsole } from './components/RequestsConsole';
import { WebProtectionConsole } from './components/WebProtectionConsole';
import { ReleaseHardeningConsole } from './components/ReleaseHardeningConsole';
import { MobileApkDownloadsConsole } from './components/MobileApkDownloadsConsole';
import { LiveCloudFamilyConsole } from './components/LiveCloudFamilyConsole';
import { ErrorBoundary } from './components/ErrorBoundary';

type TabType =
  | 'live_cloud'
  | 'mobile_apks'
  | 'overview'
  | 'release_hardening'
  | 'web_protection'
  | 'requests_engine'
  | 'policy_engine'
  | 'device_management'
  | 'backend_console'
  | 'parent_shell'
  | 'child_shell'
  | 'design_system'
  | 'test_runner'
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
  const [activeTab, setActiveTab] = useState<TabType>('live_cloud');
  const [searchQuery, setSearchQuery] = useState('');
  const [priorityFilter, setPriorityFilter] = useState<'ALL' | 'P0' | 'P1' | 'P2'>('ALL');
  const [selectedReq, setSelectedReq] = useState<Requirement | null>(null);
  const [selectedScreen, setSelectedScreen] = useState<ScreenSpec | null>(null);
  const [screenFilterApp, setScreenFilterApp] = useState<'ALL' | 'Parent' | 'Child'>('ALL');
  const [activeSeqDiagram, setActiveSeqDiagram] = useState<'pairing' | 'events' | 'policy' | 'extra_time'>('pairing');
  const [activeSchemaTab, setActiveSchemaTab] = useState<'families' | 'devices' | 'policy' | 'events' | 'audit'>('devices');
  const [showAboutIpModal, setShowAboutIpModal] = useState(false);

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

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col font-sans selection:bg-indigo-600 selection:text-white">
      {/* Top Banner / Navigation Header */}
      <header className="border-b border-slate-800 bg-slate-900/90 backdrop-blur-md sticky top-0 z-50 px-6 py-3.5 flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-gradient-to-tr from-emerald-600 to-indigo-600 flex items-center justify-center shadow-lg shadow-emerald-500/20">
            <Shield className="w-5 h-5 text-white" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-base font-bold tracking-tight text-white">FamilyGuard™ Platform Console</h1>
              <span className="px-2 py-0.5 text-xs font-semibold uppercase tracking-wider rounded-md bg-emerald-500/20 text-emerald-300 border border-emerald-500/30">
                v3.0
              </span>
            </div>
            <p className="text-xs text-slate-400">Zero-Cost Starter Tier Hybrid Sync · Unified Single APK · ECDSA P-256 · 256-Bit Pairing · P0–P2 Complete</p>
          </div>
        </div>

        {/* Global Navigation Tabs */}
        <nav className="flex items-center gap-1 overflow-x-auto py-1 scrollbar-none">
          {[
            { id: 'live_cloud', label: 'Live Cloud Console', icon: Cloud, badge: 'Live' },
            { id: 'mobile_apks', label: 'Unified APK', icon: Download, badge: 'v3.0' },
            { id: 'release_hardening', label: 'Hardening & Release', icon: Award, badge: 'M7 Live' },
            { id: 'web_protection', label: 'Web Protection & POC', icon: Globe, badge: 'M6 Live' },
            { id: 'requests_engine', label: 'Requests & Approvals', icon: MessageSquare, badge: 'M5 Live' },
            { id: 'policy_engine', label: 'Policy & Rules Engine', icon: Sliders, badge: 'M4 Live' },
            { id: 'device_management', label: 'Device & Pairing Engine', icon: Smartphone, badge: 'M3 Live' },
            { id: 'backend_console', label: 'Backend API (Legacy Ref)', icon: Server, badge: 'ADR-001 Ref' },
            { id: 'parent_shell', label: 'Parent App Shell', icon: Smartphone, badge: '38 Screens' },
            { id: 'child_shell', label: 'Child App Shell', icon: Shield, badge: '11 Screens' },
            { id: 'test_runner', label: 'Test Suites', icon: Activity, badge: '100 Tests' },
            { id: 'design_system', label: 'Design Tokens', icon: Palette },
            { id: 'overview', label: 'Architecture', icon: Compass },
            { id: 'rtm', label: 'RTM (36 FRs)', icon: FileText },
            { id: 'screens', label: '49 Screens Spec', icon: Eye },
            { id: 'feasibility', label: 'Android Feasibility', icon: AlertOctagon },
            { id: 'filtering_poc', label: 'VPN vs DNS POC', icon: Wifi },
            { id: 'database', label: 'Database DDL (Legacy Ref)', icon: Database },
            { id: 'api_contracts', label: 'OpenAPI Spec', icon: Terminal },
            { id: 'security_privacy', label: 'Security & DPDP', icon: Lock },
            { id: 'milestones', label: 'Roadmap & Gates', icon: Calendar },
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
        {/* TAB: LIVE CLOUD FAMILY CONSOLE (FIREBASE) */}
        {activeTab === 'live_cloud' && (
          <ErrorBoundary>
            <LiveCloudFamilyConsole />
          </ErrorBoundary>
        )}

        {/* TAB: MOBILE APK DOWNLOADS */}
        {activeTab === 'mobile_apks' && <MobileApkDownloadsConsole />}

        {/* TAB: RELEASE HARDENING & GOOGLE PLAY DECLARATIONS (M7) */}
        {activeTab === 'release_hardening' && <ReleaseHardeningConsole />}

        {/* TAB: WEB PROTECTION & POC (M6) */}
        {activeTab === 'web_protection' && <WebProtectionConsole />}

        {/* TAB: REQUESTS & APPROVALS (M5) */}
        {activeTab === 'requests_engine' && <RequestsConsole />}

        {/* TAB: POLICY MANAGEMENT & RULES (M4) */}
        {activeTab === 'policy_engine' && <PolicyConsole />}

        {/* TAB: DEVICE MANAGEMENT & PAIRING (M3) */}
        {activeTab === 'device_management' && <DeviceManagementConsole />}

        {/* TAB: BACKEND CONSOLE (LEGACY REFERENCE PER ADR-001) */}
        {activeTab === 'backend_console' && (
          <div className="space-y-4">
            <div className="rounded-xl bg-amber-950/30 border border-amber-500/30 px-4 py-3 text-xs text-amber-200">
              <strong>ADR-001 Notice (Legacy / Reference Only):</strong> FamilyGuard™ v3.0 uses Firebase Auth + Cloud Firestore (Zero-Cost Starter Tier) and Encrypted LAN as the sole authoritative backend. This Spring Boot simulator is retained strictly for architectural reference.
            </div>
            <BackendConsole />
          </div>
        )}

        {/* TAB: PARENT APP SHELL */}
        {activeTab === 'parent_shell' && <ParentAppShell />}

        {/* TAB: CHILD APP SHELL */}
        {activeTab === 'child_shell' && <ChildAppShell />}

        {/* TAB: DESIGN SYSTEM & TOKENS */}
        {activeTab === 'design_system' && <DesignSystemGallery />}

        {/* TAB: TEST RUNNER */}
        {activeTab === 'test_runner' && <Milestone1TestRunner />}

        {/* TAB: OVERVIEW */}
        {activeTab === 'overview' && (
          <div className="space-y-6">
            <div className="bg-gradient-to-r from-cyan-950/70 via-slate-900 to-slate-900 border border-cyan-500/30 rounded-2xl p-6 shadow-xl relative overflow-hidden">
              <div className="absolute top-0 right-0 w-80 h-80 bg-cyan-500/10 rounded-full blur-3xl pointer-events-none" />
              <div className="flex items-start gap-4">
                <div className="p-3 rounded-xl bg-cyan-500/20 text-cyan-400 border border-cyan-500/30">
                  <Info className="w-6 h-6" />
                </div>
                <div className="space-y-2">
                  <h2 className="text-lg font-bold text-white tracking-wide">
                    FamilyGuard Architecture Foundation (Milestone 2 Operational)
                  </h2>
                  <p className="text-sm text-slate-300 leading-relaxed">
                    The platform unifies Android parent and child companion applications with a Spring Boot and PostgreSQL backend.
                    Milestone 2 delivers the authoritative cloud plane: Flyway schema migrations, cryptographic JWT authentication,
                    multi-tenant family workspaces, child profiles, and strict tenant isolation (BOLA attack prevention).
                  </p>
                  <div className="grid grid-cols-1 md:grid-cols-3 gap-4 pt-3">
                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-cyan-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 1. DUAL ENFORCEMENT MODES
                      </div>
                      <p className="text-xs text-slate-300">
                        Standard Companion and Managed Device Owner modes operate via separate adapters. Mode is platform-verified.
                      </p>
                    </div>

                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-amber-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 2. GATED FILTERING POC
                      </div>
                      <p className="text-xs text-slate-300">
                        Physical POC test plan (TC-B01 to TC-B10) compares local TUN vs DoT. Zero HTTPS interception.
                      </p>
                    </div>

                    <div className="p-4 rounded-xl bg-slate-900/90 border border-slate-800">
                      <div className="flex items-center gap-2 text-emerald-400 font-semibold text-xs mb-1">
                        <CheckCircle2 className="w-4 h-4" /> 3. PRIVATE-FIRST ROLLOUT
                      </div>
                      <p className="text-xs text-slate-300">
                        Private testing (10–25 families) precedes public Play Store submission. Zero unverified marketing claims.
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-4 gap-4">
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800">
                <span className="text-xs text-slate-400 uppercase font-semibold">Backend Engine</span>
                <div className="text-xl font-black text-cyan-400 mt-1">Spring Boot 3.3</div>
                <span className="text-[11px] text-slate-500">Java 21 + Flyway Migrations</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800">
                <span className="text-xs text-slate-400 uppercase font-semibold">Database Schema</span>
                <div className="text-xl font-black text-white mt-1">PostgreSQL 16</div>
                <span className="text-[11px] text-slate-500">11 Relational Tables</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800">
                <span className="text-xs text-slate-400 uppercase font-semibold">Tenant Security</span>
                <div className="text-xl font-black text-emerald-400 mt-1">BOLA Protected</div>
                <span className="text-[11px] text-emerald-400/70">RFC 7807 Cross-Tenant Filter</span>
              </div>
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800">
                <span className="text-xs text-slate-400 uppercase font-semibold">Integration Tests</span>
                <div className="text-xl font-black text-emerald-400 mt-1">13 / 13 Passed</div>
                <span className="text-[11px] text-emerald-400/70">100% Pass Rate</span>
              </div>
            </div>
          </div>
        )}

        {/* TAB: RTM */}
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
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-9 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-cyan-500"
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
                        ? 'bg-cyan-600 text-white shadow'
                        : 'bg-slate-800 text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {p}
                  </button>
                ))}
              </div>
            </div>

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
                            <span className="font-bold text-white group-hover:text-cyan-400 transition-colors font-mono">
                              {req.id}
                            </span>
                            <span
                              className={`px-1.5 py-0.5 rounded text-[10px] font-bold ${
                                req.priority === 'P0'
                                  ? 'bg-cyan-500/20 text-cyan-300 border border-cyan-500/30'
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
          </div>
        )}

        {/* TAB: SCREENS */}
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
                        ? 'bg-cyan-600 text-white shadow'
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
                  className="w-full bg-slate-950 border border-slate-800 rounded-lg pl-9 pr-3 py-1.5 text-xs text-slate-200 focus:outline-none focus:border-cyan-500"
                />
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
              {filteredScreens.map((screen) => (
                <div
                  key={screen.id}
                  onClick={() => setSelectedScreen(screen)}
                  className="p-4 rounded-xl bg-slate-900 border border-slate-800 hover:border-cyan-500/50 transition-all cursor-pointer group flex flex-col justify-between space-y-3"
                >
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between">
                      <div className="flex items-center gap-2">
                        <span className="font-mono font-bold text-sm text-cyan-400 group-hover:text-cyan-300">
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
                    <h4 className="text-sm font-bold text-white group-hover:text-cyan-200 transition-colors">
                      {screen.name}
                    </h4>
                    <p className="text-xs text-slate-300 line-clamp-2 leading-relaxed">{screen.purpose}</p>
                  </div>

                  <div className="pt-2 border-t border-slate-800/80 flex items-center justify-between text-[11px]">
                    <span className="font-mono text-cyan-300/80 truncate max-w-[200px]">{screen.apiTarget}</span>
                    <span className="text-cyan-400 font-semibold group-hover:translate-x-0.5 transition-transform flex items-center gap-0.5">
                      Details <ChevronRight className="w-3 h-3" />
                    </span>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* TAB: FEASIBILITY */}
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
          </div>
        )}

        {/* TAB: FILTERING POC */}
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
          </div>
        )}

        {/* TAB: DATABASE */}
        {activeTab === 'database' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-base">
                  <Database className="w-5 h-5 text-indigo-400" />
                  <span>PostgreSQL 16 Relational Schema (Legacy / Non-Authoritative Reference — ADR-001)</span>
                </div>
                <span className="text-xs font-mono px-2 py-1 rounded bg-amber-500/20 text-amber-300 border border-amber-500/30">
                  Reference Only · Firestore is Authoritative
                </span>
              </div>
              <p className="text-xs text-slate-300">
                Authoritative persistence layer storing family tenants, verified device profiles, immutable policy
                revisions, idempotent device events, and append-only audit records.
              </p>
            </div>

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
                      ? 'bg-cyan-600 text-white'
                      : 'bg-slate-900 text-slate-400 hover:text-slate-200 border border-slate-800'
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>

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
    role VARCHAR(30) NOT NULL DEFAULT 'PRIMARY_GUARDIAN',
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
    provisioning_mode VARCHAR(40) NOT NULL,
    enrollment_status VARCHAR(40) NOT NULL,
    capability_profile JSONB NOT NULL,
    device_secret_hash VARCHAR(255) NOT NULL,
    last_seen_at TIMESTAMPTZ,
    health_status VARCHAR(30) NOT NULL DEFAULT 'SETUP_INCOMPLETE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_devices_family ON devices(family_id);`}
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
CREATE INDEX idx_policy_versions ON policy_versions(family_id, version DESC);`}
                </pre>
              )}

              {activeSchemaTab === 'events' && (
                <pre className="text-purple-300 leading-relaxed">
{`-- Device Operational & Lifecycle Events (Idempotent Ingestion)
CREATE TABLE device_events (
    id UUID PRIMARY KEY,
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    event_type VARCHAR(60) NOT NULL,
    dedupe_key VARCHAR(255) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_late BOOLEAN NOT NULL DEFAULT FALSE,
    payload JSONB NOT NULL,
    UNIQUE(device_id, dedupe_key)
);
CREATE INDEX idx_device_events_feed ON device_events(family_id, occurred_at DESC);`}
                </pre>
              )}

              {activeSchemaTab === 'audit' && (
                <pre className="text-sky-300 leading-relaxed">
{`-- Append-Only Audit Trail
CREATE TABLE audit_records (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    actor_id VARCHAR(100) NOT NULL,
    actor_type VARCHAR(30) NOT NULL,
    action VARCHAR(80) NOT NULL,
    target_resource VARCHAR(100) NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_audit_family ON audit_records(family_id, created_at DESC);`}
                </pre>
              )}
            </div>
          </div>
        )}

        {/* TAB: API CONTRACTS */}
        {activeTab === 'api_contracts' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center gap-2 text-white font-bold text-base">
                <Terminal className="w-5 h-5 text-cyan-400" />
                <span>OpenAPI 3.1 REST API Contracts (File: /specs/openapi.yaml)</span>
              </div>
              <p className="text-xs text-slate-300">
                All endpoints operate under TLS 1.3, RFC 7807 problem details error formatting, and mandatory
                Idempotency-Key headers for batch mutations.
              </p>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {[
                { method: 'POST', path: '/v1/auth/register', desc: 'Guardian registration with DPDP consent and family workspace creation.', auth: 'Public', screens: 'P02' },
                { method: 'POST', path: '/v1/auth/login', desc: 'Authenticate guardian credentials and issue 15-min JWT token.', auth: 'Public', screens: 'P01' },
                { method: 'POST', path: '/v1/families', desc: 'Create family workspace boundary.', auth: 'Guardian JWT', screens: 'P04' },
                { method: 'GET', path: '/v1/families/{familyId}', desc: 'Fetch family members and children. Cross-tenant access forbidden.', auth: 'Guardian JWT', screens: 'P09, P33' },
                { method: 'POST', path: '/v1/families/{familyId}/children', desc: 'Add child profile with privacy-preserving age band.', auth: 'Guardian JWT', screens: 'P05' },
                { method: 'POST', path: '/v1/families/{id}/pairing-sessions', desc: 'Issue 15-min ephemeral pairing QR token.', auth: 'Guardian JWT', screens: 'P06' },
                { method: 'POST', path: '/v1/device-enrollments/claim', desc: 'Child claims pairing session with capability profile.', auth: 'Ephemeral Token', screens: 'C02' },
                { method: 'DELETE', path: '/v1/devices/{id}/enrollment', desc: 'Unpair device and revoke credentials immediately.', auth: 'Guardian (MFA)', screens: 'P16' },
              ].map((ep, i) => (
                <div key={i} className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                  <div className="flex items-center justify-between">
                    <span className="font-mono font-bold text-xs px-2 py-0.5 rounded bg-slate-950 border border-slate-800 text-white">
                      {ep.method}
                    </span>
                    <span className="text-[10px] text-cyan-300 font-mono">Screens: {ep.screens}</span>
                  </div>
                  <div className="font-mono text-xs font-semibold text-cyan-300">{ep.path}</div>
                  <p className="text-xs text-slate-300">{ep.desc}</p>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* TAB: SECURITY & DPDP */}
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

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-cyan-400 uppercase">Pairing Hijack & Replay (STRIDE: Spoofing)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Attacker scans or brute-forces pairing QR codes to inject a rogue device into a family.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> 256-bit cryptographically secure token, 15-minute TTL, single-use invalidation upon claim, rate-limited attempts (max 3), and stored only as SHA-256 hashes.
                </p>
              </div>

              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-cyan-400 uppercase">Cross-Tenant Leakage (STRIDE: Info Disclosure)</span>
                <p className="text-xs text-slate-300">
                  <strong>Threat:</strong> Broken Object Level Authorization (BOLA) exposes one parent's child events to another user.
                </p>
                <p className="text-xs text-slate-400">
                  <strong>Defense:</strong> Strict family tenant scoping in API security filters. Every device/event query explicitly verifies `family_id` against the parent's verified session.
                </p>
              </div>
            </div>
          </div>
        )}

        {/* TAB: MILESTONES */}
        {activeTab === 'milestones' && (
          <div className="space-y-6">
            <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-white font-bold text-base">
                  <Calendar className="w-5 h-5 text-cyan-400" />
                  <span>Development Milestones Progression (M0 to M7)</span>
                </div>
                <span className="text-xs font-semibold px-2 py-1 rounded bg-indigo-500/20 text-indigo-300 border border-indigo-500/30">
                  Milestone 4 Completed & Verified
                </span>
              </div>
              <p className="text-sm text-slate-300 leading-relaxed">
                Development follows strict incremental execution. Milestone 0 established architecture; Milestone 1 delivered the
                design foundation & shells; Milestone 2 delivered the backend foundation, Flyway migrations, and JWT security; Milestone 3 delivered
                the Pairing Engine and Android Hardware Capability Negotiator; Milestone 4 delivers Policy Versioning, Screen Time Budgets, Bedtime Curfews,
                Emergency Instant Locks, and Dual-Mode Android Enforcement.
              </p>
            </div>

            <div className="space-y-4">
              {MILESTONE_PLAN.map((m) => (
                <div
                  key={m.id}
                  className={`p-5 rounded-xl border transition-all ${
                    m.id === 'M4'
                      ? 'bg-indigo-950/20 border-indigo-500/50 shadow-xl'
                      : m.id === 'M3' || m.id === 'M2' || m.id === 'M1' || m.id === 'M0'
                      ? 'bg-slate-900/90 border-slate-800'
                      : 'bg-slate-900/60 border-slate-800/60'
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
                        m.id === 'M0' || m.id === 'M1' || m.id === 'M2' || m.id === 'M3' || m.id === 'M4' || m.id === 'M5' || m.id === 'M6' || m.id === 'M7'
                          ? 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/30'
                          : 'bg-slate-800 text-slate-400'
                      }`}
                    >
                      {m.id === 'M0'
                        ? 'Approved'
                        : 'Completed & Verified'}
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
          </div>
        )}
      </main>

      {/* Rev 1.3 IP & Copyright Footer */}
      <footer className="border-t border-slate-800 bg-slate-900/60 px-6 py-3 flex flex-wrap items-center justify-between gap-3 text-xs text-slate-400">
        <div className="flex flex-wrap items-center gap-3">
          <span className="font-semibold text-slate-200">
            Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
          </span>
          <span aria-hidden="true" className="text-slate-600">·</span>
          <span>FamilyGuard™ v3.0 P0 (Zero-Cost Starter Tier)</span>
        </div>
        <div className="flex flex-wrap items-center gap-4">
          <span className="text-slate-500">DPDP / GDPR: <code className="text-slate-300">FG30-FR-030 Export &amp; Erasure</code></span>
          <button
            type="button"
            onClick={() => setShowAboutIpModal(true)}
            className="text-indigo-300 hover:text-indigo-200 underline underline-offset-2 cursor-pointer"
          >
            About &amp; IP Protection Notices
          </button>
        </div>
      </footer>

      {showAboutIpModal && (
        <div className="fixed inset-0 z-50 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-xl bg-slate-900 border border-slate-800 p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-white">
                About FamilyGuard™ v3.0 P0 · IP &amp; Legal Notices
              </h3>
              <button
                type="button"
                onClick={() => setShowAboutIpModal(false)}
                className="text-slate-400 hover:text-white text-xs cursor-pointer"
              >
                Close
              </button>
            </div>
            <div className="space-y-3 text-xs text-slate-300 leading-relaxed">
              <p className="font-semibold text-white">
                Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
              </p>
              <p>
                <strong>Trademark Notice:</strong> FamilyGuard™ is an unregistered trademark claimed by Gunjan Bhatjiwale. All original source code, architecture, unified APK workflows, cryptographic policy schemas, and UI assets are proprietary works of Gunjan Bhatjiwale unless otherwise attributed.
              </p>
              <p>
                <strong>Zero-Cost Starter Tier Disclosure:</strong> FamilyGuard™ v3.0 operates exclusively on Firebase Authentication and Cloud Firestore Starter Tier free quotas plus local encrypted LAN sync, without Cloud Functions or paid third-party services.
              </p>
              <p className="text-slate-400">
                <strong>Third-Party Open-Source Notices:</strong> Built with React, Vite, Tailwind CSS, Lucide Icons, Firebase JS SDK, Android Jetpack Compose, AndroidX CameraX, and ZXing (Apache 2.0 / MIT). All third-party trademarks belong to their respective owners. See <span className="font-mono">/docs/SBOM_DEPENDENCY_REGISTER.md</span> and <span className="font-mono">/docs/IP_ASSET_REGISTER.md</span>.
              </p>
            </div>
            <div className="flex justify-end">
              <button
                type="button"
                onClick={() => setShowAboutIpModal(false)}
                className="px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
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
