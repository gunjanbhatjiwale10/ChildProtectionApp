#!/usr/bin/env bash
# Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
# FamilyGuard™ v3.1 — Signing Certificate SHA-256 Inspector & GitHub Secret Helper.
#
# Inspects an existing APK file, a USB-connected Android phone (via adb), a Java
# keystore (.jks/.keystore), or a raw SHA-256 hex digest and compares it against:
#   • Documented v3.0 Continuity Certificate (52a4917c...)
#   • Quarantined Pre-Correction Manifest Hash (d345062c...)
#
# Usage:
#   ./scripts/inspect-signing-cert.sh --apk /path/to/familyguard-v3.0.apk
#   ./scripts/inspect-signing-cert.sh --adb [device-serial]
#   ./scripts/inspect-signing-cert.sh --keystore /path/to/familyguard-release.jks [--alias familyguard_release]
#   ./scripts/inspect-signing-cert.sh --sha256 <64-hex-or-colon-separated>

set -euo pipefail

EXPECTED_V30_SHA256="52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7"
QUARANTINED_STALE_SHA256="d345062caa82ae643df53961f26f5e24b2121135fe9c8ca84177e1753afdac30"
PACKAGE_NAME="com.familyguard.app"

usage() {
  cat <<'EOF'
FamilyGuard™ v3.1 — Signing Certificate SHA-256 Inspector

Usage:
  ./scripts/inspect-signing-cert.sh --apk <path/to/app.apk>
  ./scripts/inspect-signing-cert.sh --adb [device-serial]
  ./scripts/inspect-signing-cert.sh --keystore <path/to/release.jks> [--alias <key-alias>]
  ./scripts/inspect-signing-cert.sh --sha256 <sha256-hex-or-colon-separated>
  ./scripts/inspect-signing-cert.sh --help

Compares the extracted SHA-256 certificate digest against:
  Expected v3.0 Continuity Cert: 52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7
  Quarantined Stale Manifest:    d345062caa82ae643df53961f26f5e24b2121135fe9c8ca84177e1753afdac30
EOF
}

normalize_sha256() {
  echo "$1" | tr '[:upper:]' '[:lower:]' | tr -d ':[:space:]'
}

resolve_apksigner() {
  local bin
  bin="$(command -v apksigner || true)"
  if [ -n "$bin" ]; then
    echo "$bin"
    return 0
  fi
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ -n "$sdk" ] && [ -d "$sdk/build-tools" ]; then
    local latest
    latest="$(ls -1 "$sdk/build-tools" | sort -V | tail -n 1 || true)"
    if [ -n "$latest" ] && [ -x "$sdk/build-tools/$latest/apksigner" ]; then
      echo "$sdk/build-tools/$latest/apksigner"
      return 0
    fi
  fi
  echo ""
}

extract_sha256_from_apk() {
  local apk_path="$1"
  local apksigner_bin
  apksigner_bin="$(resolve_apksigner)"

  if [ -n "$apksigner_bin" ]; then
    "$apksigner_bin" verify --print-certs "$apk_path" \
      | awk '/certificate SHA-256 digest:/{print tolower($NF); exit}'
    return 0
  fi

  if command -v keytool >/dev/null 2>&1; then
    keytool -printcert -jarfile "$apk_path" 2>/dev/null \
      | awk '/SHA256:/{print $2; exit}'
    return 0
  fi

  echo "ERROR: Neither 'apksigner' nor 'keytool' is installed on PATH." >&2
  echo "Install JDK 17+ or Android SDK build-tools, then re-run." >&2
  exit 2
}

evaluate_verdict() {
  local raw_sha="$1"
  local source_label="$2"
  local keystore_hint="${3:-}"
  local norm
  norm="$(normalize_sha256 "$raw_sha")"

  if ! echo "$norm" | grep -qE '^[0-9a-f]{64}$'; then
    echo "ERROR: Extracted value is not a valid 64-character SHA-256 hex digest: '$raw_sha'" >&2
    exit 3
  fi

  echo "========================================================================"
  echo "FamilyGuard™ v3.1 — Signing Certificate Inspection Result"
  echo "Source:                        $source_label"
  echo "Extracted Cert SHA-256:        $norm"
  echo "Expected v3.0 Continuity Cert: $EXPECTED_V30_SHA256"
  echo "Quarantined Stale Hash:        $QUARANTINED_STALE_SHA256"
  echo "------------------------------------------------------------------------"

  if [ "$norm" = "$EXPECTED_V30_SHA256" ]; then
    echo "VERDICT: [MATCH] Exact v3.0 Continuity Signing Certificate!"
    echo "Status:  Safe for seamless in-place v3.0 -> v3.1 upgrades without uninstall."
    echo ""
    echo "Next Step — Encode your .jks keystore locally (NEVER commit to git):"
    if [ -n "$keystore_hint" ]; then
      echo "  Linux: base64 -w 0 \"$keystore_hint\""
      echo "  macOS: base64 -i \"$keystore_hint\" | tr -d '\\n'"
    else
      echo "  Linux: base64 -w 0 /path/to/familyguard-release.jks"
      echo "  macOS: base64 -i /path/to/familyguard-release.jks | tr -d '\\n'"
    fi
    echo ""
    echo "Add these 4 encrypted secrets in GitHub -> Settings -> Secrets -> Actions:"
    echo "  1. FAMILYGUARD_KEYSTORE_BASE64"
    echo "  2. FAMILYGUARD_KEYSTORE_PASSWORD"
    echo "  3. FAMILYGUARD_KEY_ALIAS"
    echo "  4. FAMILYGUARD_KEY_PASSWORD"
    echo ""
    echo "Then run the signed release workflow:"
    echo "  gh workflow run android-gate-b-certification.yml -f build_mode=release_signed"
    echo "========================================================================"
    exit 0
  elif [ "$norm" = "$QUARANTINED_STALE_SHA256" ]; then
    echo "VERDICT: [WARNING] Matches QUARANTINED Pre-Correction Manifest Hash (d345062c...)."
    echo "Status:  This stale manifest digest is NOT a valid signing substitute."
    echo "Action:  Inspect the certificate actually installed on your existing v3.0 phone"
    echo "         using: ./scripts/inspect-signing-cert.sh --adb"
    echo "         Do NOT run release_signed until the original v3.0 key is positively matched."
    echo "========================================================================"
    exit 10
  else
    echo "VERDICT: [UNMATCHED] Different certificate fingerprint detected."
    echo "Status:  Installing an APK signed with this key over existing v3.0 phones will FAIL"
    echo "         with INSTALL_FAILED_UPDATE_INCOMPATIBLE unless v3.0 is uninstalled first."
    echo "Options:"
    echo "  1. Locate your original v3.0 keystore matching $EXPECTED_V30_SHA256, OR"
    echo "  2. Run strict Mode A debug verification today (zero secrets, CI artifact only):"
    echo "     gh workflow run android-gate-b-certification.yml -f build_mode=verify_only"
    echo "  3. If the original v3.0 key is permanently lost, STOP and record an explicit"
    echo "     release-owner key-rotation decision (existing v3.0 users cannot upgrade in place)."
    echo "========================================================================"
    exit 11
  fi
}

