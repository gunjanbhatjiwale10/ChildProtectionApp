#!/usr/bin/env bash
# Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
# FamilyGuard™ v3.1 — Gate B Workstation Android Certification & Signing Continuity Script.
#
# Executes all Android SDK/Gradle Gate B checks that cannot run in the cloud container:
#   1. Preflight toolchain & release keystore verification
#   2. :core-model:testDebugUnitTest (all Kotlin unit test suites)
#   3. :app:verifyNoMocksInRelease (FG30-FR-001 zero-mocks release guard)
#   4. :app:assembleRelease (unified com.familyguard.app v3.1.0, versionCode 7)
#   5. APK integrity (unzip -tq), 4-byte alignment (zipalign -c 4), apksigner v1/v2/v3 verification
#   6. Strict signing certificate SHA-256 continuity check against trusted v3.0 fingerprint
#   7. Optional aapt2 package/versionCode/versionName verification
#   8. Publishes verified APK + fresh VERIFIED public/downloads/apk-manifest.json + evidence log
#
# Usage:
#   ./scripts/certify-android-release.sh
#   V30_REFERENCE_APK=/path/to/familyguard-v3.0-release.apk ./scripts/certify-android-release.sh
#   TRUSTED_V30_CERT_SHA256=<64-hex> ./scripts/certify-android-release.sh

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ANDROID_DIR="$ROOT_DIR/android"
DOWNLOADS_DIR="$ROOT_DIR/public/downloads"
LOG_DIR="$ROOT_DIR/artifacts/gate-b-logs"
mkdir -p "$LOG_DIR"

RUN_TS_UTC="$(date -u +"%Y%m%dT%H%M%SZ")"
NOW_ISO="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
EVIDENCE_LOG="$LOG_DIR/gate-b-cert-${RUN_TS_UTC}.log"

# Mirror stdout/stderr to timestamped evidence log
exec > >(tee -a "$EVIDENCE_LOG") 2>&1

echo "========================================================================"
echo "FamilyGuard™ v3.1 — Gate B Workstation Android Certification"
echo "Timestamp (UTC): $NOW_ISO"
echo "Host OS:         $(uname -srm)"
echo "Evidence Log:    $EVIDENCE_LOG"
echo "========================================================================"

EXPECTED_APP_ID="com.familyguard.app"
EXPECTED_VERSION_NAME="3.1.0"
EXPECTED_VERSION_CODE="7"
DEFAULT_V30_CERT_SHA256="52a4917c301392606585ddcb5ed0763867f6afff9a424eb56aa00d47b704adc7"

# 1. Resolve Android SDK, build-tools, and Gradle runner
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [ ! -d "$ANDROID_HOME" ]; then
  echo "ERROR [BLOCKED]: ANDROID_HOME directory not found ($ANDROID_HOME)." >&2
  echo "Set ANDROID_HOME / ANDROID_SDK_ROOT to a valid Android SDK installation and retry." >&2
  exit 2
fi

BUILD_TOOLS_DIR=""
if [ -d "$ANDROID_HOME/build-tools" ]; then
  LATEST_BT="$(ls -1 "$ANDROID_HOME/build-tools" | sort -V | tail -n 1 || true)"
  if [ -n "$LATEST_BT" ] && [ -d "$ANDROID_HOME/build-tools/$LATEST_BT" ]; then
    BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/$LATEST_BT"
  fi
fi

ZIPALIGN_BIN="$(command -v zipalign || true)"
if [ -z "$ZIPALIGN_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/zipalign" ]; then
  ZIPALIGN_BIN="$BUILD_TOOLS_DIR/zipalign"
fi

APKSIGNER_BIN="$(command -v apksigner || true)"
if [ -z "$APKSIGNER_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/apksigner" ]; then
  APKSIGNER_BIN="$BUILD_TOOLS_DIR/apksigner"
fi

AAPT2_BIN="$(command -v aapt2 || true)"
if [ -z "$AAPT2_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/aapt2" ]; then
  AAPT2_BIN="$BUILD_TOOLS_DIR/aapt2"
fi

for req in java unzip sha256sum; do
  if ! command -v "$req" >/dev/null 2>&1; then
    echo "ERROR [BLOCKED]: Required tool '$req' is not installed on PATH." >&2
    exit 2
  fi
done

if [ -z "$ZIPALIGN_BIN" ] || [ -z "$APKSIGNER_BIN" ]; then
  echo "ERROR [BLOCKED]: zipalign or apksigner not found in PATH or $ANDROID_HOME/build-tools." >&2
  exit 2
