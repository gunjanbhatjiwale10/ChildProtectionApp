import React, { useState, useEffect } from 'react';
import {
  Globe,
  Shield,
  ShieldAlert,
  ShieldCheck,
  Lock,
  Wifi,
  Search,
  CheckCircle2,
  XCircle,
  AlertTriangle,
  Server,
  Smartphone,
  Layers,
  ArrowRight,
  Plus,
  Trash2,
  Play,
  RotateCcw,
  Zap,
  Info,
  Sliders,
  Terminal,
  Activity,
  FileCheck
} from 'lucide-react';
import {
  ApiEngine,
  db,
  WebCategory,
  DomainRuleConfig,
  DomainRulesRecord,
  CURATED_DOMAIN_CATEGORIES,
  MANDATORY_SAFETY_CATEGORIES
} from '../backend/apiEngine';

export function WebProtectionConsole() {
  // Session State
  const [guardianToken, setGuardianToken] = useState<string>('');
  const [familyId, setFamilyId] = useState<string>('');
  const [childId, setChildId] = useState<string>('');
  const [deviceId, setDeviceId] = useState<string>('');
  const [deviceToken, setDeviceToken] = useState<string>('');
  const [initialized, setInitialized] = useState<boolean>(false);

  // Domain Rules State
  const [rules, setRules] = useState<DomainRulesRecord | null>(null);
  const [blockedCategories, setBlockedCategories] = useState<WebCategory[]>([
    'ADULT',
    'GAMBLING',
    'WEAPONS',
    'MALWARE_PHISHING',
    'SOCIAL_MEDIA'
  ]);
  const [customBlockedInput, setCustomBlockedInput] = useState<string>('');
  const [customAllowedInput, setCustomAllowedInput] = useState<string>('');
  const [customBlockedList, setCustomBlockedList] = useState<string[]>(['reddit.com', 'discord.com']);
  const [customAllowedList, setCustomAllowedList] = useState<string[]>(['youtube.com', 'wikipedia.org']);
  const [safeSearch, setSafeSearch] = useState<boolean>(true);
  const [blockDirectIp, setBlockDirectIp] = useState<boolean>(true);
  const [filterMode, setFilterMode] = useState<'LOCAL_VPN' | 'PRIVATE_DNS' | 'HYBRID'>('LOCAL_VPN');
  const [statusMessage, setStatusMessage] = useState<string>('');

  // DNS Simulator State
  const [simDomain, setSimDomain] = useState<string>('pornhub.com');
  const [simResult, setSimResult] = useState<any>(null);
  const [isSimulating, setIsSimulating] = useState<boolean>(false);

  // Web Events Stream
  const [webEvents, setWebEvents] = useState<any[]>([]);

  // POC Benchmark Tab
  const [activeSubTab, setActiveSubTab] = useState<'rules' | 'simulator' | 'poc_scorecard' | 'events'>('simulator');
  const benchmarkSuite = ApiEngine.getPocBenchmarkSuite();

  // Bootstrap session
  useEffect(() => {
    // Register guardian Rajesh Sharma
    const regRes = ApiEngine.register({
      email: 'rajesh.web@familyguard.net',
      password: 'SecurePassword123!',
      fullName: 'Rajesh Sharma',
      acceptTermsAndPrivacy: true,
      familyName: 'Sharma Family'
    });
    const gToken = regRes.body.accessToken;
    const fId = regRes.body.parent.familyId;
    setGuardianToken(gToken);
    setFamilyId(fId);

    // Add Child
    const cRes = ApiEngine.addChild(
      fId,
      { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
      `Bearer ${gToken}`
    );
    const cId = cRes.body.id;
    setChildId(cId);

    // Enroll Device
    const pSession = ApiEngine.createPairingSession(fId, cId, `Bearer ${gToken}`).body;
    const eRes = ApiEngine.claimDeviceEnrollment({
      token: pSession.token,
      hardwareModel: 'Pixel 8a',
      osVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.2.0',
      isDeviceOwner: false
    });
    const dId = eRes.body.deviceId;
    const dToken = eRes.body.deviceJwt;
    setDeviceId(dId);
    setDeviceToken(dToken);

    // Initial domain rules
    const rRes = ApiEngine.getDomainRules(fId, cId, `Bearer ${gToken}`);
    if (rRes.status === 200) {
      setRules(rRes.body);
      setBlockedCategories(rRes.body.config.blockedCategories);
      setCustomBlockedList(rRes.body.config.customBlockedDomains);
      setCustomAllowedList(rRes.body.config.customAllowedDomains);
      setSafeSearch(rRes.body.config.safeSearchEnforced);
      setBlockDirectIp(rRes.body.config.blockDirectIpAccess);
      setFilterMode(rRes.body.config.filterMode);
    }

    setInitialized(true);
  }, []);

  const handleSavePolicy = () => {
    if (!familyId || !childId || !guardianToken) return;
    const res = ApiEngine.updateDomainRules(
      familyId,
      childId,
      {
        blockedCategories,
        customBlockedDomains: customBlockedList,
        customAllowedDomains: customAllowedList,
        safeSearchEnforced: safeSearch,
        blockDirectIpAccess: blockDirectIp,
        filterMode
      },
      `Bearer ${guardianToken}`
    );

    if (res.status === 200) {
      setRules(res.body);
      setStatusMessage(`Policy saved: Version ${res.body.version} active across child devices.`);
      setTimeout(() => setStatusMessage(''), 4000);
    }
  };

  const handleToggleCategory = (cat: WebCategory) => {
    if (MANDATORY_SAFETY_CATEGORIES.includes(cat)) {
      // Mandatory cannot be disabled
      setStatusMessage(`Category '${cat}' is a mandatory child safety protection and cannot be disabled.`);
      setTimeout(() => setStatusMessage(''), 3000);
      return;
    }
    if (blockedCategories.includes(cat)) {
      setBlockedCategories(blockedCategories.filter((c) => c !== cat));
    } else {
      setBlockedCategories([...blockedCategories, cat]);
    }
  };

  const handleAddBlockedDomain = () => {
    if (!customBlockedInput.trim()) return;
    const clean = customBlockedInput.toLowerCase().replace(/^(https?:\/\/)?(www\.)?/, '').trim();
    if (!customBlockedList.includes(clean)) {
      setCustomBlockedList([...customBlockedList, clean]);
    }
    setCustomBlockedInput('');
  };

  const handleRemoveBlockedDomain = (domain: string) => {
    setCustomBlockedList(customBlockedList.filter((d) => d !== domain));
  };

  const handleAddAllowedDomain = () => {
    if (!customAllowedInput.trim()) return;
    const clean = customAllowedInput.toLowerCase().replace(/^(https?:\/\/)?(www\.)?/, '').trim();
    if (!customAllowedList.includes(clean)) {
      setCustomAllowedList([...customAllowedList, clean]);
    }
    setCustomAllowedInput('');
  };

  const handleRemoveAllowedDomain = (domain: string) => {
    setCustomAllowedList(customAllowedList.filter((d) => d !== domain));
  };

  const handleSimulateDns = (overrideDomain?: string) => {
    const targetDomain = overrideDomain || simDomain;
    if (!targetDomain.trim() || !deviceId || !deviceToken) return;

    setIsSimulating(true);
    setTimeout(() => {
      const res = ApiEngine.resolveDnsQuery(
        deviceId,
        { domain: targetDomain },
        `Bearer ${deviceToken}`
      );
      setSimResult(res.body);
      setIsSimulating(false);

      // Auto log event
      if (res.status === 200) {
        ApiEngine.logWebFilterEvent(
          deviceId,
          {
            domain: targetDomain,
            action: res.body.action,
            reason: res.body.reason,
            category: res.body.category,
            filterMode
          },
          `Bearer ${deviceToken}`
        );

        // Refresh events list
        const evRes = ApiEngine.getFamilyWebEvents(familyId, `Bearer ${guardianToken}`);
        if (evRes.status === 200) {
          setWebEvents(evRes.body.events || []);
        }
      }
    }, 250);
  };

  return (
    <div className="space-y-6">
      {/* Top Banner */}
      <div className="p-6 bg-gradient-to-r from-slate-900 via-indigo-950/40 to-slate-900 rounded-2xl border border-indigo-500/30 shadow-xl flex flex-col md:flex-row md:items-center justify-between gap-4">
        <div>
          <div className="flex items-center gap-2">
            <span className="w-2.5 h-2.5 rounded-full bg-emerald-400 animate-pulse" />
            <h2 className="text-base font-bold text-white flex items-center gap-2">
              <Globe className="w-5 h-5 text-cyan-400" /> Milestone 6: Web Protection & POC Selection Engine
            </h2>
          </div>
          <p className="text-xs text-slate-400 mt-1 max-w-2xl leading-relaxed">
            Local packet-level DNS filtering and Private DNS (DoT) management. Evaluates the 10-point empirical POC scorecard (TC-B01 to TC-B10)
            with strict compliance: <strong>Zero TLS/HTTPS page content decryption</strong>.
          </p>
        </div>

        <div className="flex items-center gap-3">
          <div className="px-3.5 py-1.5 rounded-xl bg-cyan-500/10 border border-cyan-500/30 text-cyan-300 font-mono text-xs flex items-center gap-2">
            <Shield className="w-4 h-4 text-cyan-400" />
            <span>Mode: {filterMode === 'LOCAL_VPN' ? 'Local VPN (UDP 53)' : 'Private DNS (DoT)'}</span>
          </div>

          <div className="px-3.5 py-1.5 rounded-xl bg-emerald-500/15 border border-emerald-500/30 text-emerald-300 font-mono text-xs font-bold">
            Policy v{rules?.version || 1}
          </div>
        </div>
      </div>

      {/* Compliance Disclaimer Banner (Anti-AI Slop / Legal Requirement) */}
      <div className="p-4 bg-slate-900/90 rounded-xl border border-slate-800 flex items-start gap-3 text-xs text-slate-300">
        <Info className="w-5 h-5 text-indigo-400 shrink-0 mt-0.5" />
        <div className="space-y-1">
          <p className="font-semibold text-white">Zero HTTPS Decryption & Android Privacy Constitution:</p>
          <p className="text-slate-400 leading-relaxed">
            FamilyGuard enforces web safety strictly at the DNS hostname and network layer (intercepting port 53 UDP requests or configuring Android 9+ Private DNS DoT).
            In compliance with Indian DPDP Act 2023 and modern Android security (Certificate Pinning, Certificate Transparency), this platform
            <strong> never performs Man-in-the-Middle (MitM) TLS certificate injection or payload decryption</strong>.
          </p>
        </div>
      </div>

      {/* Sub-tab Navigation */}
      <div className="flex items-center gap-2 border-b border-slate-800 pb-2 overflow-x-auto">
        {[
          { id: 'simulator', label: 'DNS Query Simulator', icon: Play, badge: 'Interactive' },
          { id: 'rules', label: 'Domain Rules & Categories', icon: Sliders, badge: 'Policy Editor' },
          { id: 'poc_scorecard', label: 'VPN vs DNS Benchmark Scorecard', icon: Activity, badge: '10 TC-B Tests' },
          { id: 'events', label: 'Live Web Events Ledger', icon: Terminal, badge: `${webEvents.length} Events` }
        ].map((tab) => {
          const Icon = tab.icon;
          const isActive = activeSubTab === tab.id;
          return (
            <button
              key={tab.id}
              onClick={() => setActiveSubTab(tab.id as any)}
              className={`flex items-center gap-2 px-3.5 py-2 rounded-xl text-xs font-semibold transition-all whitespace-nowrap ${
                isActive
                  ? 'bg-indigo-600 text-white shadow-md shadow-indigo-600/30'
                  : 'bg-slate-900 text-slate-400 hover:text-slate-200 border border-slate-800'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />
              <span>{tab.label}</span>
              <span className={`text-[10px] px-1.5 py-0.5 rounded ${isActive ? 'bg-indigo-700 text-indigo-100' : 'bg-slate-800 text-slate-400'}`}>
                {tab.badge}
              </span>
            </button>
          );
        })}
      </div>

      {statusMessage && (
        <div className="p-3 rounded-xl bg-amber-500/15 border border-amber-500/30 text-amber-300 text-xs flex items-center gap-2 animate-fadeIn">
          <AlertTriangle className="w-4 h-4 shrink-0" />
          <span>{statusMessage}</span>
        </div>
      )}

      {/* ========================================================================= */}
      {/* SUBTAB 1: DNS QUERY SIMULATOR */}
      {/* ========================================================================= */}
      {activeSubTab === 'simulator' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* Query Input Card */}
          <div className="lg:col-span-5 p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div>
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Play className="w-4 h-4 text-cyan-400" /> DNS / Network Packet Simulator
              </h3>
              <p className="text-xs text-slate-400 mt-1">
                Simulate a child device browsing attempt or socket lookup. Inspect packet handling, synthesized NXDOMAIN injection, and precedence.
              </p>
            </div>

            <div className="space-y-2">
              <label className="text-[11px] font-semibold text-slate-300">Target Hostname or IP Address</label>
              <div className="relative">
                <input
                  type="text"
                  value={simDomain}
                  onChange={(e) => setSimDomain(e.target.value)}
                  placeholder="e.g. pornhub.com, bet365.com, wikipedia.org"
                  className="w-full bg-slate-950 border border-slate-800 rounded-xl px-3.5 py-2.5 text-xs text-white placeholder-slate-500 focus:outline-none focus:border-cyan-500 pl-9 font-mono"
                />
                <Globe className="w-4 h-4 text-slate-500 absolute left-3 top-3" />
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="text-[10px] font-semibold uppercase text-slate-400 tracking-wider">Quick Presets (Test Precedence)</label>
              <div className="grid grid-cols-2 gap-2">
                {[
                  { label: 'Adult (Mandatory)', domain: 'pornhub.com', cat: 'ADULT' },
                  { label: 'Gambling (Mandatory)', domain: 'bet365.com', cat: 'GAMBLING' },
                  { label: 'Allowed Override', domain: 'youtube.com', cat: 'STREAMING' },
                  { label: 'Parent Blocked', domain: 'reddit.com', cat: 'SOCIAL' },
                  { label: 'Safe Educational', domain: 'wikipedia.org', cat: 'GENERAL' },
                  { label: 'Direct IP Bypass', domain: '1.1.1.1', cat: 'RAW_IP' }
                ].map((item, i) => (
                  <button
                    key={i}
                    onClick={() => {
                      setSimDomain(item.domain);
                      handleSimulateDns(item.domain);
                    }}
                    className="p-2 rounded-lg bg-slate-950 hover:bg-slate-800 border border-slate-800/80 text-left text-xs transition-all flex flex-col justify-between"
                  >
                    <span className="text-[11px] font-medium text-slate-200">{item.label}</span>
                    <span className="font-mono text-[10px] text-cyan-400 truncate">{item.domain}</span>
                  </button>
                ))}
              </div>
            </div>

            <button
              onClick={() => handleSimulateDns()}
              disabled={isSimulating}
              className="w-full py-2.5 bg-gradient-to-r from-cyan-600 to-indigo-600 hover:from-cyan-500 hover:to-indigo-500 text-white rounded-xl text-xs font-semibold flex items-center justify-center gap-2 shadow-lg shadow-cyan-600/20 transition-all disabled:opacity-50"
            >
              {isSimulating ? (
                <>
                  <RotateCcw className="w-4 h-4 animate-spin" /> Resolving Packet...
                </>
              ) : (
                <>
                  <Play className="w-4 h-4" /> Resolve DNS Query
                </>
              )}
            </button>
          </div>

          {/* Result Card */}
          <div className="lg:col-span-7 p-5 bg-slate-900 rounded-2xl border border-slate-800 flex flex-col justify-between space-y-4">
            <div>
              <div className="flex items-center justify-between pb-3 border-b border-slate-800">
                <h3 className="text-sm font-bold text-white flex items-center gap-2">
                  <Terminal className="w-4 h-4 text-indigo-400" /> Resolution Diagnostic Output
                </h3>
                {simResult && (
                  <span
                    className={`px-2.5 py-1 rounded-md text-xs font-bold border flex items-center gap-1.5 ${
                      simResult.action === 'BLOCKED'
                        ? 'bg-rose-500/20 text-rose-300 border-rose-500/30'
                        : 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/30'
                    }`}
                  >
                    {simResult.action === 'BLOCKED' ? <XCircle className="w-3.5 h-3.5" /> : <CheckCircle2 className="w-3.5 h-3.5" />}
                    {simResult.action}: {simResult.dnsResponseCode}
                  </span>
                )}
              </div>

              {simResult ? (
                <div className="space-y-4 pt-4">
                  <div className="grid grid-cols-2 gap-3 text-xs">
                    <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                      <span className="text-slate-500 text-[10px] uppercase font-semibold">Target Domain</span>
                      <p className="font-mono text-cyan-300 font-bold mt-0.5">{simResult.domain}</p>
                    </div>

                    <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                      <span className="text-slate-500 text-[10px] uppercase font-semibold">Enforcement Decision</span>
                      <p className="font-semibold text-white mt-0.5">{simResult.reason}</p>
                    </div>

                    <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                      <span className="text-slate-500 text-[10px] uppercase font-semibold">Category Detected</span>
                      <p className="font-semibold text-amber-300 mt-0.5">{simResult.category || 'N/A'}</p>
                    </div>

                    <div className="p-3 bg-slate-950 rounded-xl border border-slate-800">
                      <span className="text-slate-500 text-[10px] uppercase font-semibold">Packet Action</span>
                      <p className="font-mono text-indigo-300 font-semibold mt-0.5">{simResult.packetAction}</p>
                    </div>
                  </div>

                  <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-1 text-xs">
                    <span className="text-slate-400 font-semibold text-[11px]">Evaluation Detail:</span>
                    <p className="text-slate-300 leading-relaxed">{simResult.detail}</p>
                  </div>

                  <div className="p-3 bg-indigo-950/30 rounded-xl border border-indigo-500/20 text-[11px] text-indigo-300 flex items-start gap-2">
                    <ShieldCheck className="w-4 h-4 shrink-0 mt-0.5 text-indigo-400" />
                    <span>{simResult.httpsDecryptionNotice}</span>
                  </div>
                </div>
              ) : (
                <div className="py-16 text-center text-slate-500 text-xs">
                  Click "Resolve DNS Query" or choose a quick preset above to inspect the packet inspection pipeline.
                </div>
              )}
            </div>

            <div className="pt-3 border-t border-slate-800 flex items-center justify-between text-xs text-slate-400">
              <span>Client Protocol: <code className="text-slate-300">UDP Port 53 / DoT 853</code></span>
              <span>Enforcement: <code className="text-slate-300">Local Zero-Hop Injection</code></span>
            </div>
          </div>
        </div>
      )}

      {/* ========================================================================= */}
      {/* SUBTAB 2: DOMAIN RULES & CATEGORIES */}
      {/* ========================================================================= */}
      {activeSubTab === 'rules' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* Categories Selector */}
          <div className="lg:col-span-6 p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div>
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Shield className="w-4 h-4 text-indigo-400" /> Curated Category Blocklists
              </h3>
              <p className="text-xs text-slate-400 mt-1">
                Mandatory child safety categories are locked and cannot be disabled. Optional categories can be toggled by guardian.
              </p>
            </div>

            <div className="space-y-2">
              {[
                { cat: 'ADULT', label: 'Adult & Explicit Content', mandatory: true, sample: 'pornhub.com, onlyfans.com' },
                { cat: 'GAMBLING', label: 'Online Gambling & Sportsbooks', mandatory: true, sample: 'bet365.com, stake.com' },
                { cat: 'MALWARE_PHISHING', label: 'Malware & Phishing Endpoints', mandatory: true, sample: 'phishing-bank.xyz, exploit-kit.biz' },
                { cat: 'WEAPONS', label: 'Weapons & Illegal Firearms', mandatory: true, sample: 'illegal-firearms.com, darkweb-arms.onion' },
                { cat: 'SOCIAL_MEDIA', label: 'Social Media & Chat Apps', mandatory: false, sample: 'tiktok.com, snapchat.com, reddit.com' },
                { cat: 'GAMING', label: 'Online Gaming Platforms', mandatory: false, sample: 'roblox.com, steampowered.com' },
                { cat: 'STREAMING', label: 'Video Streaming Services', mandatory: false, sample: 'netflix.com, youtube.com, disneyplus.com' }
              ].map((item) => {
                const isBlocked = blockedCategories.includes(item.cat as WebCategory);
                return (
                  <div
                    key={item.cat}
                    onClick={() => handleToggleCategory(item.cat as WebCategory)}
                    className={`p-3 rounded-xl border cursor-pointer transition-all flex items-center justify-between ${
                      isBlocked
                        ? 'bg-rose-500/10 border-rose-500/30 text-white'
                        : 'bg-slate-950 border-slate-800 text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    <div className="space-y-0.5">
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-xs">{item.label}</span>
                        {item.mandatory && (
                          <span className="text-[10px] font-bold px-1.5 py-0.2 rounded bg-rose-500/20 text-rose-300 border border-rose-500/30">
                            MANDATORY SAFETY
                          </span>
                        )}
                      </div>
                      <p className="text-[11px] text-slate-500 font-mono truncate max-w-sm">{item.sample}</p>
                    </div>

                    <div className="shrink-0 pl-2">
                      {isBlocked ? (
                        <span className="px-2 py-0.5 rounded text-[10px] font-bold bg-rose-500/20 text-rose-300 border border-rose-500/30">
                          BLOCKED
                        </span>
                      ) : (
                        <span className="px-2 py-0.5 rounded text-[10px] font-medium bg-slate-800 text-slate-400">
                          ALLOWED
                        </span>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          {/* Custom Allow/Block Lists */}
          <div className="lg:col-span-6 space-y-6">
            {/* Custom Blocklist */}
            <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div>
                <h4 className="text-sm font-bold text-white flex items-center gap-2">
                  <XCircle className="w-4 h-4 text-rose-400" /> Guardian Custom Blacklist
                </h4>
                <p className="text-xs text-slate-400 mt-1">
                  Specific domains always blocked regardless of category classification.
                </p>
              </div>

              <div className="flex items-center gap-2">
                <input
                  type="text"
                  value={customBlockedInput}
                  onChange={(e) => setCustomBlockedInput(e.target.value)}
                  onKeyDown={(e) => e.key === 'Enter' && handleAddBlockedDomain()}
                  placeholder="e.g. omegle.com"
                  className="flex-1 bg-slate-950 border border-slate-800 rounded-xl px-3 py-2 text-xs text-white placeholder-slate-500 focus:outline-none focus:border-rose-500 font-mono"
                />
                <button
                  onClick={handleAddBlockedDomain}
                  className="px-3.5 py-2 bg-rose-600 hover:bg-rose-500 text-white rounded-xl text-xs font-semibold flex items-center gap-1 shadow"
                >
                  <Plus className="w-3.5 h-3.5" /> Block
                </button>
              </div>

              <div className="flex flex-wrap gap-2">
                {customBlockedList.map((domain) => (
                  <span
                    key={domain}
                    className="px-2.5 py-1 rounded-lg bg-rose-500/10 border border-rose-500/30 text-rose-300 font-mono text-xs flex items-center gap-1.5"
                  >
                    <span>{domain}</span>
                    <button
                      onClick={() => handleRemoveBlockedDomain(domain)}
                      className="hover:text-white"
                    >
                      <Trash2 className="w-3 h-3" />
                    </button>
                  </span>
                ))}
              </div>
            </div>

            {/* Custom Allowlist */}
            <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
              <div>
                <h4 className="text-sm font-bold text-white flex items-center gap-2">
                  <CheckCircle2 className="w-4 h-4 text-emerald-400" /> Guardian Custom Allowlist
                </h4>
                <p className="text-xs text-slate-400 mt-1">
                  Permitted domains (e.g. educational YouTube or Khan Academy). Note: Cannot override mandatory safety blocks.
                </p>
              </div>

              <div className="flex items-center gap-2">
                <input
                  type="text"
                  value={customAllowedInput}
                  onChange={(e) => setCustomAllowedInput(e.target.value)}
                  onKeyDown={(e) => e.key === 'Enter' && handleAddAllowedDomain()}
                  placeholder="e.g. duolingo.com"
                  className="flex-1 bg-slate-950 border border-slate-800 rounded-xl px-3 py-2 text-xs text-white placeholder-slate-500 focus:outline-none focus:border-emerald-500 font-mono"
                />
                <button
                  onClick={handleAddAllowedDomain}
                  className="px-3.5 py-2 bg-emerald-600 hover:bg-emerald-500 text-white rounded-xl text-xs font-semibold flex items-center gap-1 shadow"
                >
                  <Plus className="w-3.5 h-3.5" /> Allow
                </button>
              </div>

              <div className="flex flex-wrap gap-2">
                {customAllowedList.map((domain) => (
                  <span
                    key={domain}
                    className="px-2.5 py-1 rounded-lg bg-emerald-500/10 border border-emerald-500/30 text-emerald-300 font-mono text-xs flex items-center gap-1.5"
                  >
                    <span>{domain}</span>
                    <button
                      onClick={() => handleRemoveAllowedDomain(domain)}
                      className="hover:text-white"
                    >
                      <Trash2 className="w-3 h-3" />
                    </button>
                  </span>
                ))}
              </div>
            </div>

            {/* Save Button */}
            <button
              onClick={handleSavePolicy}
              className="w-full py-3 bg-gradient-to-r from-indigo-600 to-cyan-600 hover:from-indigo-500 hover:to-cyan-500 text-white rounded-xl text-xs font-semibold flex items-center justify-center gap-2 shadow-lg shadow-indigo-600/30 transition-all"
            >
              <FileCheck className="w-4 h-4" /> Save & Push Domain Rules Revision (v{(rules?.version || 1) + 1})
            </button>
          </div>
        </div>
      )}

      {/* ========================================================================= */}
      {/* SUBTAB 3: POC BENCHMARK SCORECARD */}
      {/* ========================================================================= */}
      {activeSubTab === 'poc_scorecard' && (
        <div className="space-y-6">
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 flex flex-col md:flex-row md:items-center justify-between gap-4">
            <div>
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Activity className="w-4 h-4 text-cyan-400" /> Physical-Device POC Scorecard (TC-B01 through TC-B10)
              </h3>
              <p className="text-xs text-slate-400 mt-1 max-w-3xl leading-relaxed">
                Empirical evaluation comparing Android <strong>Local VpnService</strong> packet interception vs <strong>Private DNS (DNS-over-TLS)</strong>.
                Mandatory gating step per Refined Codex Build Plan v1.1.
              </p>
            </div>

            <div className="px-3.5 py-2 rounded-xl bg-indigo-500/15 border border-indigo-500/30 text-indigo-300 text-xs">
              <span className="font-bold">Architectural Decision:</span> Dual Adaptive Selection
            </div>
          </div>

          <div className="space-y-3">
            {benchmarkSuite.map((item) => (
              <div
                key={item.id}
                className="p-4 bg-slate-900 rounded-2xl border border-slate-800 space-y-3"
              >
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 pb-2 border-b border-slate-800">
                  <div className="flex items-center gap-2">
                    <span className="font-mono font-bold text-xs px-2 py-0.5 rounded bg-indigo-500/20 text-indigo-300 border border-indigo-500/30">
                      {item.id}
                    </span>
                    <h4 className="text-xs font-bold text-white">{item.name}</h4>
                  </div>
                  <span className="text-[10px] font-bold px-2 py-0.5 rounded bg-cyan-500/20 text-cyan-300 border border-cyan-500/30 self-start sm:self-auto">
                    Winner: {item.winner}
                  </span>
                </div>

                <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
                  <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                    <div className="flex items-center gap-1.5 text-cyan-400 font-semibold text-[11px]">
                      <Smartphone className="w-3.5 h-3.5" /> Local VPN Candidate (TUN / UDP 53)
                    </div>
                    <p className="text-slate-300 text-[11px] leading-relaxed">{item.vpnPerformance}</p>
                  </div>

                  <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                    <div className="flex items-center gap-1.5 text-indigo-400 font-semibold text-[11px]">
                      <Server className="w-3.5 h-3.5" /> Private DNS Candidate (DoT / Port 853)
                    </div>
                    <p className="text-slate-300 text-[11px] leading-relaxed">{item.dnsPerformance}</p>
                  </div>
                </div>

                <p className="text-[11px] text-slate-400 italic">
                  <strong>Scorecard Impact:</strong> {item.scorecardImpact}
                </p>
              </div>
            ))}
          </div>

          {/* Executive Verdict Callout */}
          <div className="p-5 bg-gradient-to-r from-cyan-950/60 to-slate-900 rounded-2xl border border-cyan-500/40 space-y-2">
            <h4 className="text-sm font-bold text-white flex items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-emerald-400" /> Milestone 6 Physical POC Selection Verdict
            </h4>
            <p className="text-xs text-slate-300 leading-relaxed">
              Based on empirical evidence across all 10 criteria, the optimal architectural strategy is <strong>Dual-Mode Adaptive Filtering</strong>:
            </p>
            <ul className="text-xs text-slate-300 space-y-1.5 list-disc list-inside pt-1">
              <li>
                <strong>STANDARD_COMPANION Mode:</strong> Employs <strong>Local VpnService</strong> for seamless 1-tap consumer onboarding and direct IP drop resistance, since standard user-space apps cannot programmatically set Private DNS.
              </li>
              <li>
                <strong>DEVICE_OWNER Mode:</strong> Employs <strong>Private DNS (DNS-over-TLS)</strong> via enterprise <code className="text-cyan-300 font-mono">DevicePolicyManager.setGlobalPrivateDnsModeSpecifiedHost()</code> for 0% battery/CPU overhead and native coexistence with third-party school/enterprise VPNs.
              </li>
            </ul>
          </div>
        </div>
      )}

      {/* ========================================================================= */}
      {/* SUBTAB 4: LIVE WEB EVENTS STREAM */}
      {/* ========================================================================= */}
      {activeSubTab === 'events' && (
        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
          <div className="flex items-center justify-between pb-3 border-b border-slate-800">
            <div>
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Terminal className="w-4 h-4 text-cyan-400" /> Real-Time Web Filter Event Stream
              </h3>
              <p className="text-xs text-slate-400 mt-1">
                Telemetry feed of blocked and permitted client queries recorded in the immutable audit ledger.
              </p>
            </div>
            <span className="text-xs font-mono text-slate-400">{webEvents.length} Recorded</span>
          </div>

          <div className="space-y-2">
            {webEvents.length > 0 ? (
              webEvents.map((ev, i) => (
                <div
                  key={i}
                  className="p-3 bg-slate-950 rounded-xl border border-slate-800/80 flex items-center justify-between text-xs"
                >
                  <div className="flex items-center gap-3">
                    <span
                      className={`px-2 py-0.5 rounded text-[10px] font-bold ${
                        ev.action === 'BLOCKED'
                          ? 'bg-rose-500/20 text-rose-300 border border-rose-500/30'
                          : 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/30'
                      }`}
                    >
                      {ev.action}
                    </span>
                    <span className="font-mono font-bold text-white">{ev.domain}</span>
                    <span className="text-slate-400 text-[11px]">{ev.reason}</span>
                  </div>

                  <div className="flex items-center gap-3 text-slate-500 font-mono text-[10px]">
                    <span>{ev.filterMode}</span>
                    <span>{new Date(ev.timestamp).toLocaleTimeString()}</span>
                  </div>
                </div>
              ))
            ) : (
              <div className="py-12 text-center text-slate-500 text-xs">
                No web events recorded yet. Go to the "DNS Query Simulator" tab to simulate queries.
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