if [ $# -lt 1 ]; then
  usage
  exit 1
fi

MODE=""
TARGET_PATH=""
KEY_ALIAS=""
ADB_SERIAL=""
RAW_SHA=""

while [ $# -gt 0 ]; do
  case "$1" in
    --help|-h)
      usage
      exit 0
      ;;
    --apk)
      MODE="apk"
      TARGET_PATH="${2:-}"
      shift 2
      ;;
    --adb)
      MODE="adb"
      if [ $# -ge 2 ] && [[ "$2" != --* ]]; then
        ADB_SERIAL="$2"
        shift 2
      else
        shift 1
      fi
      ;;
    --keystore)
      MODE="keystore"
      TARGET_PATH="${2:-}"
      shift 2
      ;;
    --alias)
      KEY_ALIAS="${2:-}"
      shift 2
      ;;
    --sha256)
      MODE="sha256"
      RAW_SHA="${2:-}"
      shift 2
      ;;
    *)
      echo "ERROR: Unknown argument '$1'" >&2
      usage
      exit 1
      ;;
  esac
done

case "$MODE" in
  apk)
    if [ -z "$TARGET_PATH" ] || [ ! -f "$TARGET_PATH" ]; then
      echo "ERROR: APK file not found: '$TARGET_PATH'" >&2
      exit 2
    fi
    SHA="$(extract_sha256_from_apk "$TARGET_PATH")"
    evaluate_verdict "$SHA" "APK ($TARGET_PATH)"
    ;;
  adb)
    if ! command -v adb >/dev/null 2>&1; then
      echo "ERROR: 'adb' is not installed on PATH." >&2
      exit 2
    fi
    ADB_CMD=(adb)
    if [ -n "$ADB_SERIAL" ]; then
      ADB_CMD+=(-s "$ADB_SERIAL")
    fi
    REMOTE_PATH="$("${ADB_CMD[@]}" shell pm path "$PACKAGE_NAME" | head -n 1 | sed 's/^package://' | tr -d '\r\n')"
    if [ -z "$REMOTE_PATH" ]; then
      echo "ERROR: Package '$PACKAGE_NAME' is not installed on the connected Android device." >&2
      exit 2
    fi
    TMP_APK="$(mktemp /tmp/fg-inspect-XXXXXX.apk)"
    trap 'rm -f "$TMP_APK"' EXIT
    "${ADB_CMD[@]}" pull "$REMOTE_PATH" "$TMP_APK" >/dev/null
    SHA="$(extract_sha256_from_apk "$TMP_APK")"
    evaluate_verdict "$SHA" "ADB Installed Package ($PACKAGE_NAME @ $REMOTE_PATH)"
    ;;
  keystore)
    if [ -z "$TARGET_PATH" ] || [ ! -f "$TARGET_PATH" ]; then
      echo "ERROR: Keystore file not found: '$TARGET_PATH'" >&2
      exit 2
    fi
    if ! command -v keytool >/dev/null 2>&1; then
      echo "ERROR: 'keytool' (JDK) is not installed on PATH." >&2
      exit 2
    fi
    KEYTOOL_ARGS=(-list -v -keystore "$TARGET_PATH")
    if [ -n "$KEY_ALIAS" ]; then
      KEYTOOL_ARGS+=(-alias "$KEY_ALIAS")
    fi
    echo "Enter keystore password when prompted by keytool..."
    KEYTOOL_OUT="$(keytool "${KEYTOOL_ARGS[@]}")"
    SHA="$(echo "$KEYTOOL_OUT" | awk '/SHA256:/{print $2; exit}')"
    if [ -z "$SHA" ]; then
      echo "ERROR: Could not extract SHA256 fingerprint from keytool output." >&2
      exit 3
    fi
    evaluate_verdict "$SHA" "Keystore ($TARGET_PATH${KEY_ALIAS:+ · alias=$KEY_ALIAS})" "$TARGET_PATH"
    ;;
  sha256)
    if [ -z "$RAW_SHA" ]; then
      echo "ERROR: Missing value for --sha256" >&2
      exit 2
    fi
    evaluate_verdict "$RAW_SHA" "Direct SHA-256 Input"
    ;;
  *)
    usage
    exit 1
    ;;
esac
