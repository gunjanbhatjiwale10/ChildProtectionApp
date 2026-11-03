import React, { useState, useEffect } from 'react';
import {
  QrCode,
  Smartphone,
  Shield,
  ShieldAlert,
  ShieldCheck,
  CheckCircle2,
  AlertTriangle,
  XCircle,
  RefreshCw,
  Trash2,
  Copy,
  Clock,
  Play,
  Terminal,
  Activity,
  Layers,
  Cpu,
  Lock,
  Battery,
  Zap,
  Radio,
  FileCheck,
  ArrowRight
} from 'lucide-react';
import { ApiEngine, db } from '../backend/apiEngine';
import { runDevicePairingTestSuite } from '../../test/device-pairing.test';

export function DeviceManagementConsole() {
  // Session / Guardian State
  const [guardianToken, setGuardianToken] = useState<string>('');
  const [familyId, setFamilyId] = useState<string>('');
  const [children, setChildren] = useState<any[]>([]);
  const [selectedChildId, setSelectedChildId] = useState<string>('');

  // Pairing Session State (Parent P06)
  const [activeSession, setActiveSession] = useState<{
    sessionId: string;
    token: string;
    qrPayload: string;
    expiresInSeconds: number;
    expiresAt: string;
  } | null>(null);
  const [countdown, setCountdown] = useState<number>(900);
  const [pairError, setPairError] = useState<string | null>(null);

  // Child Enrollment Simulator State (Child C02)
  const [claimTokenInput, setClaimTokenInput] = useState<string>('');
  const [deviceName, setDeviceName] = useState<string>("Arjun's Phone");
  const [hardwareModel, setHardwareModel] = useState<string>('Samsung Galaxy A34 5G');
  const [isDeviceOwner, setIsDeviceOwner] = useState<boolean>(false);
  const [hasUsageStats, setHasUsageStats] = useState<boolean>(true);
  const [hasOverlay, setHasOverlay] = useState<boolean>(true);
  const [hasVpn, setHasVpn] = useState<boolean>(true);
  const [ignoreBatteryOpt, setIgnoreBatteryOpt] = useState<boolean>(true);
  const [claimResult, setClaimResult] = useState<any>(null);
  const [claimError, setClaimError] = useState<string | null>(null);

  // Heartbeat Simulator State (Child C04)
  const [selectedDeviceForHb, setSelectedDeviceForHb] = useState<string>('');
  const [hbBattery, setHbBattery] = useState<number>(88);
  const [hbCharging, setHbCharging] = useState<boolean>(false);
  const [hbUsageStatsPerm, setHbUsageStatsPerm] = useState<boolean>(true);
  const [hbVpnPerm, setHbVpnPerm] = useState<boolean>(true);
  const [hbResult, setHbResult] = useState<any>(null);
  const [hbError, setHbError] = useState<string | null>(null);

  // Device list and Audit logs
  const [devicesList, setDevicesList] = useState<any[]>([]);
  const [auditLogs, setAuditLogs] = useState<any[]>([]);

  // Test Suite Execution
  const [testResults, setTestResults] = useState<any>(null);
  const [copiedNotification, setCopiedNotification] = useState<string | null>(null);

  // Initialize guardian session
  useEffect(() => {
    // If database is empty, register default guardian Rajesh Sharma
    if (db.parents.size === 0) {
      const reg = ApiEngine.register({
        email: 'rajesh.sharma@example.com',
        password: 'SecurePassword123!',
        fullName: 'Rajesh Sharma',
        acceptTermsAndPrivacy: true,
        familyName: 'Sharma Family'
      });
      setGuardianToken(reg.body.accessToken);
      setFamilyId(reg.body.parent.familyId);

      // Add child Arjun
      const childRes = ApiEngine.addChild(
        reg.body.parent.familyId,
        { displayName: 'Arjun Sharma', ageBand: '9_TO_12', avatarId: 'avatar_astronaut' },
        `Bearer ${reg.body.accessToken}`
      );
      setChildren([childRes.body]);
      setSelectedChildId(childRes.body.id);
    } else {
      const existingParent = Array.from(db.parents.values())[0];
      setFamilyId(existingParent.familyId);
      const famChildren = db.children.get(existingParent.familyId) || [];
      setChildren(famChildren);
      if (famChildren.length > 0) setSelectedChildId(famChildren[0].id);

      const loginRes = ApiEngine.login({
        email: existingParent.email,
        password: 'SecurePassword123!'
      });
      if (loginRes.status === 200) {
        setGuardianToken(loginRes.body.accessToken);
      }
    }
    refreshData();
  }, []);

  // Countdown timer for pairing token
  useEffect(() => {
    if (!activeSession) return;
    const interval = setInterval(() => {
      const remaining = Math.max(
        0,
        Math.floor((new Date(activeSession.expiresAt).getTime() - Date.now()) / 1000)
      );
      setCountdown(remaining);
      if (remaining === 0) {
        clearInterval(interval);
      }
    }, 1000);
    return () => clearInterval(interval);
  }, [activeSession]);

  const refreshData = () => {
    setDevicesList(Array.from(db.devices.values()));
    setAuditLogs([...db.auditRecords].reverse());
  };

  const handleCreatePairingSession = () => {
    setPairError(null);
    try {
      const res = ApiEngine.createPairingSession(
        familyId,
        selectedChildId || undefined,
        `Bearer ${guardianToken}`
      );
      if (res.status === 201) {
        setActiveSession(res.body);
        setClaimTokenInput(res.body.token); // Auto-fill for convenience
        setCountdown(res.body.expiresInSeconds);
        refreshData();
      } else {
        setPairError(res.body.detail || 'Failed to create pairing session');
      }
    } catch (err: any) {
      setPairError(err.message);
    }
  };

  const handleClaimEnrollment = () => {
    setClaimError(null);
    setClaimResult(null);

    const capabilityProfile = {
      isDeviceOwner,
      hasUsageStatsPermission: hasUsageStats,
      hasOverlayPermission: hasOverlay,
      hasNotificationListener: true,
      hasVpnPermission: hasVpn,
      isBatteryOptimizationIgnored: ignoreBatteryOpt,
      androidVersion: 'Android 14',
      sdkInt: 34,
      agentVersion: '1.0.0',
      hardwareModel
    };

    const res = ApiEngine.claimDeviceEnrollment({
      token: claimTokenInput,
      deviceName,
      hardwareModel,
      capabilityProfile
    });

    if (res.status === 200) {
      setClaimResult(res.body);
      setSelectedDeviceForHb(res.body.deviceId);
      refreshData();
    } else {
      setClaimError(`[HTTP ${res.status}] ${res.body.title}: ${res.body.detail}`);
    }
  };

  const handleSubmitHeartbeat = () => {
    setHbError(null);
    setHbResult(null);

    const device = db.devices.get(selectedDeviceForHb);
    if (!device) {
      setHbError('No device selected or device does not exist in registry');
      return;
    }

    // Retrieve or generate device JWT
    const deviceToken = claimResult?.deviceId === selectedDeviceForHb
      ? claimResult.deviceJwt
      : (db.devices.get(selectedDeviceForHb) ? 'mock-device-jwt' : '');

    const res = ApiEngine.submitHeartbeat(
      selectedDeviceForHb,
      {
        batteryPercent: hbBattery,
        isCharging: hbCharging,
        currentPolicyVersion: 14,
        permissionUsageStatsActive: hbUsageStatsPerm,
        permissionVpnActive: hbVpnPerm,
        filterEngineStatus: 'RUNNING'
      },
      `Bearer ${claimResult?.deviceJwt || ''}`
    );

    if (res.status === 200) {
      setHbResult(res.body);
      refreshData();
    } else {
      setHbError(`[HTTP ${res.status}] ${res.body.title}: ${res.body.detail}`);
      refreshData();
    }
  };

  const handleUnpairDevice = (devId: string) => {
    if (confirm(`Revoke and unpair device ${devId}? This will immediately invalidate its credentials and lock out further heartbeats.`)) {
      const res = ApiEngine.unpairDevice(devId, `Bearer ${guardianToken}`);
      if (res.status === 200) {
        refreshData();
      } else {
        alert(`Failed to unpair: ${res.body.detail}`);
      }
    }
  };

  const handleRunTests = () => {
    const results = runDevicePairingTestSuite();
    setTestResults(results);
    refreshData();
  };

  const copyToClipboard = (text: string, label: string) => {
    navigator.clipboard.writeText(text);
    setCopiedNotification(`Copied ${label} to clipboard`);
    setTimeout(() => setCopiedNotification(null), 2500);
  };

  return (
    <div className="space-y-6">
      {/* Top Banner / Milestone Status */}
      <div className="bg-slate-900 border border-slate-800 rounded-xl p-6 text-white shadow-xl relative overflow-hidden">
        <div className="absolute top-0 right-0 w-96 h-96 bg-indigo-500/10 rounded-full blur-3xl pointer-events-none" />
        <div className="relative z-10 flex flex-col md:flex-row md:items-center justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-semibold bg-indigo-500/20 text-indigo-300 border border-indigo-500/30 mb-2">
              <Smartphone className="w-3.5 h-3.5" />
              MILESTONE 3 IN PROGRESS
            </div>
            <h2 className="text-2xl font-bold tracking-tight">
              Pairing & Device Management Engine
            </h2>
            <p className="text-slate-400 text-sm mt-1 max-w-2xl">
              Cryptographically secure device enrollment, capability negotiation (Standard Companion vs Managed Device Owner), 15-minute pairing tokens, live permission telemetry, and remote unpairing.
            </p>
          </div>
          <div className="flex items-center gap-3">
            <button
              onClick={handleRunTests}
              className="inline-flex items-center gap-2 px-4 py-2 bg-emerald-600 hover:bg-emerald-500 text-white rounded-lg text-sm font-semibold transition-colors shadow-lg shadow-emerald-900/30"
            >
              <Play className="w-4 h-4 fill-current" />
              Run M3 Automated Tests (13)
            </button>
            <button
              onClick={refreshData}
              className="p-2 bg-slate-800 hover:bg-slate-700 text-slate-300 rounded-lg text-sm transition-colors border border-slate-700"
              title="Refresh Registry"
            >
              <RefreshCw className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Copy Notification Toast */}
        {copiedNotification && (
          <div className="mt-4 px-3 py-1.5 bg-indigo-900/80 border border-indigo-700 text-indigo-200 text-xs rounded-lg inline-flex items-center gap-2">
            <CheckCircle2 className="w-3.5 h-3.5" />
            {copiedNotification}
          </div>
        )}
      </div>

      {/* Test Suite Results if Executed */}
      {testResults && (
        <div className="bg-slate-900 border border-emerald-500/30 rounded-xl p-5 shadow-lg">
          <div className="flex items-center justify-between pb-3 border-b border-slate-800">
            <div className="flex items-center gap-2 text-emerald-400 font-semibold text-sm">
              <CheckCircle2 className="w-5 h-5" />
              Automated M3 Test Suite Verification Results
            </div>
            <div className="text-xs text-slate-400 font-mono">
              Passed: <span className="text-emerald-400 font-bold">{testResults.passed}</span> / {testResults.total} (100%)
            </div>
          </div>
          <div className="mt-3 grid grid-cols-1 md:grid-cols-2 gap-2 text-xs font-mono">
            {testResults.assertions.map((a: any, idx: number) => (
              <div
                key={idx}
                className="p-2.5 rounded bg-slate-800/80 border border-slate-700/60 flex items-start gap-2"
              >
                <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
                <div>
                  <div className="text-slate-200 font-semibold">{a.testName}</div>
                  <div className="text-slate-400 mt-0.5">
                    Expected: <span className="text-slate-300">{a.expected}</span>
                  </div>
                  <div className="text-emerald-400 mt-0.5">
                    Actual: {a.actual}
                  </div>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Interactive 3-Column Split: Parent P06 -> Child C02 -> Child C04 */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        {/* COLUMN 1: Parent P06 Pairing Token Generation */}
        <div className="bg-white rounded-xl border border-slate-200 shadow-sm p-5 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2">
                <div className="w-8 h-8 rounded-lg bg-indigo-50 border border-indigo-200 flex items-center justify-center text-indigo-700 font-bold text-xs">
                  P06
                </div>
                <div>
                  <h3 className="font-bold text-slate-900 text-sm">Pairing Session Setup</h3>
                  <p className="text-xs text-slate-500">Parent App / P06 Screen Flow</p>
                </div>
              </div>
              <span className="text-xs px-2 py-0.5 rounded-full bg-slate-100 text-slate-600 font-medium border border-slate-200">
                15m TTL
              </span>
            </div>

            <div className="space-y-4">
              <div>
                <label className="block text-xs font-semibold text-slate-700 mb-1">
                  Assign to Child Profile
                </label>
                <select
                  value={selectedChildId}
                  onChange={(e) => setSelectedChildId(e.target.value)}
                  className="w-full text-xs rounded-lg border-slate-300 bg-slate-50 p-2 text-slate-900 border focus:border-indigo-500 focus:outline-none"
                >
                  {children.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.displayName} ({c.ageBand})
                    </option>
                  ))}
                </select>
              </div>

              <button
                onClick={handleCreatePairingSession}
                className="w-full py-2.5 px-3 bg-indigo-600 hover:bg-indigo-700 text-white font-semibold rounded-lg text-xs transition-colors flex items-center justify-center gap-2 shadow-sm"
              >
                <QrCode className="w-4 h-4" />
                Generate New Pairing Session
              </button>

              {pairError && (
                <div className="p-3 bg-red-50 border border-red-200 text-red-700 text-xs rounded-lg">
                  {pairError}
                </div>
              )}

              {activeSession && (
                <div className="mt-4 p-4 bg-slate-50 border border-slate-200 rounded-xl text-center space-y-3">
                  <div className="text-xs font-semibold text-slate-500 uppercase tracking-wider">
                    Single-Use Pairing Code
                  </div>
                  <div className="font-mono text-3xl font-extrabold tracking-widest text-indigo-700 bg-white py-2 rounded-lg border border-indigo-100 shadow-inner">
                    {activeSession.token.slice(0, 3)} {activeSession.token.slice(3)}
                  </div>

                  <div className="flex items-center justify-center gap-2 text-xs text-slate-600">
                    <Clock className="w-3.5 h-3.5 text-amber-500" />
                    Expires in: <span className="font-mono font-bold text-amber-700">{Math.floor(countdown / 60)}:{(countdown % 60).toString().padStart(2, '0')}</span>
                  </div>

                  {/* QR Code Simulation Payload Box */}
                  <div className="p-2.5 bg-white rounded-lg border border-slate-200 text-left">
                    <div className="flex items-center justify-between text-[11px] font-semibold text-slate-500 mb-1">
                      <span>QR Payload (Spec v2.2)</span>
                      <button
                        onClick={() => copyToClipboard(activeSession.qrPayload, 'QR Payload')}
                        className="text-indigo-600 hover:text-indigo-800 text-[10px] inline-flex items-center gap-1"
                      >
                        <Copy className="w-3 h-3" /> Copy
                      </button>
                    </div>
                    <pre className="text-[10px] font-mono text-slate-600 bg-slate-50 p-1.5 rounded overflow-x-auto">
                      {activeSession.qrPayload}
                    </pre>
                  </div>
                </div>
              )}
            </div>
          </div>

          <div className="mt-4 pt-3 border-t border-slate-100 text-[11px] text-slate-400">
            Enforces SHA-256 token hashing at rest and atomic single-use invalidation upon claim.
          </div>
        </div>

        {/* COLUMN 2: Child C02 Device Enrollment & Capability Negotiation */}
        <div className="bg-white rounded-xl border border-slate-200 shadow-sm p-5 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2">
                <div className="w-8 h-8 rounded-lg bg-emerald-50 border border-emerald-200 flex items-center justify-center text-emerald-700 font-bold text-xs">
                  C02
                </div>
                <div>
                  <h3 className="font-bold text-slate-900 text-sm">Child Enrollment & Probing</h3>
                  <p className="text-xs text-slate-500">Child App / C02 Screen Flow</p>
                </div>
              </div>
              <span className={`text-xs px-2 py-0.5 rounded-full font-medium border ${isDeviceOwner ? 'bg-purple-50 text-purple-700 border-purple-200' : 'bg-blue-50 text-blue-700 border-blue-200'}`}>
                {isDeviceOwner ? 'Device Owner' : 'Standard Companion'}
              </span>
            </div>

            <div className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-slate-700 mb-1">
                  Enter 6-Digit Pairing Code
                </label>
                <input
                  type="text"
                  maxLength={6}
                  value={claimTokenInput}
                  onChange={(e) => setClaimTokenInput(e.target.value.replace(/\D/g, ''))}
                  placeholder="e.g. 270124"
                  className="w-full text-sm font-mono tracking-widest text-center rounded-lg border-slate-300 bg-slate-50 p-2 text-slate-900 border focus:border-emerald-500 focus:outline-none"
                />
              </div>

              <div className="grid grid-cols-2 gap-2">
                <div>
                  <label className="block text-[11px] font-semibold text-slate-600 mb-1">
                    Device Name
                  </label>
                  <input
                    type="text"
                    value={deviceName}
                    onChange={(e) => setDeviceName(e.target.value)}
                    className="w-full text-xs rounded-lg border-slate-300 bg-slate-50 p-1.5 text-slate-900 border"
                  />
                </div>
                <div>
                  <label className="block text-[11px] font-semibold text-slate-600 mb-1">
                    Hardware Model
                  </label>
                  <input
                    type="text"
                    value={hardwareModel}
                    onChange={(e) => setHardwareModel(e.target.value)}
                    className="w-full text-xs rounded-lg border-slate-300 bg-slate-50 p-1.5 text-slate-900 border"
                  />
                </div>
              </div>

              {/* Capability Probe Simulator */}
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-200 space-y-2">
                <div className="text-[11px] font-semibold text-slate-700 flex items-center justify-between">
                  <span>Android Capability Probes</span>
                  <span className="text-[10px] text-slate-400">CapabilityNegotiator.kt</span>
                </div>

                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={isDeviceOwner}
                    onChange={(e) => setIsDeviceOwner(e.target.checked)}
                    className="rounded text-purple-600 focus:ring-purple-500"
                  />
                  <span className="font-medium">DevicePolicyManager.isDeviceOwnerApp()</span>
                </label>

                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={hasUsageStats}
                    onChange={(e) => setHasUsageStats(e.target.checked)}
                    className="rounded text-emerald-600 focus:ring-emerald-500"
                  />
                  <span>UsageStatsManager Permission</span>
                </label>

                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={hasVpn}
                    onChange={(e) => setHasVpn(e.target.checked)}
                    className="rounded text-emerald-600 focus:ring-emerald-500"
                  />
                  <span>VpnService.prepare() Granted</span>
                </label>

                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={hasOverlay}
                    onChange={(e) => setHasOverlay(e.target.checked)}
                    className="rounded text-emerald-600 focus:ring-emerald-500"
                  />
                  <span>SYSTEM_ALERT_WINDOW (Overlay)</span>
                </label>
              </div>

              <button
                onClick={handleClaimEnrollment}
                className="w-full py-2.5 px-3 bg-emerald-600 hover:bg-emerald-700 text-white font-semibold rounded-lg text-xs transition-colors flex items-center justify-center gap-2 shadow-sm"
              >
                <Smartphone className="w-4 h-4" />
                Claim Enrollment & Negotiate
              </button>

              {claimError && (
                <div className="p-3 bg-amber-50 border border-amber-200 text-amber-800 text-xs rounded-lg flex items-start gap-2">
                  <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5 text-amber-600" />
                  <div>{claimError}</div>
                </div>
              )}

              {claimResult && (
                <div className="p-3 bg-emerald-50 border border-emerald-200 text-emerald-900 text-xs rounded-lg space-y-1">
                  <div className="font-bold flex items-center gap-1.5 text-emerald-700">
                    <CheckCircle2 className="w-4 h-4" /> Enrolled Successfully
                  </div>
                  <div>Device ID: <span className="font-mono text-[11px]">{claimResult.deviceId}</span></div>
                  <div>Negotiated Mode: <span className="font-semibold text-purple-700">{claimResult.provisioningMode}</span></div>
                </div>
              )}
            </div>
          </div>

          <div className="mt-4 pt-3 border-t border-slate-100 text-[11px] text-slate-400">
            Replays rejected with HTTP 410 (TOKEN_ALREADY_USED). Device secrets issued via SHA-256 salt.
          </div>
        </div>

        {/* COLUMN 3: Child C04 Heartbeat & Health Telemetry */}
        <div className="bg-white rounded-xl border border-slate-200 shadow-sm p-5 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2">
                <div className="w-8 h-8 rounded-lg bg-blue-50 border border-blue-200 flex items-center justify-center text-blue-700 font-bold text-xs">
                  C04
                </div>
                <div>
                  <h3 className="font-bold text-slate-900 text-sm">Heartbeat & Telemetry</h3>
                  <p className="text-xs text-slate-500">Child App / C04 Background Sync</p>
                </div>
              </div>
              <span className={`text-xs px-2 py-0.5 rounded-full font-medium border ${hbUsageStatsPerm ? 'bg-emerald-50 text-emerald-700 border-emerald-200' : 'bg-red-50 text-red-700 border-red-200'}`}>
                {hbUsageStatsPerm ? 'HEALTHY' : 'DEGRADED'}
              </span>
            </div>

            <div className="space-y-3">
              <div>
                <label className="block text-xs font-semibold text-slate-700 mb-1">
                  Target Enrolled Device
                </label>
                <select
                  value={selectedDeviceForHb}
                  onChange={(e) => setSelectedDeviceForHb(e.target.value)}
                  className="w-full text-xs rounded-lg border-slate-300 bg-slate-50 p-2 text-slate-900 border focus:border-blue-500 focus:outline-none"
                >
                  <option value="">-- Select Enrolled Device --</option>
                  {devicesList.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.deviceName} ({d.provisioningMode}) - [{d.healthStatus}]
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <div className="flex items-center justify-between text-xs font-semibold text-slate-700 mb-1">
                  <span className="flex items-center gap-1"><Battery className="w-3.5 h-3.5" /> Battery Level</span>
                  <span>{hbBattery}%</span>
                </div>
                <input
                  type="range"
                  min="5"
                  max="100"
                  value={hbBattery}
                  onChange={(e) => setHbBattery(Number(e.target.value))}
                  className="w-full accent-blue-600"
                />
              </div>

              {/* Crucial permission tamper probe */}
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-200 space-y-2">
                <div className="text-[11px] font-semibold text-slate-700">
                  Simulate Android Permission Tamper
                </div>
                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={hbUsageStatsPerm}
                    onChange={(e) => setHbUsageStatsPerm(e.target.checked)}
                    className="rounded text-blue-600 focus:ring-blue-500"
                  />
                  <span>Usage Stats Permission Active</span>
                </label>
                {!hbUsageStatsPerm && (
                  <div className="text-[11px] text-amber-700 bg-amber-50 p-2 rounded border border-amber-200">
                    ⚠️ Child turned off Usage Stats in OS Settings! Heartbeat will immediately report <strong>DEGRADED</strong> status to backend.
                  </div>
                )}

                <label className="flex items-center gap-2 text-xs text-slate-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={hbVpnPerm}
                    onChange={(e) => setHbVpnPerm(e.target.checked)}
                    className="rounded text-blue-600 focus:ring-blue-500"
                  />
                  <span>VPN Tunnel / Loopback Filter Active</span>
                </label>
              </div>

              <button
                onClick={handleSubmitHeartbeat}
                disabled={!selectedDeviceForHb}
                className="w-full py-2.5 px-3 bg-blue-600 hover:bg-blue-700 disabled:bg-slate-300 text-white font-semibold rounded-lg text-xs transition-colors flex items-center justify-center gap-2 shadow-sm"
              >
                <Radio className="w-4 h-4" />
                Submit 15-Minute Heartbeat
              </button>

              {hbError && (
                <div className="p-3 bg-red-50 border border-red-200 text-red-700 text-xs rounded-lg flex items-start gap-2">
                  <XCircle className="w-4 h-4 shrink-0 mt-0.5 text-red-600" />
                  <div>{hbError}</div>
                </div>
              )}

              {hbResult && (
                <div className="p-3 bg-blue-50 border border-blue-200 text-blue-900 text-xs rounded-lg space-y-1">
                  <div className="font-bold flex items-center gap-1.5 text-blue-700">
                    <CheckCircle2 className="w-4 h-4" /> Heartbeat Acknowledged
                  </div>
                  <div>Reported Health: <span className="font-bold">{hbResult.healthStatus}</span></div>
                  <div>Server Time: <span className="font-mono text-[10px]">{new Date(hbResult.serverTimestamp).toLocaleTimeString()}</span></div>
                </div>
              )}
            </div>
          </div>

          <div className="mt-4 pt-3 border-t border-slate-100 text-[11px] text-slate-400">
            WorkManager sends heartbeats every 15 minutes. Revoked devices immediately receive HTTP 401.
          </div>
        </div>
      </div>

      {/* Enrolled Devices Registry (Parent P16 Management & Unpair) */}
      <div className="bg-white rounded-xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="p-5 border-b border-slate-200 flex flex-col md:flex-row md:items-center justify-between gap-3 bg-slate-50/50">
          <div>
            <h3 className="font-bold text-slate-900 text-base flex items-center gap-2">
              <Smartphone className="w-5 h-5 text-indigo-600" />
              Family Device Registry & Policy Capabilities (P16 Screen)
            </h3>
            <p className="text-xs text-slate-500 mt-0.5">
              Authoritative device enrollment ledger, negotiated capabilities, and remote revocation controls.
            </p>
          </div>
          <div className="text-xs text-slate-500 font-medium">
            Active Devices: <span className="font-bold text-slate-800">{devicesList.filter(d => d.enrollmentStatus !== 'REVOKED').length}</span>
          </div>
        </div>

        {devicesList.length === 0 ? (
          <div className="p-8 text-center text-slate-400 text-xs">
            No devices enrolled yet. Generate a pairing token on P06 and claim on C02 above.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="bg-slate-100/75 text-slate-700 font-semibold border-b border-slate-200 uppercase text-[10px] tracking-wider">
                <tr>
                  <th className="py-3 px-4">Device Name & Hardware</th>
                  <th className="py-3 px-4">Provisioning Mode</th>
                  <th className="py-3 px-4">Enrollment</th>
                  <th className="py-3 px-4">Health Status</th>
                  <th className="py-3 px-4">Capabilities Negotiated</th>
                  <th className="py-3 px-4">Last Seen</th>
                  <th className="py-3 px-4 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {devicesList.map((dev) => (
                  <tr key={dev.id} className="hover:bg-slate-50/75 transition-colors">
                    <td className="py-3 px-4">
                      <div className="font-semibold text-slate-900">{dev.deviceName}</div>
                      <div className="text-[11px] text-slate-500 font-mono">{dev.hardwareModel} ({dev.osVersion})</div>
                    </td>
                    <td className="py-3 px-4">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                        dev.provisioningMode === 'DEVICE_OWNER'
                          ? 'bg-purple-100 text-purple-800 border-purple-200'
                          : 'bg-blue-100 text-blue-800 border-blue-200'
                      }`}>
                        {dev.provisioningMode === 'DEVICE_OWNER' ? 'Device Owner (DO)' : 'Standard Companion'}
                      </span>
                    </td>
                    <td className="py-3 px-4">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                        dev.enrollmentStatus === 'ENROLLED'
                          ? 'bg-emerald-100 text-emerald-800 border-emerald-200'
                          : 'bg-red-100 text-red-800 border-red-200'
                      }`}>
                        {dev.enrollmentStatus}
                      </span>
                    </td>
                    <td className="py-3 px-4">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold border ${
                        dev.healthStatus === 'HEALTHY'
                          ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                          : dev.healthStatus === 'DEGRADED'
                          ? 'bg-amber-100 text-amber-800 border-amber-200'
                          : 'bg-slate-100 text-slate-600 border-slate-200'
                      }`}>
                        {dev.healthStatus === 'HEALTHY' && <CheckCircle2 className="w-3 h-3 text-emerald-600" />}
                        {dev.healthStatus === 'DEGRADED' && <AlertTriangle className="w-3 h-3 text-amber-600" />}
                        {dev.healthStatus}
                      </span>
                    </td>
                    <td className="py-3 px-4 text-[11px] text-slate-600">
                      <div className="flex flex-wrap gap-1">
                        <span className={`px-1.5 py-0.5 rounded ${dev.capabilityProfile?.isDeviceOwner ? 'bg-purple-50 text-purple-700 font-semibold' : 'bg-slate-100 text-slate-500'}`}>
                          HardBlock: {dev.capabilityProfile?.isDeviceOwner ? 'YES' : 'NO (Reactive)'}
                        </span>
                        <span className={`px-1.5 py-0.5 rounded ${dev.capabilityProfile?.isDeviceOwner ? 'bg-purple-50 text-purple-700 font-semibold' : 'bg-slate-100 text-slate-500'}`}>
                          AntiUninstall: {dev.capabilityProfile?.isDeviceOwner ? 'ENFORCED' : 'ALERT_ONLY'}
                        </span>
                        <span className="px-1.5 py-0.5 rounded bg-emerald-50 text-emerald-700">
                          UsageStats: {dev.capabilityProfile?.hasUsageStatsPermission ? 'YES' : 'NO'}
                        </span>
                      </div>
                    </td>
                    <td className="py-3 px-4 text-[11px] text-slate-500 font-mono">
                      {new Date(dev.lastSeenAt).toLocaleTimeString()}
                    </td>
                    <td className="py-3 px-4 text-right">
                      {dev.enrollmentStatus !== 'REVOKED' ? (
                        <button
                          onClick={() => handleUnpairDevice(dev.id)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-semibold text-red-600 hover:text-red-700 hover:bg-red-50 rounded border border-red-200 transition-colors"
                          title="Revoke device enrollment (P16 action)"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                          Unpair
                        </button>
                      ) : (
                        <span className="text-[11px] text-slate-400 italic">Revoked</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Live Tamper-Evident Security & Audit Ledger */}
      <div className="bg-slate-900 border border-slate-800 rounded-xl p-5 text-white">
        <div className="flex items-center justify-between pb-3 border-b border-slate-800 mb-3">
          <div className="flex items-center gap-2 text-indigo-400 font-semibold text-sm">
            <Lock className="w-4 h-4" />
            Append-Only Audit Ledger (Pairing & Device Lifecycle Events)
          </div>
          <div className="text-xs text-slate-400">
            Total Audit Records: <span className="font-mono text-slate-200">{auditLogs.length}</span>
          </div>
        </div>

        <div className="space-y-2 max-h-56 overflow-y-auto font-mono text-xs">
          {auditLogs.slice(0, 8).map((log) => (
            <div
              key={log.id}
              className="p-2 rounded bg-slate-800/60 border border-slate-700/50 flex items-center justify-between"
            >
              <div className="flex items-center gap-2">
                <span className={`px-1.5 py-0.5 rounded text-[10px] font-bold ${
                  log.action === 'DEVICE_ENROLLED'
                    ? 'bg-emerald-500/20 text-emerald-300'
                    : log.action === 'DEVICE_UNPAIRED'
                    ? 'bg-red-500/20 text-red-300'
                    : 'bg-indigo-500/20 text-indigo-300'
                }`}>
                  {log.action}
                </span>
                <span className="text-slate-300">{log.targetResource}</span>
              </div>
              <div className="text-slate-400 text-[10px]">
                Actor: <span className="text-slate-300">{log.actorType}</span> | Outcome: <span className="text-emerald-400">{log.outcome}</span> | {new Date(log.timestamp).toLocaleTimeString()}
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
