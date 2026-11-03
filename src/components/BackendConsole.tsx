import React, { useState } from 'react';
import {
  Server,
  Key,
  ShieldAlert,
  Database,
  Terminal,
  Play,
  RotateCcw,
  CheckCircle2,
  AlertTriangle,
  Lock,
  Layers,
  FileCode
} from 'lucide-react';
import { ApiEngine, db } from '../backend/apiEngine';

export function BackendConsole() {
  const [activeSubTab, setActiveSubTab] = useState<'console' | 'database' | 'audit' | 'openapi'>('console');
  const [regEmail, setRegEmail] = useState('rajesh.sharma@example.com');
  const [regPassword, setRegPassword] = useState('SecurePass123!');
  const [regName, setRegName] = useState('Rajesh Sharma');
  const [regConsent, setRegConsent] = useState(true);

  const [activeJwt, setActiveJwt] = useState<string | null>(null);
  const [activeFamilyId, setActiveFamilyId] = useState<string | null>(null);
  const [apiResponse, setApiResponse] = useState<any>(null);
  const [childName, setChildName] = useState('Aarav');
  const [childAgeBand, setChildAgeBand] = useState('9_TO_12');

  const [simulatedVictimFamilyId, setSimulatedVictimFamilyId] = useState<string>('e1a7b489-0000-0000-0000-000000000002');

  const handleRegister = () => {
    const res = ApiEngine.register({
      email: regEmail,
      password: regPassword,
      fullName: regName,
      acceptTermsAndPrivacy: regConsent
    });
    setApiResponse(res);
    if (res.status === 201) {
      setActiveJwt(res.body.accessToken);
      setActiveFamilyId(res.body.parent.familyId);
    }
  };

  const handleAddChild = () => {
    if (!activeFamilyId || !activeJwt) return;
    const res = ApiEngine.addChild(
      activeFamilyId,
      { displayName: childName, ageBand: childAgeBand },
      `Bearer ${activeJwt}`
    );
    setApiResponse(res);
  };

  const handleSimulateCrossTenantAttack = () => {
    if (!activeJwt) return;
    // Attempt to access an unauthorized foreign family workspace using Rajesh's token
    const res = ApiEngine.getFamily(simulatedVictimFamilyId, `Bearer ${activeJwt}`);
    setApiResponse(res);
  };

  return (
    <div className="space-y-6">
      {/* Backend Foundation Header */}
      <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Server className="w-5 h-5 text-cyan-400" />
            <h3 className="text-base font-bold text-white">Milestone 2: Backend Foundation & API Engine</h3>
          </div>
          <span className="text-xs px-2.5 py-1 rounded bg-cyan-500/20 text-cyan-300 font-mono">
            Spring Boot 3.3 + PostgreSQL 16 + JWT
          </span>
        </div>
        <p className="text-xs text-slate-300 leading-relaxed">
          The backend control plane provides authoritative family tenant management, JWT-based authentication with 15-minute
          token lifespans, Flyway schema migrations, and strict tenant isolation (BOLA protection) enforcing RFC 7807 error envelopes.
        </p>

        {/* Sub-Navigation */}
        <div className="flex items-center gap-2 pt-2 border-t border-slate-800">
          {[
            { id: 'console', label: 'Interactive API Console' },
            { id: 'database', label: 'PostgreSQL Relational Tables' },
            { id: 'audit', label: 'Immutable Audit Trail' },
            { id: 'openapi', label: 'OpenAPI 3.1 Spec' },
          ].map((tab) => (
            <button
              key={tab.id}
              onClick={() => setActiveSubTab(tab.id as any)}
              className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-all ${
                activeSubTab === tab.id
                  ? 'bg-cyan-600 text-white'
                  : 'bg-slate-800 text-slate-400 hover:text-slate-200'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* SUBTAB: INTERACTIVE CONSOLE */}
      {activeSubTab === 'console' && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          {/* Action Triggers */}
          <div className="space-y-4">
            {/* Step 1: Register Guardian Account */}
            <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <span className="text-xs font-bold text-white uppercase tracking-wider flex items-center gap-2">
                <Key className="w-4 h-4 text-cyan-400" /> 1. POST /v1/auth/register (Guardian Registration)
              </span>

              <div className="space-y-2 text-xs">
                <div>
                  <label className="text-slate-400 block mb-1">Full Name</label>
                  <input
                    type="text"
                    value={regName}
                    onChange={(e) => setRegName(e.target.value)}
                    className="w-full p-2 bg-slate-950 border border-slate-800 rounded-lg text-slate-200"
                  />
                </div>
                <div>
                  <label className="text-slate-400 block mb-1">Email</label>
                  <input
                    type="email"
                    value={regEmail}
                    onChange={(e) => setRegEmail(e.target.value)}
                    className="w-full p-2 bg-slate-950 border border-slate-800 rounded-lg text-slate-200"
                  />
                </div>
                <div>
                  <label className="text-slate-400 block mb-1">Password</label>
                  <input
                    type="password"
                    value={regPassword}
                    onChange={(e) => setRegPassword(e.target.value)}
                    className="w-full p-2 bg-slate-950 border border-slate-800 rounded-lg text-slate-200"
                  />
                </div>
                <div className="flex items-center gap-2 pt-1">
                  <input
                    type="checkbox"
                    id="consentCheck"
                    checked={regConsent}
                    onChange={(e) => setRegConsent(e.target.checked)}
                    className="rounded bg-slate-950 border-slate-800 text-cyan-600 focus:ring-0"
                  />
                  <label htmlFor="consentCheck" className="text-slate-300 text-[11px]">
                    Accept DPDP Act Consent & Terms (Mandatory)
                  </label>
                </div>
              </div>

              <button
                onClick={handleRegister}
                className="w-full py-2 bg-cyan-600 hover:bg-cyan-500 text-white rounded-xl text-xs font-semibold shadow-md transition-all"
              >
                Execute POST /v1/auth/register
              </button>
            </div>

            {/* Step 2: Add Child Profile */}
            <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
              <span className="text-xs font-bold text-white uppercase tracking-wider flex items-center gap-2">
                <Layers className="w-4 h-4 text-emerald-400" /> 2. POST /v1/families/{'{id}'}/children (Add Child)
              </span>

              <div className="grid grid-cols-2 gap-3 text-xs">
                <div>
                  <label className="text-slate-400 block mb-1">Child Name</label>
                  <input
                    type="text"
                    value={childName}
                    onChange={(e) => setChildName(e.target.value)}
                    className="w-full p-2 bg-slate-950 border border-slate-800 rounded-lg text-slate-200"
                  />
                </div>
                <div>
                  <label className="text-slate-400 block mb-1">Age Band (Privacy Preserving)</label>
                  <select
                    value={childAgeBand}
                    onChange={(e) => setChildAgeBand(e.target.value)}
                    className="w-full p-2 bg-slate-950 border border-slate-800 rounded-lg text-slate-200"
                  >
                    <option value="UNDER_9">Under 9</option>
                    <option value="9_TO_12">9 to 12 Years</option>
                    <option value="13_TO_15">13 to 15 Years</option>
                    <option value="16_PLUS">16+ Years</option>
                  </select>
                </div>
              </div>

              <button
                onClick={handleAddChild}
                disabled={!activeJwt}
                className="w-full py-2 bg-emerald-600 hover:bg-emerald-500 text-white rounded-xl text-xs font-semibold shadow-md transition-all disabled:opacity-50"
              >
                Execute POST /v1/families/{'{id}'}/children
              </button>
            </div>

            {/* Step 3: Security Attack Simulation (BOLA / Cross-Tenant Access) */}
            <div className="p-5 bg-slate-900 rounded-2xl border border-rose-900/40 space-y-3">
              <span className="text-xs font-bold text-rose-400 uppercase tracking-wider flex items-center gap-2">
                <ShieldAlert className="w-4 h-4 text-rose-400" /> 3. Test Security Boundary (Cross-Tenant BOLA Attack)
              </span>
              <p className="text-xs text-slate-300">
                Simulates an attacker using Guardian A's JWT token to request Guardian B's family workspace:
              </p>

              <button
                onClick={handleSimulateCrossTenantAttack}
                disabled={!activeJwt}
                className="w-full py-2 bg-rose-700 hover:bg-rose-600 text-white rounded-xl text-xs font-semibold shadow-md transition-all disabled:opacity-50 flex items-center justify-center gap-2"
              >
                <Lock className="w-3.5 h-3.5" /> Simulate Cross-Tenant BOLA Attack
              </button>
            </div>
          </div>

          {/* Live HTTP Response Viewer */}
          <div className="space-y-4">
            <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3 h-full flex flex-col">
              <div className="flex items-center justify-between">
                <span className="text-xs font-bold text-white uppercase tracking-wider flex items-center gap-2">
                  <Terminal className="w-4 h-4 text-cyan-400" /> Live Response Output
                </span>
                {apiResponse && (
                  <span
                    className={`font-mono text-xs font-bold px-2 py-0.5 rounded ${
                      apiResponse.status >= 200 && apiResponse.status < 300
                        ? 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/30'
                        : 'bg-rose-500/20 text-rose-300 border border-rose-500/30'
                    }`}
                  >
                    HTTP {apiResponse.status}
                  </span>
                )}
              </div>

              <div className="flex-1 bg-slate-950 p-4 rounded-xl border border-slate-800 font-mono text-xs overflow-auto max-h-[500px]">
                {apiResponse ? (
                  <pre
                    className={
                      apiResponse.status >= 400 ? 'text-rose-300' : 'text-emerald-300'
                    }
                  >
                    {JSON.stringify(apiResponse.body, null, 2)}
                  </pre>
                ) : (
                  <span className="text-slate-600 italic">
                    Execute an API request on the left to inspect real headers, JWT tokens, and RFC 7807 error envelopes.
                  </span>
                )}
              </div>

              {activeJwt && (
                <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 space-y-1 text-xs">
                  <span className="text-slate-500 text-[10px] uppercase font-bold block">Active Bearer JWT:</span>
                  <p className="font-mono text-[10px] text-cyan-300 truncate">{activeJwt}</p>
                  <span className="text-[10px] text-emerald-400">Lifespan: 15 Minutes (Monitored)</span>
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {/* SUBTAB: DATABASE */}
      {activeSubTab === 'database' && (
        <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
          <div className="flex items-center justify-between">
            <h4 className="text-sm font-bold text-white">PostgreSQL 16 Flyway Migrations Status</h4>
            <span className="text-xs px-2 py-0.5 rounded bg-emerald-500/20 text-emerald-300 font-mono">
              Migration: V1__init_schema.sql Applied
            </span>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-xs">
            {[
              { table: 'families', rows: db.families.size, desc: 'Family workspace boundary' },
              { table: 'parent_accounts', rows: db.parents.size, desc: 'Guardian credentials with bcrypt' },
              { table: 'child_profiles', rows: Array.from(db.children.values()).flat().length, desc: 'Privacy-aware profiles' },
              { table: 'devices', rows: 0, desc: 'Enrolled child hardware records' },
              { table: 'pairing_sessions', rows: 0, desc: '15-min ephemeral tokens' },
              { table: 'audit_records', rows: db.auditRecords.length, desc: 'Append-only audit ledger' },
            ].map((tbl, i) => (
              <div key={i} className="p-4 bg-slate-950 rounded-xl border border-slate-800 space-y-1">
                <div className="flex justify-between font-mono font-bold text-cyan-300">
                  <span>{tbl.table}</span>
                  <span className="text-slate-400">{tbl.rows} rows</span>
                </div>
                <p className="text-[11px] text-slate-400">{tbl.desc}</p>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* SUBTAB: AUDIT */}
      {activeSubTab === 'audit' && (
        <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
          <div className="flex items-center justify-between">
            <h4 className="text-sm font-bold text-white">Immutable Append-Only Audit Trail</h4>
            <span className="text-xs text-slate-400">{db.auditRecords.length} Events Logged</span>
          </div>

          <div className="space-y-2 text-xs font-mono">
            {db.auditRecords.length === 0 ? (
              <p className="text-slate-500 italic">No audit records generated yet. Perform a registration or cross-tenant attack.</p>
            ) : (
              db.auditRecords.map((aud) => (
                <div
                  key={aud.id}
                  className="p-3 bg-slate-950 rounded-xl border border-slate-800 flex items-center justify-between gap-4"
                >
                  <div className="space-y-0.5">
                    <div className="flex items-center gap-2">
                      <span className="font-bold text-white">{aud.action}</span>
                      <span
                        className={`text-[9px] font-bold px-1.5 py-0.2 rounded ${
                          aud.outcome === 'SUCCESS' ? 'bg-emerald-500/20 text-emerald-300' : 'bg-rose-500/20 text-rose-300'
                        }`}
                      >
                        {aud.outcome}
                      </span>
                    </div>
                    <div className="text-[10px] text-slate-400">Target: {aud.targetResource}</div>
                  </div>
                  <span className="text-[10px] text-slate-500">{new Date(aud.timestamp).toLocaleTimeString()}</span>
                </div>
              ))
            )}
          </div>
        </div>
      )}

      {/* SUBTAB: OPENAPI */}
      {activeSubTab === 'openapi' && (
        <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
          <div className="flex items-center justify-between">
            <h4 className="text-sm font-bold text-white flex items-center gap-2">
              <FileCode className="w-4 h-4 text-cyan-400" /> OpenAPI 3.1 YAML Specification
            </h4>
            <span className="text-xs font-mono text-slate-400">File: /specs/openapi.yaml</span>
          </div>
          <pre className="p-4 bg-slate-950 rounded-xl border border-slate-800 font-mono text-xs text-cyan-300 overflow-auto max-h-[500px]">
{`openapi: 3.1.0
info:
  title: FamilyGuard Platform REST API
  version: 1.0.0
paths:
  /auth/register:
    post:
      summary: Register guardian account
  /auth/login:
    post:
      summary: Authenticate guardian credentials
  /families:
    post:
      summary: Create new family workspace
  /families/{familyId}:
    get:
      summary: Get family workspace details
  /families/{familyId}/children:
    post:
      summary: Add child profile to family`}
          </pre>
        </div>
      )}
    </div>
  );
}
