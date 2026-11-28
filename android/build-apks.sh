#!/usr/bin/env bash
# Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
# FamilyGuard™ v3.1 — Unified Single-APK Release Build Wrapper.
# Delegates to scripts/certify-android-release.sh to enforce unit tests,
# FG30-FR-001 zero-mocks guard, zipalign, apksigner signing-continuity verification,
# and VERIFIED apk-manifest.json generation.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

exec "$ROOT_DIR/scripts/certify-android-release.sh" "$@"
