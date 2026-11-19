import React from 'react';
import { AlertTriangle, RotateCcw } from 'lucide-react';
import { FIREBASE_DATABASE_ID, FIREBASE_PROJECT_ID } from '../firebase';

interface ErrorBoundaryState {
  hasError: boolean;
  errorMessage: string;
  isQuotaError: boolean;
}

export class ErrorBoundary extends React.Component<
  { children: React.ReactNode },
  ErrorBoundaryState
> {
  constructor(props: { children: React.ReactNode }) {
    super(props);
    this.state = {
      hasError: false,
      errorMessage: '',
      isQuotaError: false,
    };
  }

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    const raw = error?.message || 'An unexpected error occurred.';
    let readable = raw;
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed.error === 'string') {
        readable = `${parsed.operationType?.toUpperCase() || 'FIRESTORE'} (${parsed.path || 'unknown'}): ${parsed.error}`;
      }
    } catch {
      // Plain error message
    }
    return {
      hasError: true,
      errorMessage: readable,
      isQuotaError: readable.toLowerCase().includes('quota exceeded'),
    };
  }

  componentDidCatch(error: Error) {
    console.error('FamilyGuard UI ErrorBoundary caught:', error);
  }

  handleReset = () => {
    this.setState({ hasError: false, errorMessage: '', isQuotaError: false });
  };

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }

    const upgradeUrl = `https://console.firebase.google.com/project/${FIREBASE_PROJECT_ID}/firestore/databases/${FIREBASE_DATABASE_ID}/data?openUpgradeDialog=true`;

    return (
      <div className="rounded-xl bg-slate-900 border border-red-500/40 p-6 max-w-2xl mx-auto my-8 space-y-4">
        <div className="flex items-start gap-3">
          <div className="p-2.5 rounded-lg bg-red-500/15 text-red-400 shrink-0">
            <AlertTriangle className="w-5 h-5" />
          </div>
          <div className="space-y-1 min-w-0">
            <h3 className="text-base font-bold text-white">
              {this.state.isQuotaError
                ? 'Firestore Daily Free-Tier Quota Reached'
                : 'Cloud Sync Operation Interrupted'}
            </h3>
            <p className="text-xs text-slate-300 leading-relaxed break-words">
              {this.state.isQuotaError
                ? 'Your Firestore free-tier daily quota has been reached. Quota resets tomorrow, or you can upgrade your Firebase project plan directly.'
                : this.state.errorMessage}
            </p>
            {this.state.isQuotaError && (
              <p className="text-xs text-indigo-300 pt-1">
                Upgrade console: <span className="font-mono break-all">{upgradeUrl}</span>
              </p>
            )}
          </div>
        </div>

        <button
          type="button"
          onClick={this.handleReset}
          className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors cursor-pointer"
        >
          <RotateCcw className="w-3.5 h-3.5" />
          <span>Retry Console</span>
        </button>
      </div>
    );
  }
}