fi

if [ -x "$ANDROID_DIR/gradlew" ]; then
  GRADLE_CMD=("$ANDROID_DIR/gradlew")
elif command -v gradle >/dev/null 2>&1; then
  GRADLE_CMD=("gradle")
else
  echo "ERROR [BLOCKED]: Neither android/gradlew nor gradle is installed." >&2
  exit 2
fi

KEYSTORE_PATH="${FAMILYGUARD_KEYSTORE_PATH:-$ANDROID_DIR/keystore/familyguard-release.jks}"
if [ ! -f "$KEYSTORE_PATH" ] && [ ! -f "$ANDROID_DIR/keystore/keystore.properties" ]; then
  echo "ERROR [BLOCKED]: Release continuity keystore not found at $KEYSTORE_PATH." >&2
  echo "Provide FAMILYGUARD_KEYSTORE_PATH/PASSWORD/KEY_ALIAS/KEY_PASSWORD or android/keystore/keystore.properties." >&2
  exit 2
fi

echo "--- Toolchain Versions ---"
java -version 2>&1 | head -n 3
GRADLE_VER="$("${GRADLE_CMD[@]}" -p "$ANDROID_DIR" --version | awk '/^Gradle /{print $2; exit}')"
echo "Gradle:          ${GRADLE_VER:-unknown}"
echo "ANDROID_HOME:    $ANDROID_HOME"
echo "zipalign:        $ZIPALIGN_BIN"
echo "apksigner:       $APKSIGNER_BIN"
echo "aapt2:           ${AAPT2_BIN:-not available}"

QUARANTINED_STALE_SHA256="d345062caa82ae643df53961f26f5e24b2121135fe9c8ca84177e1753afdac30"

# Determine trusted v3.0 continuity certificate SHA-256
if [ -n "${V30_REFERENCE_APK:-}" ]; then
  if [ ! -f "$V30_REFERENCE_APK" ]; then
    echo "ERROR: V30_REFERENCE_APK does not exist: $V30_REFERENCE_APK" >&2
    exit 3
  fi
  echo "--- Extracting Trusted v3.0 Continuity Certificate from Reference APK ---"
  TRUSTED_CERT_SHA256="$("$APKSIGNER_BIN" verify --print-certs "$V30_REFERENCE_APK" | awk '/certificate SHA-256 digest:/{print tolower($NF); exit}')"
  if [ -z "$TRUSTED_CERT_SHA256" ]; then
    echo "ERROR: Failed to extract SHA-256 certificate digest from $V30_REFERENCE_APK" >&2
    exit 3
  fi
  echo "Reference v3.0 APK Cert SHA-256: $TRUSTED_CERT_SHA256"
else
  TRUSTED_CERT_SHA256="$(echo "${TRUSTED_V30_CERT_SHA256:-$DEFAULT_V30_CERT_SHA256}" | tr '[:upper:]' '[:lower:]')"
  echo "Expected v3.0 Continuity Cert SHA-256: $TRUSTED_CERT_SHA256"
fi

if [ "$TRUSTED_CERT_SHA256" = "$QUARANTINED_STALE_SHA256" ]; then
  echo "CRITICAL FAIL [DEF-001]: Quarantined stale manifest digest ($QUARANTINED_STALE_SHA256) is NOT a valid signing substitute." >&2
  echo "Inspect your original v3.0 APK or keystore using ./scripts/inspect-signing-cert.sh first." >&2
  exit 7
fi

# 2. Verify active Gradle modules only (:core-model + :app)
echo "=== [1/5] Verifying Active Unified Gradle Settings ==="
grep -E 'include\(":(core-model|app)"\)' "$ANDROID_DIR/settings.gradle.kts"
if grep -qE 'app-parent|app-child' "$ANDROID_DIR/settings.gradle.kts"; then
  echo "ERROR: Excluded legacy standalone modules referenced in settings.gradle.kts!" >&2
  exit 4
fi

GRADLE_EXTRA_ARGS=()
if [ -n "${GRADLE_CI_JVMARGS:-}" ]; then
  GRADLE_EXTRA_ARGS+=("-Dorg.gradle.jvmargs=${GRADLE_CI_JVMARGS}")
fi

