import React, { useState } from 'react';
import {
  Palette,
  CheckCircle2,
  AlertTriangle,
  Info,
  Clock,
  Layers,
  Sparkles,
  Maximize2
} from 'lucide-react';

export function DesignSystemGallery() {
  const [testUsedMinutes, setTestUsedMinutes] = useState(135);
  const testLimitMinutes = 180;

  return (
    <div className="space-y-6">
      {/* Design Tokens & Theme Philosophy */}
      <div className="p-6 bg-slate-900 rounded-2xl border border-slate-800 space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Palette className="w-5 h-5 text-indigo-400" />
            <h3 className="text-base font-bold text-white">FamilyGuard Design System Tokens (Modern Premium)</h3>
          </div>
          <span className="text-xs px-2.5 py-1 rounded bg-indigo-500/20 text-indigo-300 font-mono">
            Material 3 Baseline
          </span>
        </div>
        <p className="text-xs text-slate-300 leading-relaxed">
          The visual direction uses a focused navy and accent blue palette with strict surface semantics.
          Confirmed healthy states use success surfaces (`#E8F5EF`), degraded or attention-required states use warning surfaces (`#FFF0D8`),
          and all interactive touch targets meet or exceed Android's 48dp accessibility standard.
        </p>

        {/* Color Palette Grid */}
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3 pt-2 text-xs">
          <div className="p-3 rounded-xl bg-[#173B70] text-white border border-indigo-400/30">
            <span className="font-bold block">Primary Navy</span>
            <span className="font-mono text-[10px] opacity-80">#173B70</span>
            <span className="text-[10px] text-blue-200 block mt-1">Brand & Headings</span>
          </div>

          <div className="p-3 rounded-xl bg-[#2878D0] text-white border border-blue-400/30">
            <span className="font-bold block">Accent Blue</span>
            <span className="font-mono text-[10px] opacity-80">#2878D0</span>
            <span className="text-[10px] text-blue-100 block mt-1">Primary CTAs</span>
          </div>

          <div className="p-3 rounded-xl bg-[#E8F5EF] text-[#0D6832] border border-emerald-300">
            <span className="font-bold block">Success Surface</span>
            <span className="font-mono text-[10px] opacity-80">#E8F5EF</span>
            <span className="text-[10px] text-emerald-800 block mt-1">Confirmed Healthy</span>
          </div>

          <div className="p-3 rounded-xl bg-[#FFF0D8] text-[#8C4A00] border border-amber-300">
            <span className="font-bold block">Warning Surface</span>
            <span className="font-mono text-[10px] opacity-80">#FFF0D8</span>
            <span className="text-[10px] text-amber-800 block mt-1">Attention Required</span>
          </div>

          <div className="p-3 rounded-xl bg-[#FDE8E8] text-[#9B1C1C] border border-rose-300">
            <span className="font-bold block">Error Surface</span>
            <span className="font-mono text-[10px] opacity-80">#FDE8E8</span>
            <span className="text-[10px] text-rose-800 block mt-1">Failures & Revoked</span>
          </div>

          <div className="p-3 rounded-xl bg-[#F2F6FC] text-[#172B4D] border border-slate-300">
            <span className="font-bold block">Neutral Canvas</span>
            <span className="font-mono text-[10px] opacity-80">#F2F6FC</span>
            <span className="text-[10px] text-slate-500 block mt-1">Cards & Panels</span>
          </div>
        </div>
      </div>

      {/* Reusable Component Gallery */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Status Chips Section */}
        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
          <h4 className="text-sm font-bold text-white flex items-center gap-2">
            <Layers className="w-4 h-4 text-indigo-400" />
            <span>Enforcement Status Chips (7 Mutually Exclusive States)</span>
          </h4>
          <p className="text-xs text-slate-400">
            A configured policy is never labeled as enforced. Status chips distinguish the exact lifecycle state:
          </p>

          <div className="flex flex-wrap gap-2 pt-2">
            {[
              { label: 'Configured', bg: 'bg-[#F2F4F7]', text: 'text-[#344054]', border: 'border-slate-300' },
              { label: 'Pending Sync', bg: 'bg-[#FEF0C7]', text: 'text-[#93370D]', border: 'border-amber-300' },
              { label: 'Acknowledged', bg: 'bg-[#EFF8FF]', text: 'text-[#175CD3]', border: 'border-blue-300' },
              { label: 'Enforced', bg: 'bg-[#ECFDF3]', text: 'text-[#027A48]', border: 'border-emerald-300' },
              { label: 'Degraded', bg: 'bg-[#FFF0D8]', text: 'text-[#8C4A00]', border: 'border-amber-400' },
              { label: 'Unsupported', bg: 'bg-[#F8F9FA]', text: 'text-[#6C757D]', border: 'border-slate-300' },
              { label: 'Unknown', bg: 'bg-slate-800', text: 'text-slate-400', border: 'border-slate-700' },
            ].map((chip, idx) => (
              <span
                key={idx}
                className={`px-3 py-1 rounded-md text-xs font-semibold border ${chip.bg} ${chip.text} ${chip.border}`}
              >
                {chip.label}
              </span>
            ))}
          </div>
        </div>

        {/* Usage Progress Bar (Numeric values mandatory) */}
        <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
          <h4 className="text-sm font-bold text-white flex items-center gap-2">
            <Clock className="w-4 h-4 text-indigo-400" />
            <span>Usage Progress Component (Never Color Alone)</span>
          </h4>
          <p className="text-xs text-slate-400">
            Per accessibility rules, numeric values and limit denominators are always explicitly rendered:
          </p>

          <div className="p-4 bg-slate-950 rounded-xl border border-slate-800 space-y-2">
            <div className="flex justify-between text-xs font-semibold">
              <span className="text-white">{Math.floor(testUsedMinutes / 60)}h {testUsedMinutes % 60}m used</span>
              <span className="text-slate-400">Cap: 3h 00m</span>
            </div>
            <div className="w-full bg-slate-800 rounded-full h-3 overflow-hidden">
              <div
                className="bg-[#2878D0] h-full rounded-full transition-all"
                style={{ width: `${(testUsedMinutes / testLimitMinutes) * 100}%` }}
              />
            </div>
            <div className="flex justify-between items-center pt-2">
              <span className="text-[11px] text-emerald-400 font-semibold">
                {testLimitMinutes - testUsedMinutes}m remaining today
              </span>
              <div className="flex gap-1.5">
                <button
                  onClick={() => setTestUsedMinutes(Math.max(0, testUsedMinutes - 30))}
                  className="px-2 py-0.5 rounded bg-slate-800 text-[10px] font-semibold text-slate-300 hover:bg-slate-700"
                >
                  -30m
                </button>
                <button
                  onClick={() => setTestUsedMinutes(Math.min(testLimitMinutes, testUsedMinutes + 30))}
                  className="px-2 py-0.5 rounded bg-slate-800 text-[10px] font-semibold text-slate-300 hover:bg-slate-700"
                >
                  +30m
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* Touch Target & Accessibility Verification */}
      <div className="p-5 bg-slate-900 rounded-2xl border border-slate-800 space-y-3">
        <h4 className="text-sm font-bold text-white flex items-center gap-2">
          <Maximize2 className="w-4 h-4 text-emerald-400" />
          <span>Accessibility Compliance: 48dp Minimum Touch Target Baseline</span>
        </h4>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
          <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 flex items-center justify-between">
            <span className="text-slate-300">Standard Action Button:</span>
            <button className="h-12 px-4 bg-[#2878D0] text-white font-semibold rounded-xl text-xs">
              48dp Button
            </button>
          </div>
          <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 flex items-center justify-between">
            <span className="text-slate-300">Card Item Tap Target:</span>
            <div className="h-12 px-3 bg-slate-800 rounded-xl flex items-center text-slate-200 font-medium">
              48dp Row Target
            </div>
          </div>
          <div className="p-3 bg-slate-950 rounded-xl border border-slate-800 flex items-center justify-between">
            <span className="text-slate-300">Icon Button Dimension:</span>
            <button className="w-12 h-12 rounded-xl bg-slate-800 flex items-center justify-center text-white">
              <Sparkles className="w-5 h-5 text-indigo-400" />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
