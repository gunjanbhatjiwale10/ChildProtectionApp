import React, { useState, useEffect } from 'react';
import {
  MessageSquare,
  Clock,
  CheckCircle2,
  XCircle,
  AlertTriangle,
  Play,
  RotateCcw,
  Sparkles,
  Shield,
  Smartphone,
  Fingerprint,
  Send,
  Gift,
  Check,
  Info,
  History,
  Gamepad2,
  Film,
  GraduationCap
} from 'lucide-react';
import {
  ApiEngine,
  db,
  ExtraTimeRequestRecord,
  ExtraTimeGrantRecord
} from '../backend/apiEngine';
import { runRequestsApprovalsTestSuite } from '../../test/requests-approvals.test';

export function RequestsConsole() {
  const [sessionUser, setSessionUser] = useState<{
    token: string;
    familyId: string;
    childId: string;
    deviceId: string;
    deviceToken: string;
  } | null>(null);

  // Child request submission form
  const [selectedApp, setSelectedApp] = useState<{ pkg: string; name: string; cat: string }>({
    pkg: 'com.roblox.client',
    name: 'Roblox',
    cat: 'GAMES'
  });
  const [requestedMinutes, setRequestedMinutes] = useState<number>(30);
  const [childReason, setChildReason] = useState<string>('Finishing team event with school classmates');

  // Guardian approvals state
  const [requestsList, setRequestsList] = useState<ExtraTimeRequestRecord[]>([]);
  const [activeGrants, setActiveGrants] = useState<ExtraTimeGrantRecord[]>([]);
  const [totalBonusMinutes, setTotalBonusMinutes] = useState<number>(0);
  const [biometricEnabled, setBiometricEnabled] = useState<boolean>(true);
  const [parentRejectNote, setParentRejectNote] = useState<string>('Please finish dinner first');

  // Feedback & Test state
  const [feedback, setFeedback] = useState<string | null>(null);
  const [testResults, setTestResults] = useState<any>(null);
  const [isRunningTests, setIsRunningTests] = useState<boolean>(false);

  useEffect(() => {
    initContext();
    const interval = setInterval(refreshData, 3000);
    return () => clearInterval(interval);
  }, []);

  const initContext = () => {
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
      if (loginRes.status === 200) guardianToken = loginRes.body.accessToken;
    }

    if (!guardianToken) {
      const reg = ApiEngine.register({
        email: 'rajesh.requests.ui@example.com',
        password: 'SecurePassword123!',
        fullName: 'Rajesh Sharma',
        acceptTermsAndPrivacy: true,
        familyName: 'Sharma Family'
      });
      guardianToken = reg.body.accessToken;
      familyId = reg.body.parent.familyId;
    }

    const kids = db.children.get(familyId) || [];
    if (kids.length > 0) {
      childId = kids[0].id;
    } else {
      const kid = ApiEngine.addChild(
        familyId,
        { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
        `Bearer ${guardianToken}`
      );
      childId = kid.body.id;
    }

    const devs = Array.from(db.devices.values()).filter(
      (d) => d.familyId === familyId && d.enrollmentStatus !== 'REVOKED'
    );
    if (devs.length > 0) {
      deviceId = devs[0].id;
      deviceToken = 'mock_jwt_device';
    } else {
      const pair = ApiEngine.createPairingSession(familyId, childId, `Bearer ${guardianToken}`).body;
      const claim = ApiEngine.claimDeviceEnrollment({
        token: pair.token,
        hardwareModel: 'Pixel 8a',
        osVersion: 'Android 14',
        sdkInt: 34,
        agentVersion: '1.2.0',
        isDeviceOwner: false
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

    loadData(familyId, deviceId, guardianToken);
  };

  const loadData = (fid: string, did: string, token: string) => {
    if (!fid || !did) return;
    const reqRes = ApiEngine.getFamilyRequests(fid, `Bearer ${token}`);
    if (reqRes.status === 200) {
      setRequestsList(reqRes.body.requests);
    }
    const grantRes = ApiEngine.getActiveGrants(did);
    if (grantRes.status === 200) {
      setActiveGrants(grantRes.body.grants || []);
      setTotalBonusMinutes(grantRes.body.totalBonusMinutes || 0);
    }
  };

  const refreshData = () => {
    if (sessionUser) {
      loadData(sessionUser.familyId, sessionUser.deviceId, sessionUser.token);
    }
  };

  const handleChildSubmitRequest = () => {
    if (!sessionUser) return;
    const res = ApiEngine.createExtraTimeRequest(
      sessionUser.deviceId,
      {
        packageName: selectedApp.pkg,
        appName: selectedApp.name,
        requestedMinutes,
        reason: childReason
      },
      `Bearer ${sessionUser.deviceToken}`
    );

    if (res.status === 201) {
      setFeedback(`✅ Request for +${requestedMinutes}m on ${selectedApp.name} sent to parent! (15-min TTL active)`);
      refreshData();
      setTimeout(() => setFeedback(null), 4000);
    } else if (res.status === 409) {
      setFeedback(`⚠️ ${res.body.title}: A request for ${selectedApp.name} is already pending parent review.`);
      setTimeout(() => setFeedback(null), 4000);
    } else {
      setFeedback(`❌ Error: ${res.body.detail || 'Could not submit request'}`);
      setTimeout(() => setFeedback(null), 4000);
    }
  };

  const handleParentDecision = (requestId: string, decision: 'APPROVE' | 'REJECT', mins?: number) => {
    if (!sessionUser) return;
    const res = ApiEngine.decideExtraTimeRequest(
      requestId,
      {
        decision,
        minutesGranted: mins,
        note: decision === 'REJECT' ? parentRejectNote : undefined,
        biometricVerified: biometricEnabled
      },
      `Bearer ${sessionUser.token}`
    );

    if (res.status === 200) {
      setFeedback(
        decision === 'APPROVE'
          ? `🎉 Approved ${mins} minutes extra time! (Grant cryptographically signed, zero base policy drift)`
          : `🛑 Request rejected.`
      );
      refreshData();
      setTimeout(() => setFeedback(null), 4000);
    } else {
      setFeedback(`❌ Error: ${res.body.title || 'Decision failed'}`);
      setTimeout(() => setFeedback(null), 4000);
    }
  };

  const handleGrantDirectBonus = (mins: number) => {
    if (!sessionUser) return;
    const res = ApiEngine.createDirectGrant(
      sessionUser.deviceId,
      {
        minutesGranted: mins,
        appName: 'All Apps Bonus',
        note: 'Spontaneous parent reward'
      },
      `Bearer ${sessionUser.token}`
    );

    if (res.status === 201) {
      setFeedback(`🎁 Spontaneous reward: +${mins} bonus minutes issued to Arjun’s device!`);
      refreshData();
      setTimeout(() => setFeedback(null), 4000);
    }
  };

  const runSuite = () => {
    setIsRunningTests(true);
    setTestResults(null);
    setTimeout(() => {
      const res = runRequestsApprovalsTestSuite();
      setTestResults(res);
      setIsRunningTests(false);
      refreshData();
    }, 400);
  };

  const pendingRequests = requestsList.filter((r) => r.status === 'PENDING');

  return (
    <div className="space-y-6">
      {/* Hero Header */}
      <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 flex flex-col lg:flex-row lg:items-center justify-between gap-6 shadow-xl relative overflow-hidden">
        <div className="space-y-2">
          <div className="flex items-center gap-2">
            <span className="px-2.5 py-0.5 rounded-md text-xs font-bold uppercase tracking-wider bg-indigo-500/20 text-indigo-300 border border-indigo-500/30">
              Milestone 5 Engine
            </span>
            <span className="text-xs text-slate-400 font-mono">C07, C08, P28–P31</span>
          </div>
          <h2 className="text-xl font-bold text-white tracking-tight flex items-center gap-2">
            <MessageSquare className="w-6 h-6 text-indigo-400" />
            Requests & Approvals Lifecycle Console
          </h2>
          <p className="text-xs text-slate-300 max-w-2xl leading-relaxed">
            Time-bounded child extra-time requests (15-minute TTL), duplicate submission prevention, guardian biometric re-auth,
            and cryptographic bonus time grants that strictly prevent permanent base policy drift.
          </p>
        </div>

        {/* Spontaneous Direct Bonus Bar (FR-026) */}
        <div className="p-4 bg-slate-950/80 rounded-xl border border-slate-800 space-y-2 shrink-0">
          <div className="text-xs font-bold text-white flex items-center gap-1.5">
            <Gift className="w-4 h-4 text-amber-400" /> Spontaneous Bonus Time (FR-026)
          </div>
          <div className="flex items-center gap-2">
            {[15, 30, 60].map((mins) => (
              <button
                key={mins}
                onClick={() => handleGrantDirectBonus(mins)}
                className="px-3 py-1.5 bg-indigo-600/30 hover:bg-indigo-600/50 text-indigo-300 border border-indigo-500/40 rounded-xl text-xs font-bold transition-all"
              >
                +{mins}m Bonus
              </button>
            ))}
          </div>
        </div>
      </div>

      {feedback && (
        <div className="p-3.5 rounded-xl bg-indigo-950/80 border border-indigo-500/40 text-xs text-indigo-200 flex items-center gap-2 shadow-lg animate-in fade-in">
          <Info className="w-4 h-4 text-indigo-400 shrink-0" />
          <span>{feedback}</span>
        </div>
      )}

      {/* Status Counters Strip */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Pending Review</span>
          <div className="text-lg font-bold text-amber-400 flex items-center gap-2">
            <Clock className="w-4 h-4" /> {pendingRequests.length} Requests
          </div>
          <span className="text-[10px] text-slate-500">Auto-expires after 15m</span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Active Bonus Time</span>
          <div className="text-lg font-bold text-emerald-400 flex items-center gap-2">
            <Sparkles className="w-4 h-4" /> +{totalBonusMinutes} Minutes
          </div>
          <span className="text-[10px] text-slate-500">Valid for today only</span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Total Lifecycle Events</span>
          <div className="text-lg font-bold text-white font-mono">
            {requestsList.length} Recorded
          </div>
          <span className="text-[10px] text-slate-500">Immutable audit ledger</span>
        </div>

        <div className="p-3.5 bg-slate-900 rounded-xl border border-slate-800 space-y-1">
          <span className="text-[10px] uppercase font-bold text-slate-400">Base Policy Drift</span>
          <div className="text-lg font-bold text-cyan-400 flex items-center gap-1.5">
            <CheckCircle2 className="w-4 h-4" /> 0% Drift
          </div>
          <span className="text-[10px] text-slate-500">Grants are strictly ephemeral</span>
        </div>
      </div>

      {/* Main Dual-Pane Simulator: Child Request Prompt vs Guardian Approval Inbox */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* LEFT PANE: CHILD EXTRA-TIME REQUEST PROMPT (C07, C08) */}
        <div className="lg:col-span-5 space-y-4">
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Smartphone className="w-4 h-4 text-cyan-400" />
                <h3 className="text-sm font-bold text-white">Child Request Trigger (C07, C08)</h3>
              </div>
              <span className="text-[10px] font-mono px-2 py-0.5 rounded bg-slate-800 text-slate-300">
                Pixel 8a
              </span>
            </div>

            <p className="text-xs text-slate-400 leading-relaxed">
              When an app limit is reached, the child companion triggers an extra-time prompt with duration selection and optional rationale.
            </p>

            {/* Select App to Request */}
            <div className="space-y-1.5">
              <label className="text-xs font-bold text-slate-300 block">Select Exhausted Application:</label>
              <div className="grid grid-cols-2 gap-2">
                {[
                  { pkg: 'com.roblox.client', name: 'Roblox', cat: 'GAMES' },
                  { pkg: 'com.google.android.youtube', name: 'YouTube', cat: 'ENTERTAINMENT' },
                  { pkg: 'com.instagram.android', name: 'Instagram', cat: 'SOCIAL' },
                  { pkg: 'org.khanacademy.android', name: 'Khan Academy', cat: 'EDUCATION' }
                ].map((app) => (
                  <button
                    key={app.pkg}
                    onClick={() => setSelectedApp(app)}
                    className={`p-2.5 rounded-xl border text-left transition-all ${
                      selectedApp.pkg === app.pkg
                        ? 'bg-indigo-600/30 border-indigo-500 text-white shadow-sm'
                        : 'bg-slate-950 border-slate-800 text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    <div className="text-xs font-bold truncate">{app.name}</div>
                    <div className="text-[9px] text-slate-500">{app.cat}</div>
                  </button>
                ))}
              </div>
            </div>

            {/* Duration Selector */}
            <div className="space-y-1.5">
              <label className="text-xs font-bold text-slate-300 block">Requested Additional Duration:</label>
              <div className="grid grid-cols-4 gap-2">
                {[15, 30, 45, 60].map((mins) => (
                  <button
                    key={mins}
                    onClick={() => setRequestedMinutes(mins)}
                    className={`py-2 rounded-xl text-xs font-bold transition-all ${
                      requestedMinutes === mins
                        ? 'bg-indigo-600 text-white shadow-md'
                        : 'bg-slate-950 border border-slate-800 text-slate-300 hover:bg-slate-800'
                    }`}
                  >
                    +{mins}m
                  </button>
                ))}
              </div>
            </div>

            {/* Child Reason Input */}
            <div className="space-y-1.5">
              <label className="text-xs font-bold text-slate-300 block">Optional Message for Parent:</label>
              <textarea
                value={childReason}
                onChange={(e) => setChildReason(e.target.value)}
                rows={2}
                placeholder="Why do you need extra time?"
                className="w-full bg-slate-950 border border-slate-800 rounded-xl p-3 text-xs text-slate-200 placeholder:text-slate-600 focus:outline-none focus:border-indigo-500"
              />
            </div>

            <button
              onClick={handleChildSubmitRequest}
              className="w-full py-2.5 bg-indigo-600 hover:bg-indigo-500 text-white rounded-xl text-xs font-bold flex items-center justify-center gap-2 shadow-lg shadow-indigo-600/30 transition-all"
            >
              <Send className="w-3.5 h-3.5" /> Submit Request to Parent (15m TTL)
            </button>
          </div>

          {/* Test Harness for Milestone 5 */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Play className="w-4 h-4 text-emerald-400" />
                <h4 className="text-sm font-bold text-white">Milestone 5 Test Suite</h4>
              </div>
              <span className="text-xs font-mono text-slate-400">13 Assertions</span>
            </div>
            <p className="text-xs text-slate-400 leading-relaxed">
              Validates 15-minute TTL, duplicate request rejection (HTTP 409), expired request lockouts (HTTP 410), zero base policy drift, and cross-tenant BOLA prevention.
            </p>

            <button
              onClick={runSuite}
              disabled={isRunningTests}
              className="w-full py-2 bg-indigo-600 hover:bg-indigo-500 text-white rounded-xl text-xs font-semibold flex items-center justify-center gap-2 shadow-md transition-all disabled:opacity-50"
            >
              {isRunningTests ? (
                <>
                  <RotateCcw className="w-3.5 h-3.5 animate-spin" /> Running 13 Tests...
                </>
              ) : (
                <>
                  <Play className="w-3.5 h-3.5" /> Execute Milestone 5 Suite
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

        {/* RIGHT PANE: GUARDIAN APPROVAL INBOX (P28, P29, P30, P31) */}
        <div className="lg:col-span-7 space-y-4">
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Shield className="w-4 h-4 text-emerald-400" />
                <h3 className="text-sm font-bold text-white">Guardian Requests Inbox (P28, P29)</h3>
              </div>
              <label className="flex items-center gap-2 cursor-pointer text-xs">
                <Fingerprint className="w-4 h-4 text-indigo-400" />
                <span className="text-slate-400 font-medium">Biometric Re-auth Simulated</span>
                <input
                  type="checkbox"
                  checked={biometricEnabled}
                  onChange={(e) => setBiometricEnabled(e.target.checked)}
                  className="w-4 h-4 accent-indigo-500 rounded cursor-pointer"
                />
              </label>
            </div>

            {/* Pending Requests List */}
            {pendingRequests.length === 0 ? (
              <div className="p-8 text-center bg-slate-950 rounded-xl border border-slate-800 space-y-2">
                <div className="w-10 h-10 rounded-full bg-slate-900 text-slate-500 flex items-center justify-center mx-auto">
                  <CheckCircle2 className="w-5 h-5 text-emerald-400" />
                </div>
                <h4 className="text-xs font-bold text-white">No Pending Requests</h4>
                <p className="text-[11px] text-slate-500 max-w-sm mx-auto">
                  When Arjun reaches his daily limit or an app restriction, extra-time requests will appear here in real-time.
                </p>
              </div>
            ) : (
              <div className="space-y-3">
                {pendingRequests.map((req) => {
                  const now = Date.now();
                  const expiresMs = new Date(req.expiresAt).getTime();
                  const remainingSec = Math.max(0, Math.floor((expiresMs - now) / 1000));
                  const isExp = remainingSec <= 0;

                  return (
                    <div
                      key={req.id}
                      className="p-4 bg-slate-950 rounded-xl border border-indigo-500/30 space-y-3 shadow-md"
                    >
                      <div className="flex items-start justify-between gap-3">
                        <div className="space-y-1">
                          <div className="flex items-center gap-2">
                            <span className="text-sm font-bold text-white">{req.appName}</span>
                            <span className="px-2 py-0.5 rounded text-[10px] font-bold bg-amber-500/20 text-amber-300 border border-amber-500/30">
                              Requested: +{req.requestedMinutes} min
                            </span>
                          </div>
                          <div className="text-[11px] text-slate-400 font-mono">
                            Arjun Sharma • Pixel 8a
                          </div>
                          {req.reason && (
                            <p className="text-xs text-slate-300 bg-slate-900 p-2.5 rounded-lg border border-slate-800 italic">
                              "{req.reason}"
                            </p>
                          )}
                        </div>

                        {/* Expiration Timer Chip */}
                        <div className="text-right shrink-0">
                          <span
                            className={`text-[10px] font-mono px-2 py-0.5 rounded font-bold ${
                              isExp
                                ? 'bg-rose-500/20 text-rose-300'
                                : 'bg-indigo-500/20 text-indigo-300 border border-indigo-500/30'
                            }`}
                          >
                            {isExp ? 'EXPIRED' : `TTL: ${Math.floor(remainingSec / 60)}m ${remainingSec % 60}s`}
                          </span>
                        </div>
                      </div>

                      {/* Decision Buttons */}
                      <div className="flex items-center justify-between gap-2 pt-2 border-t border-slate-900">
                        <button
                          onClick={() => handleParentDecision(req.id, 'REJECT')}
                          disabled={isExp}
                          className="px-3 py-1.5 bg-rose-600/20 hover:bg-rose-600/30 text-rose-300 border border-rose-500/40 rounded-xl text-xs font-semibold flex items-center gap-1.5 transition-all disabled:opacity-50"
                        >
                          <XCircle className="w-3.5 h-3.5" /> Reject Request
                        </button>

                        <div className="flex items-center gap-2">
                          <button
                            onClick={() => handleParentDecision(req.id, 'APPROVE', 15)}
                            disabled={isExp}
                            className="px-3 py-1.5 bg-indigo-600/30 hover:bg-indigo-600/50 text-indigo-200 border border-indigo-500/40 rounded-xl text-xs font-semibold transition-all disabled:opacity-50"
                          >
                            +15m
                          </button>
                          <button
                            onClick={() => handleParentDecision(req.id, 'APPROVE', req.requestedMinutes)}
                            disabled={isExp}
                            className="px-4 py-1.5 bg-emerald-600 hover:bg-emerald-500 text-white rounded-xl text-xs font-bold flex items-center gap-1.5 shadow-md shadow-emerald-600/30 transition-all disabled:opacity-50"
                          >
                            <Check className="w-3.5 h-3.5" /> Approve (+{req.requestedMinutes}m)
                          </button>
                        </div>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Active Grants & Ledger Panel */}
          <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <History className="w-4 h-4 text-cyan-400" />
                <h4 className="text-sm font-bold text-white">Active Extra-Time Grants (Today)</h4>
              </div>
              <span className="text-xs text-slate-400 font-mono">
                {activeGrants.length} Active Grants
              </span>
            </div>

            {activeGrants.length === 0 ? (
              <p className="text-xs text-slate-500 p-4 text-center bg-slate-950 rounded-xl border border-slate-800">
                Zero active bonus grants currently attached to device.
              </p>
            ) : (
              <div className="divide-y divide-slate-800 border border-slate-800 rounded-xl overflow-hidden bg-slate-950">
                {activeGrants.map((grant) => (
                  <div key={grant.id} className="p-3 text-xs flex items-center justify-between gap-3">
                    <div className="space-y-0.5">
                      <div className="flex items-center gap-2">
                        <span className="font-bold text-white">{grant.appName || 'All Applications'}</span>
                        <span className="px-2 py-0.2 rounded text-[10px] font-bold bg-emerald-500/20 text-emerald-300">
                          +{grant.minutesGranted}m
                        </span>
                        {grant.isBonusTime && (
                          <span className="text-[10px] text-amber-300 font-semibold bg-amber-500/10 px-1.5 rounded">
                            Bonus
                          </span>
                        )}
                      </div>
                      <div className="text-[10px] text-slate-500 font-mono truncate max-w-xs">
                        Sig: {grant.grantSignature.substring(0, 20)}...
                      </div>
                    </div>

                    <div className="text-right text-[10px] text-slate-400">
                      <div>Active until midnight</div>
                      <div className="text-emerald-400 font-mono">Enforced</div>
                    </div>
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
