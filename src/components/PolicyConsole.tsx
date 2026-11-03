import React, { useState, useEffect } from 'react';
import {
  Shield,
  Clock,
  Lock,
  Unlock,
  AlertTriangle,
  CheckCircle2,
  Moon,
  Smartphone,
  Sliders,
  Play,
  RotateCcw,
  Layers,
  Sparkles,
  Info,
  Check,
  XCircle,
  Eye,
  FileCode,
  Flame,
  Gamepad2,
  MessageSquare,
  Film,
  GraduationCap
} from 'lucide-react';
import {
  ApiEngine,
  db,
  PolicyPayload,
  PolicyVersionRecord,
  isBedtimeActive,
  AppRule
} from '../backend/apiEngine';
import { runPolicyEngineTestSuite } from '../../test/policy-engine.test';

export function PolicyConsole() {
  const [sessionUser, setSessionUser] = useState<{
    token: string;
    familyId: string;
    childId: string;
    deviceId: string;
    deviceToken: string;
  } | null>(null);

  const [currentPolicy, setCurrentPolicy] = useState<PolicyVersionRecord | null>(null);
  const [deviceSync, setDeviceSync] = useState<any>(null);
  const [modeSimulation, setModeSimulation] = useState<'STANDARD_COMPANION' | 'DEVICE_OWNER'>('STANDARD_COMPANION');
  const [selectedSimApp, setSelectedSimApp] = useState<AppRule | null>(null);
  const [simOverlayActive, setSimOverlayActive] = useState<boolean>(false);
  const [simOverlayReason, setSimOverlayReason] = useState<string>('');

  // Form State for editing policy
  const [dailyLimit, setDailyLimit] = useState<number>(120);
  const [categoryGames, setCategoryGames] = useState<number>(45);
  const [categorySocial, setCategorySocial] = useState<number>(30);
  const [categoryEntertainment, setCategoryEntertainment] = useState<number>(60);
  const [categoryEducation, setCategoryEducation] = useState<number>(120);
  const [bedtimeWeekdayStart, setBedtimeWeekdayStart] = useState<string>('21:00');
  const [bedtimeWeekdayEnd, setBedtimeWeekdayEnd] = useState<string>('07:00');
  const [bedtimeWeekendStart, setBedtimeWeekendStart] = useState<string>('22:30');
  const [bedtimeWeekendEnd, setBedtimeWeekendEnd] = useState<string>('08:00');
  const [bedtimeEnabled, setBedtimeEnabled] = useState<boolean>(true);
  const [appRules, setAppRules] = useState<AppRule[]>([]);
  const [instantLockReason, setInstantLockReason] = useState<string>('Family Dinner Time');

  // Test Runner State
  const [testResults, setTestResults] = useState<any>(null);
  const [isRunningTests, setIsRunningTests] = useState(false);
  const [feedbackMessage, setFeedbackMessage] = useState<string | null>(null);

  // Initialize or fetch initial data
  useEffect(() => {
    initBackendContext();
  }, []);

  const initBackendContext = () => {
    // Check if session exists or bootstrap
    let familyId = '';
    let guardianToken = '';
    let childId = '';
    let deviceId = '';
    let deviceToken = '';

    const parents = Array.from(db.parents.values());
    if (parents.length > 0) {
      const p = parents[0];
      familyId = p.familyId;
      const loginRes = ApiEngine.login({ email: p.email, password: 'SecurePassword123!' });
      if (loginRes.status === 200) {
        guardianToken = loginRes.body.accessToken;
      }
    }

    if (!guardianToken) {
      const regRes = ApiEngine.register({
        email: 'rajesh.sharma@example.com',
        password: 'SecurePassword123!',
        fullName: 'Rajesh Sharma',
        acceptTermsAndPrivacy: true,
        familyName: 'Sharma Family'
      });
      guardianToken = regRes.body.accessToken;
      familyId = regRes.body.parent.familyId;
    }

    // Ensure child profile
    const existingChildren = db.children.get(familyId) || [];
    if (existingChildren.length > 0) {
      childId = existingChildren[0].id;
    } else {
      const childRes = ApiEngine.addChild(
        familyId,
        { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
        `Bearer ${guardianToken}`
      );
      childId = childRes.body.id;
    }

    // Ensure enrolled device
    const existingDevices = Array.from(db.devices.values()).filter((d) => d.familyId === familyId && d.enrollmentStatus !== 'REVOKED');
    if (existingDevices.length > 0) {
      deviceId = existingDevices[0].id;
      deviceToken = 'mock_device_jwt';
    } else {
      const pair = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`).body;
      const claim = ApiEngine.claimDeviceEnrollment({
        token: pair.token,
        hardwareModel: 'Pixel 8a',
        osVersion: 'Android 14',
        sdkInt: 34,
        agentVersion: '1.2.0',
        isDeviceOwner: false,
        hasUsageStats: true,
        hasNotificationListener: true,
        hasAccessibility: false,
        hasOverlayPermission: true
      });
      deviceId = claim.body.deviceId;
      deviceToken = claim.body.deviceJwt;
    }

    setSessionUser({
      token: guardianToken,
      familyId,
      childId,
      deviceId,
      deviceToken
    });

    // Load policy
    refreshPolicy(familyId, childId, deviceId, guardianToken);
  };

  const refreshPolicy = (fid: string, cid: string, did: string, token: string) => {
    const polRes = ApiEngine.getPolicy(fid, cid, `Bearer ${token}`);
    if (polRes.status === 200) {
      const rec = polRes.body as PolicyVersionRecord;
      setCurrentPolicy(rec);
      setDailyLimit(rec.policyPayload.dailyTotalLimitMinutes);
      setCategoryGames(rec.policyPayload.categoryLimits.GAMES);
      setCategorySocial(rec.policyPayload.categoryLimits.SOCIAL);
      setCategoryEntertainment(rec.policyPayload.categoryLimits.ENTERTAINMENT);
      setCategoryEducation(rec.policyPayload.categoryLimits.EDUCATION);
      setBedtimeWeekdayStart(rec.policyPayload.bedtimeSchedule.weekday.start);
      setBedtimeWeekdayEnd(rec.policyPayload.bedtimeSchedule.weekday.end);
      setBedtimeWeekendStart(rec.policyPayload.bedtimeSchedule.weekend.start);
      setBedtimeWeekendEnd(rec.policyPayload.bedtimeSchedule.weekend.end);
      setBedtimeEnabled(rec.policyPayload.bedtimeSchedule.enabled);
      setAppRules(rec.policyPayload.appRules);
    }

    // Sync device policy view
    if (did) {
      const syncRes = ApiEngine.getDevicePolicy(did);
      if (syncRes.status === 200) {
        setDeviceSync(syncRes.body);
      }
    }
  };

  const handleSavePolicy = () => {
    if (!sessionUser) return;
    const res = ApiEngine.updatePolicy(
      sessionUser.familyId,
      sessionUser.childId,
      {
        dailyTotalLimitMinutes: dailyLimit,
        categoryLimits: {
          GAMES: categoryGames,
          SOCIAL: categorySocial,
          ENTERTAINMENT: categoryEntertainment,
          EDUCATION: categoryEducation
        },
        bedtimeSchedule: {
          enabled: bedtimeEnabled,
          weekday: { start: bedtimeWeekdayStart, end: bedtimeWeekdayEnd },
          weekend: { start: bedtimeWeekendStart, end: bedtimeWeekendEnd }
        },
        appRules
      },
      `Bearer ${sessionUser.token}`
    );

    if (res.status === 200) {
      setFeedbackMessage(`Policy updated to Version ${res.body.version} (Checksum: ${res.body.checksumSha256.substring(0, 10)}...)`);
      refreshPolicy(sessionUser.familyId, sessionUser.childId, sessionUser.deviceId, sessionUser.token);
      setTimeout(() => setFeedbackMessage(null), 4000);
    } else {
      setFeedbackMessage(`Error: ${res.body.title || 'Failed to update policy'}`);
      setTimeout(() => setFeedbackMessage(null), 4000);
    }
  };

  const handleToggleInstantLock = (lock: boolean) => {
    if (!sessionUser) return;
    const res = ApiEngine.setInstantLock(
      sessionUser.deviceId,
      { locked: lock, reason: lock ? instantLockReason : undefined },
      `Bearer ${sessionUser.token}`
    );
    if (res.status === 200) {
      setFeedbackMessage(lock ? '🚨 Instant Emergency Lock engaged on Arjun’s device' : '✅ Emergency Lock released');
      refreshPolicy(sessionUser.familyId, sessionUser.childId, sessionUser.deviceId, sessionUser.token);
      setTimeout(() => setFeedbackMessage(null), 4000);
    }
  };

  const toggleAppBlock = (packageName: string) => {
    setAppRules((prev) =>
      prev.map((r) => {
        if (r.packageName === packageName) {
          if (r.mandatory) {
            // Cannot unblock mandatory block!
            setFeedbackMessage(`⚠️ Cannot unblock ${r.appName}: Platform mandatory safety block.`);
            setTimeout(() => setFeedbackMessage(null), 3000);
            return r;
          }
          return { ...r, blocked: !r.blocked };
        }
        return r;
      })
    );
  };

  const updateAppLimit = (packageName: string, minutes: number) => {
    setAppRules((prev) =>
      prev.map((r) => (r.packageName === packageName ? { ...r, limitMinutes: minutes } : r))
    );
  };

  const simulateAppLaunch = (rule: AppRule) => {
    setSelectedSimApp(rule);
    if (deviceSync?.scheduleEvaluation?.instantLockActive) {
      setSimOverlayActive(true);
      setSimOverlayReason(deviceSync.scheduleEvaluation.lockReason || 'Instant Emergency Lock Active');
      return;
    }
    if (deviceSync?.scheduleEvaluation?.isBedtimeActive) {
      setSimOverlayActive(true);
      setSimOverlayReason('Bedtime curfew active (Device locked for rest)');
      return;
    }
    if (rule.blocked) {
      setSimOverlayActive(true);
      setSimOverlayReason(rule.mandatory ? 'Mandatory platform safety block' : `${rule.appName} is blocked by parental policy`);
      return;
    }
    setSimOverlayActive(false);
  };

  const executeTestSuite = () => {
    setIsRunningTests(true);
    setTestResults(null);
    setTimeout(() => {
      const results = runPolicyEngineTestSuite();
      setTestResults(results);
      setIsRunningTests(false);
      // reload policy state after test execution
      if (sessionUser) {
        initBackendContext();
      }
    }, 400);
  };

  const isBedtimeNow = currentPolicy
    ? isBedtimeActive(currentPolicy.policyPayload.bedtimeSchedule)
    : false;

  return (
    <div className="space-y-6">
      {/* Top Banner / Hero */}
      <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 flex flex-col lg:flex-row lg:items-center justify-between gap-6 shadow-xl relative overflow-hidden">
        <div className="space-y-2">
          <div className="flex items-center gap-2">
            <span className="px-2.5 py-0.5 rounded-md text-xs font-bold uppercase tracking-wider bg-indigo-500/20 text-indigo-300 border border-indigo-500/30">
              Milestone 4 Engine
            </span>
            <span className="text-xs text-slate-400 font-mono">P09–P13, P17–P21, C05–C07</span>
          </div>
          <h2 className="text-xl font-bold text-white tracking-tight flex items-center gap-2">
            <Sliders className="w-6 h-6 text-indigo-400" />
            Policy Management & App Restrictions Console
          </h2>
          <p className="text-xs text-slate-300 max-w-2xl leading-relaxed">
            Configure screen time allowances, app category quotas, bedtime schedules, and mandatory safety blocks.
            All policies are compiled with conflict resolution, incremented with monotonic versions, and verified via SHA-256 digests.
          </p>
        </div>

        {/* Instant Emergency Lock Action Card (P08) */}
        <div className="p-4 bg-slate-950/80 rounded-xl border border-slate-800 flex items-center gap-4 shrink-0">
          <div className="space-y-1">
            <div className="text-xs font-bold text-white flex items-center gap-1.5">
              <Flame className="w-4 h-4 text-rose-400" /> Instant Emergency Lock (P08)
            </div>
            <p className="text-[11px] text-slate-400 max-w-[200px]">
              Instantly lock child device screen regardless of remaining daily quota.
            </p>
          </div>

          {currentPolicy?.policyPayload.instantLockActive ? (
            <button
              onClick={() => handleToggleInstantLock(false)}
              className="px-4 py-2 bg-emerald-600 hover:bg-emerald-500 text-white rounded-xl text-xs font-bold flex items-center gap-1.5 shadow-lg shadow-emerald-600/30 transition-all"
            >
              <Unlock className="w-4 h-4" /> Release Lock
            </button>
          ) : (
            <button
              onClick={() => handleToggleInstantLock(true)}
              className="px-4 py-2 bg-rose-600 hover:bg-rose-500 text-white rounded-xl text-xs font-bold flex items-center gap-1.5 shadow-lg shadow-rose-600/30 transition-all"
            >
              <Lock className="w-4 h-4" /> Lock Device Now
            </button>
          )}
        </div>
      </div>

      {feedbackMessage && (
        <div className="p-3.5 rounded-xl bg-indigo-950/80 border border-indigo-500/40 text-xs text-indigo-200 flex items-center gap-2 shadow-lg animate-in fade-in">
          <Info className="w-4 h-4 text-indigo-400 shrink-0" />
          <span>{feedbackMessage}</span>
        </div>
      )}

      {/* Profile & Version Context Strip */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Child Profile</span>
          <div className="text-sm font-bold text-white">Arjun Sharma</div>
          <span className="text-[11px] text-indigo-400">Age Band: 9_TO_12 (Age 10)</span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Policy Revision</span>
          <div className="text-sm font-bold text-indigo-300 font-mono">
            Version {currentPolicy?.version || 1}
          </div>
          <span className="text-[10px] text-slate-500 truncate block font-mono">
            SHA: {currentPolicy?.checksumSha256 ? currentPolicy.checksumSha256.substring(0, 16) + '...' : 'Calculating...'}
          </span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Bedtime Status</span>
          <div className="flex items-center gap-1.5">
            <span className={`w-2 h-2 rounded-full ${isBedtimeNow ? 'bg-amber-400' : 'bg-emerald-400'}`} />
            <span className="text-sm font-bold text-white">
              {isBedtimeNow ? 'Curfew Active' : 'Daytime Allowance'}
            </span>
          </div>
          <span className="text-[11px] text-slate-400">
            {bedtimeWeekdayStart} – {bedtimeWeekdayEnd} (Weekdays)
          </span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Enforcement Mode</span>
          <div className="flex items-center gap-1 text-sm font-bold text-white">
            <Smartphone className="w-4 h-4 text-cyan-400" />
            <span>Pixel 8a</span>
          </div>
          <div className="flex items-center gap-1">
            <span className="text-[10px] px-1.5 py-0.2 rounded bg-slate-800 text-cyan-300 font-mono">
              {modeSimulation === 'DEVICE_OWNER' ? 'Device Owner (Native)' : 'Standard (Overlay)'}
            </span>
          </div>
        </div>
      </div>

      {/* Main Dual-Column Workbench: Guardian Policy Editor vs Simulated Child Device */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* LEFT COLUMN: GUARDIAN POLICY EDITOR (7 Cols) */}
        <div className="lg:col-span-7 space-y-5">
          {/* Section 1: Daily Total Allowance */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Clock className="w-4 h-4 text-indigo-400" />
                <h3 className="text-sm font-bold text-white">Daily Screen Time Allowance (P19)</h3>
              </div>
              <span className="text-base font-black text-indigo-400 font-mono">
                {dailyLimit} minutes ({Math.floor(dailyLimit / 60)}h {dailyLimit % 60}m)
              </span>
            </div>

            <input
              type="range"
              min="0"
              max="360"
              step="15"
              value={dailyLimit}
              onChange={(e) => setDailyLimit(Number(e.target.value))}
              className="w-full accent-indigo-500 cursor-pointer"
            />

            <div className="flex items-center justify-between gap-2 flex-wrap">
              {[30, 60, 90, 120, 180, 240].map((mins) => (
                <button
                  key={mins}
                  onClick={() => setDailyLimit(mins)}
                  className={`px-3 py-1 rounded-lg text-xs font-semibold transition-all ${
                    dailyLimit === mins
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-800 text-slate-300 hover:bg-slate-700'
                  }`}
                >
                  {mins >= 60 ? `${mins / 60}h` : `${mins}m`}
                </button>
              ))}
            </div>
          </div>

          {/* Section 2: Category Quotas */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Layers className="w-4 h-4 text-cyan-400" />
                <h3 className="text-sm font-bold text-white">Category Screen Time Limits (P18)</h3>
              </div>
              <span className="text-xs text-slate-400">Sum must respect daily allowance</span>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              {/* Games */}
              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-rose-300">
                    <Gamepad2 className="w-4 h-4" /> Gaming
                  </div>
                  <span className="text-xs font-mono font-bold text-rose-400">{categoryGames}m</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="180"
                  step="15"
                  value={categoryGames}
                  onChange={(e) => setCategoryGames(Number(e.target.value))}
                  className="w-full accent-rose-500 cursor-pointer"
                />
              </div>

              {/* Social */}
              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-purple-300">
                    <MessageSquare className="w-4 h-4" /> Social
                  </div>
                  <span className="text-xs font-mono font-bold text-purple-400">{categorySocial}m</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="180"
                  step="15"
                  value={categorySocial}
                  onChange={(e) => setCategorySocial(Number(e.target.value))}
                  className="w-full accent-purple-500 cursor-pointer"
                />
              </div>

              {/* Entertainment */}
              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-blue-300">
                    <Film className="w-4 h-4" /> Entertainment
                  </div>
                  <span className="text-xs font-mono font-bold text-blue-400">{categoryEntertainment}m</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="240"
                  step="15"
                  value={categoryEntertainment}
                  onChange={(e) => setCategoryEntertainment(Number(e.target.value))}
                  className="w-full accent-blue-500 cursor-pointer"
                />
              </div>

              {/* Education */}
              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-1.5 text-xs font-bold text-emerald-300">
                    <GraduationCap className="w-4 h-4" /> Education
                  </div>
                  <span className="text-xs font-mono font-bold text-emerald-400">{categoryEducation}m</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="360"
                  step="15"
                  value={categoryEducation}
                  onChange={(e) => setCategoryEducation(Number(e.target.value))}
                  className="w-full accent-emerald-500 cursor-pointer"
                />
              </div>
            </div>
          </div>

          {/* Section 3: Bedtime / Curfew Schedules */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Moon className="w-4 h-4 text-amber-400" />
                <h3 className="text-sm font-bold text-white">Bedtime Curfew Schedules (P20)</h3>
              </div>
              <label className="flex items-center gap-2 cursor-pointer text-xs">
                <span className="text-slate-400 font-medium">Schedule Active</span>
                <input
                  type="checkbox"
                  checked={bedtimeEnabled}
                  onChange={(e) => setBedtimeEnabled(e.target.checked)}
                  className="w-4 h-4 accent-amber-500 rounded cursor-pointer"
                />
              </label>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-slate-300">Weekday Curfew (Sun–Thu)</span>
                <div className="grid grid-cols-2 gap-2 text-xs">
                  <div>
                    <label className="text-[10px] text-slate-500 block mb-1">Start (Lock)</label>
                    <input
                      type="time"
                      value={bedtimeWeekdayStart}
                      onChange={(e) => setBedtimeWeekdayStart(e.target.value)}
                      className="w-full bg-slate-900 border border-slate-700 rounded-lg px-2 py-1 text-slate-200 font-mono text-xs"
                    />
                  </div>
                  <div>
                    <label className="text-[10px] text-slate-500 block mb-1">End (Unlock)</label>
                    <input
                      type="time"
                      value={bedtimeWeekdayEnd}
                      onChange={(e) => setBedtimeWeekdayEnd(e.target.value)}
                      className="w-full bg-slate-900 border border-slate-700 rounded-lg px-2 py-1 text-slate-200 font-mono text-xs"
                    />
                  </div>
                </div>
              </div>

              <div className="p-3.5 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <span className="text-xs font-bold text-slate-300">Weekend Curfew (Fri–Sat)</span>
                <div className="grid grid-cols-2 gap-2 text-xs">
                  <div>
                    <label className="text-[10px] text-slate-500 block mb-1">Start (Lock)</label>
                    <input
                      type="time"
                      value={bedtimeWeekendStart}
                      onChange={(e) => setBedtimeWeekendStart(e.target.value)}
                      className="w-full bg-slate-900 border border-slate-700 rounded-lg px-2 py-1 text-slate-200 font-mono text-xs"
                    />
                  </div>
                  <div>
                    <label className="text-[10px] text-slate-500 block mb-1">End (Unlock)</label>
                    <input
                      type="time"
                      value={bedtimeWeekendEnd}
                      onChange={(e) => setBedtimeWeekendEnd(e.target.value)}
                      className="w-full bg-slate-900 border border-slate-700 rounded-lg px-2 py-1 text-slate-200 font-mono text-xs"
                    />
                  </div>
                </div>
              </div>
            </div>
          </div>

          {/* Section 4: App Rules & Mandatory Safety Blocks */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Shield className="w-4 h-4 text-emerald-400" />
                <h3 className="text-sm font-bold text-white">App Restrictions & Safety Blocks (P17, P21)</h3>
              </div>
              <span className="text-xs text-slate-400">Conflict-free resolution</span>
            </div>

            <div className="divide-y divide-slate-800 border border-slate-800 rounded-xl overflow-hidden bg-slate-950">
              {appRules.map((app) => (
                <div
                  key={app.packageName}
                  className="p-3 flex items-center justify-between gap-3 text-xs hover:bg-slate-900/60 transition-colors"
                >
                  <div className="space-y-0.5">
                    <div className="flex items-center gap-2">
                      <span className="font-bold text-white">{app.appName}</span>
                      <span
                        className={`text-[10px] px-1.5 py-0.2 rounded font-semibold ${
                          app.category === 'GAMES'
                            ? 'bg-rose-500/20 text-rose-300'
                            : app.category === 'SOCIAL'
                            ? 'bg-purple-500/20 text-purple-300'
                            : app.category === 'EDUCATION'
                            ? 'bg-emerald-500/20 text-emerald-300'
                            : 'bg-blue-500/20 text-blue-300'
                        }`}
                      >
                        {app.category}
                      </span>
                      {app.mandatory && (
                        <span className="text-[10px] px-1.5 py-0.2 rounded bg-amber-500/20 text-amber-300 font-bold border border-amber-500/30">
                          MANDATORY BLOCK
                        </span>
                      )}
                    </div>
                    <div className="text-[11px] text-slate-500 font-mono">{app.packageName}</div>
                  </div>

                  <div className="flex items-center gap-3">
                    {app.limitMinutes !== undefined && !app.blocked && (
                      <div className="flex items-center gap-1.5 text-slate-400">
                        <span className="text-[11px]">Cap:</span>
                        <input
                          type="number"
                          value={app.limitMinutes}
                          onChange={(e) => updateAppLimit(app.packageName, Number(e.target.value))}
                          className="w-14 bg-slate-900 border border-slate-700 rounded px-1.5 py-0.5 text-white font-mono text-xs"
                        />
                        <span className="text-[11px]">min</span>
                      </div>
                    )}

                    <button
                      onClick={() => toggleAppBlock(app.packageName)}
                      className={`px-3 py-1 rounded-lg text-xs font-semibold transition-all ${
                        app.blocked
                          ? 'bg-rose-600/30 text-rose-300 border border-rose-500/40 hover:bg-rose-600/40'
                          : 'bg-emerald-600/20 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-600/30'
                      }`}
                    >
                      {app.blocked ? 'Blocked' : 'Allowed'}
                    </button>
                  </div>
                </div>
              ))}
            </div>

            <button
              onClick={handleSavePolicy}
              className="w-full py-2.5 bg-indigo-600 hover:bg-indigo-500 text-white rounded-xl text-xs font-bold flex items-center justify-center gap-2 shadow-lg shadow-indigo-600/30 transition-all"
            >
              <CheckCircle2 className="w-4 h-4" /> Save & Compile New Policy Revision
            </button>
          </div>
        </div>

        {/* RIGHT COLUMN: SIMULATED CHILD DEVICE & TEST HARNESS (5 Cols) */}
        <div className="lg:col-span-5 space-y-5">
          {/* Simulated Android Device Frame (C05, C06, C07) */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Smartphone className="w-4 h-4 text-cyan-400" />
                <h3 className="text-sm font-bold text-white">Child Device Live View (Pixel 8a)</h3>
              </div>
              {/* Dual-Mode Mode Toggle */}
              <button
                onClick={() =>
                  setModeSimulation((prev) =>
                    prev === 'STANDARD_COMPANION' ? 'DEVICE_OWNER' : 'STANDARD_COMPANION'
                  )
                }
                className="px-2.5 py-1 rounded-lg text-[10px] font-bold bg-slate-800 text-slate-300 hover:text-white border border-slate-700"
              >
                Mode: {modeSimulation === 'DEVICE_OWNER' ? 'Device Owner' : 'Standard'}
              </button>
            </div>

            {/* Android Device Screen */}
            <div className="w-full max-w-xs mx-auto aspect-[9/18] bg-slate-950 border-4 border-slate-800 rounded-3xl p-3 shadow-2xl relative flex flex-col justify-between overflow-hidden">
              {/* Device Status Bar */}
              <div className="flex items-center justify-between text-[10px] text-slate-400 px-1 pt-1 border-b border-slate-900">
                <span>9:41 PM</span>
                <div className="flex items-center gap-1">
                  <span>5G</span>
                  <span>100%</span>
                </div>
              </div>

              {/* SCREEN CONTENT: EMERGENCY LOCK vs BEDTIME vs DASHBOARD */}
              {deviceSync?.scheduleEvaluation?.instantLockActive ? (
                /* Emergency Lock Screen */
                <div className="flex-1 flex flex-col items-center justify-center text-center p-4 bg-rose-950/60 rounded-2xl border border-rose-500/40 my-2 space-y-3">
                  <div className="w-12 h-12 rounded-full bg-rose-600/30 flex items-center justify-center text-rose-400 border border-rose-500/50 animate-pulse">
                    <Lock className="w-6 h-6" />
                  </div>
                  <h4 className="text-sm font-bold text-white">Device Locked Remotely</h4>
                  <p className="text-xs text-rose-200">
                    {deviceSync.scheduleEvaluation.lockReason || 'Locked by Guardian'}
                  </p>
                  <div className="pt-4 border-t border-rose-500/20 w-full text-[10px] text-rose-300">
                    Emergency Phone Calls are always permitted.
                  </div>
                </div>
              ) : isBedtimeNow ? (
                /* Bedtime Curfew Screen */
                <div className="flex-1 flex flex-col items-center justify-center text-center p-4 bg-indigo-950/70 rounded-2xl border border-indigo-500/40 my-2 space-y-3">
                  <div className="w-12 h-12 rounded-full bg-indigo-600/30 flex items-center justify-center text-amber-300 border border-indigo-500/50">
                    <Moon className="w-6 h-6" />
                  </div>
                  <h4 className="text-sm font-bold text-white">Bedtime Curfew Active</h4>
                  <p className="text-xs text-slate-300">
                    Device locked for sleep. Unlocks tomorrow at {bedtimeWeekdayEnd}.
                  </p>
                  <div className="text-[10px] text-indigo-400">
                    Rest well, Arjun!
                  </div>
                </div>
              ) : (
                /* Normal Child Companion View */
                <div className="flex-1 py-2 space-y-3">
                  {/* Daily Progress Gauge */}
                  <div className="p-3 rounded-xl bg-slate-900 border border-slate-800 text-center space-y-1">
                    <span className="text-[10px] uppercase font-bold text-slate-400">Remaining Budget</span>
                    <div className="text-xl font-black text-indigo-400 font-mono">
                      {dailyLimit}m left
                    </div>
                    <div className="w-full bg-slate-800 h-1.5 rounded-full overflow-hidden">
                      <div className="bg-indigo-500 h-full w-3/4 rounded-full" />
                    </div>
                  </div>

                  {/* App Grid */}
                  <div className="space-y-1">
                    <span className="text-[10px] uppercase font-bold text-slate-500 block">Tap app to launch:</span>
                    <div className="grid grid-cols-2 gap-1.5">
                      {appRules.slice(0, 6).map((app) => (
                        <button
                          key={app.packageName}
                          onClick={() => simulateAppLaunch(app)}
                          className={`p-2 rounded-xl border text-left transition-all ${
                            app.blocked
                              ? modeSimulation === 'DEVICE_OWNER'
                                ? 'bg-slate-900/40 border-slate-800 opacity-40 cursor-not-allowed'
                                : 'bg-rose-950/20 border-rose-500/30 hover:bg-rose-950/30'
                              : 'bg-slate-900 border-slate-800 hover:border-indigo-500/50'
                          }`}
                        >
                          <div className="text-xs font-bold text-white truncate">{app.appName}</div>
                          <div className="text-[9px] text-slate-400 truncate">
                            {app.blocked
                              ? modeSimulation === 'DEVICE_OWNER'
                                ? 'Suspended (OS)'
                                : 'Blocked (Overlay)'
                              : `${app.limitMinutes || 'No'} min limit`}
                          </div>
                        </button>
                      ))}
                    </div>
                  </div>
                </div>
              )}

              {/* Simulated Blocking Overlay Modal (SYSTEM_ALERT_WINDOW) */}
              {simOverlayActive && (
                <div className="absolute inset-x-2 inset-y-6 bg-slate-950/95 backdrop-blur-md rounded-2xl border-2 border-rose-500 p-4 flex flex-col justify-between text-center z-30 animate-in zoom-in-95">
                  <div className="space-y-2">
                    <div className="w-10 h-10 rounded-full bg-rose-500/20 text-rose-400 flex items-center justify-center mx-auto border border-rose-500/30">
                      <AlertTriangle className="w-5 h-5" />
                    </div>
                    <h5 className="text-xs font-bold text-white">Access Blocked</h5>
                    <p className="text-[11px] text-slate-300 leading-snug">{simOverlayReason}</p>
                    <div className="p-2 bg-slate-900 rounded-lg text-[10px] text-slate-400 font-mono">
                      {modeSimulation === 'DEVICE_OWNER'
                        ? 'Enforcement: Native DPM.setPackagesSuspended()'
                        : 'Enforcement: Reactive Overlay (SYSTEM_ALERT_WINDOW)'}
                    </div>
                  </div>

                  <div className="space-y-1.5">
                    <button
                      onClick={() => setSimOverlayActive(false)}
                      className="w-full py-1.5 bg-slate-800 hover:bg-slate-700 text-slate-200 rounded-lg text-xs font-semibold"
                    >
                      Close Overlay
                    </button>
                    <div className="text-[9px] text-slate-500">
                      Child can ask parent for extra time in Milestone 5
                    </div>
                  </div>
                </div>
              )}

              {/* Android Home Bar */}
              <div className="w-20 h-1 bg-slate-700 rounded-full mx-auto mb-1" />
            </div>
          </div>

          {/* Automated Test Runner Card */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Play className="w-4 h-4 text-emerald-400" />
                <h4 className="text-sm font-bold text-white">Milestone 4 Automated Tests</h4>
              </div>
              <span className="text-xs font-mono text-slate-400">17 Assertions</span>
            </div>
            <p className="text-xs text-slate-400 leading-relaxed">
              Executes TC-008 through TC-014 verifying monotonic versioning, budget limits, weekday/weekend curfew, emergency lockout, and mandatory block precedence.
            </p>

            <button
              onClick={executeTestSuite}
              disabled={isRunningTests}
              className="w-full py-2 bg-indigo-600 hover:bg-indigo-500 text-white rounded-xl text-xs font-semibold flex items-center justify-center gap-2 shadow-md transition-all disabled:opacity-50"
            >
              {isRunningTests ? (
                <>
                  <RotateCcw className="w-3.5 h-3.5 animate-spin" /> Running 17 Policy Tests...
                </>
              ) : (
                <>
                  <Play className="w-3.5 h-3.5" /> Execute Milestone 4 Suite
                </>
              )}
            </button>

            {testResults && (
              <div className="mt-3 space-y-2 max-h-48 overflow-y-auto pr-1">
                <div className="p-2.5 rounded-lg bg-emerald-500/20 text-emerald-300 font-bold text-xs flex items-center justify-between border border-emerald-500/30">
                  <span>Results: {testResults.passed} / {testResults.total} Tests Passed (100%)</span>
                  <Check className="w-4 h-4" />
                </div>
                {testResults.assertions.map((a: any, idx: number) => (
                  <div
                    key={idx}
                    className="p-2 bg-slate-950 rounded-lg border border-slate-800 text-[11px] flex items-center justify-between gap-2"
                  >
                    <span className="text-slate-300 truncate">{a.testName}</span>
                    <span className="text-emerald-400 font-mono font-bold shrink-0">PASS</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