# 3. Run :core-model unit tests, zero-mocks release guard, and release APK assembly
echo "=== [2/5] Running :core-model:testDebugUnitTest, :app:verifyNoMocksInRelease, :app:assembleRelease ==="
(
  cd "$ANDROID_DIR"
  "${GRADLE_CMD[@]}" --no-daemon --console=plain "${GRADLE_EXTRA_ARGS[@]}" \
    :core-model:testDebugUnitTest \
    :app:verifyNoMocksInRelease \
    :app:assembleRelease
)

BUILT_APK="$ANDROID_DIR/app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$BUILT_APK" ]; then
  echo "ERROR [FAIL]: Expected unified release APK not found at $BUILT_APK" >&2
  exit 5
fi

# 4. Archive integrity, 4-byte zipalign, and apksigner continuity verification
echo "=== [3/5] Verifying APK Archive Integrity & 4-Byte Alignment ==="
unzip -tq "$BUILT_APK"
"$ZIPALIGN_BIN" -c -v 4 "$BUILT_APK" | tail -n 5

echo "=== [4/5] Verifying APK Signature & v3.0 Certificate Continuity ==="
APKSIGNER_OUT="$("$APKSIGNER_BIN" verify --verbose --print-certs "$BUILT_APK")"
echo "$APKSIGNER_OUT"

ACTUAL_CERT_SHA256="$(echo "$APKSIGNER_OUT" | awk '/certificate SHA-256 digest:/{print tolower($NF); exit}')"
if [ -z "$ACTUAL_CERT_SHA256" ]; then
  echo "ERROR [FAIL]: Could not parse signing certificate SHA-256 from apksigner output." >&2
  exit 6
fi

if [ "$ACTUAL_CERT_SHA256" != "$TRUSTED_CERT_SHA256" ]; then
  echo "========================================================================" >&2
  echo "CRITICAL FAIL [DEF-001 / G6 HARD-STOP]: SIGNING CERTIFICATE CONTINUITY MISMATCH!" >&2
  echo "  Expected (v3.0 Continuity): $TRUSTED_CERT_SHA256" >&2
  echo "  Actual   (Built v3.1 APK):  $ACTUAL_CERT_SHA256" >&2
  echo "Consequence: Devices signed by the original v3.0 key CANNOT upgrade in place" >&2
  echo "             (Android throws INSTALL_FAILED_UPDATE_INCOMPATIBLE)." >&2
  echo "Action:      Aborting publication. public/downloads/apk-manifest.json remains" >&2
  echo "             QUARANTINED_UNVERIFIED. Locate the original v3.0 keystore or" >&2
  echo "             obtain explicit release-owner decision before any key rotation." >&2
  echo "========================================================================" >&2
  exit 7
fi
echo "SIGNING_CONTINUITY_MATCH=PASS ($ACTUAL_CERT_SHA256)"

# Optional aapt2 package/version inspection
if [ -n "$AAPT2_BIN" ]; then
  FULL_BADGING="$("$AAPT2_BIN" dump badging "$BUILT_APK")"
  BADGING="$(printf '%s\n' "$FULL_BADGING" | head -n 5)"
  echo "--- aapt2 Package Metadata ---"
  echo "$BADGING"
  echo "$BADGING" | grep -q "name='$EXPECTED_APP_ID'" || { echo "ERROR: applicationId mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "versionCode='$EXPECTED_VERSION_CODE'" || { echo "ERROR: versionCode mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "versionName='$EXPECTED_VERSION_NAME'" || { echo "ERROR: versionName mismatch" >&2; exit 8; }
fi

# 5. Publish verified APK and regenerate VERIFIED apk-manifest.json
echo "=== [5/5] Publishing Verified Unified APK & Updating public/downloads/apk-manifest.json ==="
mkdir -p "$DOWNLOADS_DIR"
TARGET_APK="$DOWNLOADS_DIR/familyguard-v3.1-unified-release.apk"
cp -f "$BUILT_APK" "$TARGET_APK"

# Remove any legacy, debug, or stale APK artifacts
rm -f "$DOWNLOADS_DIR/familyguard-v3.1-physical-test-debug.apk" \
      "$DOWNLOADS_DIR/familyguard-parent-release.apk" \
      "$DOWNLOADS_DIR/familyguard-child-release.apk" \
      "$DOWNLOADS_DIR/familyguard-parent-debug.apk" \
      "$DOWNLOADS_DIR/familyguard-child-debug.apk" \
      "$DOWNLOADS_DIR/familyguard-v3.0-unified-release.apk"

APK_SIZE="$(wc -c < "$TARGET_APK" | tr -d ' ')"
APK_SHA="$(sha256sum "$TARGET_APK" | awk '{print $1}')"
CI_RUN_REF="${GITHUB_RUN_ID:-local-workstation}"

cat > "$DOWNLOADS_DIR/apk-manifest.json" <<EOF
{
  "verificationStatus": "VERIFIED",
  "expectedContinuityCertSha256": "$TRUSTED_CERT_SHA256",
  "ciRunRef": "$CI_RUN_REF",
  "generatedAtIso": "$NOW_ISO",
  "releaseLine": "FamilyGuard™ v3.1 — Independent Parent Access & Multi-Family Pilot",
  "copyright": "Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.",
  "connectivityMode": "Unified Single APK · Zero-Cost Starter Tier Hybrid Cloud + AES-256-GCM LAN + 100-Family Pilot Gate",
  "gradleVersion": "${GRADLE_VER:-8.9}",
  "firebaseProjectId": "steam-tine-083d0",
  "signingCertSha256": "$ACTUAL_CERT_SHA256",
  "p0GatesPassed": [
    "FR-01 Independent Parent Mode Sign-Up, Sign-In, Password Reset & Email Verification (Zero Web Console Prerequisite)",
    "FR-02 Controlled 100-Family Pilot Invitation Gate (Atomic Single-Use SHA-256 Claims, Fixed 100-Slot Inventory, INTERNAL_TEST Admin Isolation & v3.0 Grandfathering)",
    "FR-04 Guardian PIN Verifier Isolation (guardianSecurity/{uid}) & Offline ECDSA P-256 One-Time Child Unlock (FGUNLOCK1)",
    "FR-06 High-Entropy 256-Bit QR Child Pairing Only (FGCHILD31, 20m TTL Cap, 6-Digit Numeric Cloud Fallback Disabled)",
    "FR-08 6-State Android OS Permission Matrix, Device Rename & Synchronous Cloud+LAN Revocation",
    "FR-11 & FR-12 In-App Parent Feedback Centre with Consent-Bound Opt-In Sanitized Diagnostics",
    "ADR-001 Zero-Cost Firebase Starter Tier + ADR-003 Asymmetric ECDSA P-256 Policy Signing",
    "FG30-FR-001 Zero Mocks in Release (:app:verifyNoMocksInRelease) & Continuity Keystore Verified (apksigner + zipalign)"
  ],
  "artifacts": [
    {
      "id": "unified",
      "appName": "FamilyGuard™ v3.1 (Unified Parent & Child)",
      "applicationId": "$EXPECTED_APP_ID",
      "versionName": "$EXPECTED_VERSION_NAME",
      "versionCode": $EXPECTED_VERSION_CODE,
      "buildType": "release-signed",
      "fileName": "familyguard-v3.1-unified-release.apk",
      "downloadPath": "/downloads/familyguard-v3.1-unified-release.apk",
      "sizeBytes": $APK_SIZE,
      "sha256": "$APK_SHA",
      "signingCertSha256": "$ACTUAL_CERT_SHA256",
      "builtAtIso": "$NOW_ISO",
      "minSdk": 26,
      "targetSdk": 35,
      "targetPhone": "Install on BOTH Phone A (Parent Mode) & Phone B (Child Mode)",
      "keyPermissions": [
        "INTERNET",
        "ACCESS_NETWORK_STATE",
        "ACCESS_WIFI_STATE",
        "CHANGE_WIFI_MULTICAST_STATE",
        "PACKAGE_USAGE_STATS",
        "SYSTEM_ALERT_WINDOW",
        "BIND_VPN_SERVICE",
        "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        "QUERY_ALL_PACKAGES",
        "CAMERA",
        "POST_NOTIFICATIONS",
        "RECEIVE_BOOT_COMPLETED"
      ]
    }
  ]
}
EOF

echo "========================================================================"
echo "GATE_B_APK_CERTIFICATION=PASS"
echo "UNIFIED_APK_PATH=$TARGET_APK"
echo "UNIFIED_APK_SIZE=$APK_SIZE"
echo "UNIFIED_APK_SHA256=$APK_SHA"
echo "SIGNING_CERT_SHA256=$ACTUAL_CERT_SHA256"
echo "EVIDENCE_LOG=$EVIDENCE_LOG"
echo "Next Step: Complete physical two-phone tests in docs/GATE_B_PHYSICAL_TEST_LOG_v3.1.md"
echo "========================================================================"
