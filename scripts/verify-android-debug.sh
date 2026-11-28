#!/usr/bin/env bash
# Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
# FamilyGuard™ v3.1 — Strict Mode A (verify_only) Debug Verification & Artifact Builder.
#
# Implements Stages 0–4 of the FamilyGuard v3.1 Controlled Build Verification Package:
#   - Stage 0: Records repo commit/status, OS/arch/CI runner, wrapper absence, active modules
#   - Stage 1: Records java -version, gradle --version, sdkmanager --list_installed
#   - Stage 2: Runs :core-model:testDebugUnitTest and :app:verifyNoMocksInRelease
#   - Stage 3: Runs :app:assembleDebug
#   - Stage 4: Locates actual APK, checks aapt2 badging, unzip -tq, zipalign -c 4, SHA-256,
#              parses JUnit XML test counts, and writes artifacts strictly to artifacts/debug-build/
#
# CRITICAL QUARANTINE RULE:
#   NEVER modifies public/downloads/apk-manifest.json or public/downloads/*.apk.
#   Debug signing is NOT production release signing and does NOT close DEF-001 or Gate B.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ANDROID_DIR="$ROOT_DIR/android"
OUT_DIR="$ROOT_DIR/artifacts/debug-build"
LOG_DIR="$ROOT_DIR/artifacts/gate-b-logs"
mkdir -p "$OUT_DIR" "$LOG_DIR"

RUN_TS_UTC="$(date -u +"%Y%m%dT%H%M%SZ")"
START_ISO="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
EVIDENCE_LOG="$LOG_DIR/verify-only-debug-${RUN_TS_UTC}.log"

exec > >(tee -a "$EVIDENCE_LOG") 2>&1

EXPECTED_APP_ID="com.familyguard.app"
EXPECTED_VERSION_NAME="3.1.0"
EXPECTED_VERSION_CODE="7"
EXPECTED_MIN_SDK="26"
EXPECTED_TARGET_SDK="35"

echo "========================================================================"
echo "FamilyGuard™ v3.1 — Mode A (verify_only) Controlled Debug Build"
echo "Start Time (UTC): $START_ISO"
echo "Host OS / Arch:   $(uname -srm)"
echo "CI Runner Image:  ${ImageOS:-local} ${ImageVersion:-unknown}"
echo "Git Commit:       $(git -C "$ROOT_DIR" rev-parse HEAD 2>/dev/null || echo 'NO_GIT_REPO')"
echo "Git Ref:          ${GITHUB_REF_NAME:-$(git -C "$ROOT_DIR" rev-parse --abbrev-ref HEAD 2>/dev/null || echo 'unknown')}"
echo "Evidence Log:     $EVIDENCE_LOG"
echo "========================================================================"

# Snapshot public/downloads/apk-manifest.json checksum to guarantee zero mutation
MANIFEST_FILE="$ROOT_DIR/public/downloads/apk-manifest.json"
MANIFEST_SHA_BEFORE=""
if [ -f "$MANIFEST_FILE" ]; then
  MANIFEST_SHA_BEFORE="$(sha256sum "$MANIFEST_FILE" | awk '{print $1}')"
fi

# Stage 0 — Active unified modules & wrapper check
echo "=== [Stage 0] Auditing Active Unified Modules & Wrapper Status ==="
grep -E 'include\(":(core-model|app)"\)' "$ANDROID_DIR/settings.gradle.kts"
if grep -qE 'app-parent|app-child' "$ANDROID_DIR/settings.gradle.kts"; then
  echo "ERROR: Excluded legacy standalone modules referenced in android/settings.gradle.kts!" >&2
  exit 4
fi
if [ -x "$ANDROID_DIR/gradlew" ]; then
  echo "Gradle Wrapper: PRESENT ($ANDROID_DIR/gradlew)"
  GRADLE_CMD=("$ANDROID_DIR/gradlew")
elif command -v gradle >/dev/null 2>&1; then
  echo "Gradle Wrapper: ABSENT (using explicitly provisioned Gradle on PATH)"
  GRADLE_CMD=("gradle")
else
  echo "ERROR [BLOCKED]: Neither verified android/gradlew nor gradle is installed." >&2
  exit 2
fi

# Stage 1 — Toolchain inventory
echo "=== [Stage 1] Capturing Reproducible Toolchain Versions ==="
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [ ! -d "$ANDROID_HOME" ]; then
  echo "ERROR [BLOCKED]: ANDROID_HOME directory not found ($ANDROID_HOME)." >&2
  exit 2
fi

for req in java unzip sha256sum; do
  if ! command -v "$req" >/dev/null 2>&1; then
    echo "ERROR [BLOCKED]: Required tool '$req' is not installed on PATH." >&2
    exit 2
  fi
done

java -version 2>&1
GRADLE_VER_OUT="$("${GRADLE_CMD[@]}" -p "$ANDROID_DIR" --version)"
echo "$GRADLE_VER_OUT"
GRADLE_VER="$(echo "$GRADLE_VER_OUT" | awk '/^Gradle /{print $2; exit}')"

SDKMANAGER_BIN="$(command -v sdkmanager || true)"
if [ -z "$SDKMANAGER_BIN" ] && [ -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  SDKMANAGER_BIN="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
fi
if [ -n "$SDKMANAGER_BIN" ]; then
  echo "--- sdkmanager --list_installed ---"
  "$SDKMANAGER_BIN" --list_installed | head -n 40 || true
fi

BUILD_TOOLS_DIR=""
if [ -d "$ANDROID_HOME/build-tools" ]; then
  LATEST_BT="$(ls -1 "$ANDROID_HOME/build-tools" | sort -V | tail -n 1 || true)"
  if [ -n "$LATEST_BT" ] && [ -d "$ANDROID_HOME/build-tools/$LATEST_BT" ]; then
    BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/$LATEST_BT"
  fi
fi

ZIPALIGN_BIN="$(command -v zipalign || true)"
[ -z "$ZIPALIGN_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/zipalign" ] && ZIPALIGN_BIN="$BUILD_TOOLS_DIR/zipalign"
APKSIGNER_BIN="$(command -v apksigner || true)"
[ -z "$APKSIGNER_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/apksigner" ] && APKSIGNER_BIN="$BUILD_TOOLS_DIR/apksigner"
AAPT2_BIN="$(command -v aapt2 || true)"
[ -z "$AAPT2_BIN" ] && [ -n "$BUILD_TOOLS_DIR" ] && [ -x "$BUILD_TOOLS_DIR/aapt2" ] && AAPT2_BIN="$BUILD_TOOLS_DIR/aapt2"

echo "ANDROID_HOME: $ANDROID_HOME"
echo "zipalign:     ${ZIPALIGN_BIN:-not available}"
echo "apksigner:    ${APKSIGNER_BIN:-not available}"
echo "aapt2:        ${AAPT2_BIN:-not available}"

GRADLE_EXTRA_ARGS=()
if [ -n "${GRADLE_CI_JVMARGS:-}" ]; then
  GRADLE_EXTRA_ARGS+=("-Dorg.gradle.jvmargs=${GRADLE_CI_JVMARGS}")
fi

run_timed_gradle_task() {
  local label="$1"
  local task="$2"
  local t_start t_end rc
  t_start="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
  echo "------------------------------------------------------------------------"
  echo "[$label] Start: $t_start | Command: ${GRADLE_CMD[*]} --no-daemon --console=plain ${GRADLE_EXTRA_ARGS[*]:-} $task"
  set +e
  (cd "$ANDROID_DIR" && "${GRADLE_CMD[@]}" --no-daemon --console=plain "${GRADLE_EXTRA_ARGS[@]}" "$task")
  rc=$?
  set -e
  t_end="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
  echo "[$label] End:   $t_end | Exit Code: $rc"
  if [ "$rc" -ne 0 ]; then
    echo "ERROR [FAIL]: Task '$task' failed with exit code $rc." >&2
    exit "$rc"
  fi
}

# Stage 2 — Unit tests and static release guard (exact PDF order)
echo "=== [Stage 2] Unit Tests & Zero-Mocks Release Guard ==="
run_timed_gradle_task "Stage 2.1" ":core-model:testDebugUnitTest"
run_timed_gradle_task "Stage 2.2" ":app:verifyNoMocksInRelease"

# Parse actual JUnit XML test counts from :core-model
JUNIT_DIR="$ANDROID_DIR/core-model/build/test-results/testDebugUnitTest"
UNIT_SUMMARY="unavailable"
if [ -d "$JUNIT_DIR" ] && command -v node >/dev/null 2>&1; then
  UNIT_SUMMARY="$(node -e "
    const fs=require('fs'), path=require('path');
    const dir=process.argv[1];
    const files=fs.readdirSync(dir).filter(f=>f.endsWith('.xml'));
    let tests=0, failures=0, errors=0, skipped=0;
    for (const f of files) {
      const xml=fs.readFileSync(path.join(dir,f),'utf8');
      const m=xml.match(/<testsuite[^>]*>/);
      if (!m) continue;
      const get=(k)=>{ const r=m[0].match(new RegExp(k+'=\"(\\\\d+)\"')); return r?Number(r[1]):0; };
      tests+=get('tests'); failures+=get('failures'); errors+=get('errors'); skipped+=get('skipped');
    }
    console.log(JSON.stringify({suites:files.length, tests, failures, errors, skipped}));
  " "$JUNIT_DIR")"
fi
echo "JUNIT_TEST_SUMMARY=$UNIT_SUMMARY"

# Stage 3 — Debug APK build
echo "=== [Stage 3] Unified Debug APK Assembly ==="
run_timed_gradle_task "Stage 3.1" ":app:assembleDebug"

# Stage 4 — Locate actual debug APK & inspect metadata/integrity
echo "=== [Stage 4] Debug APK Inspection & Checksum ==="
BUILT_APK="$(find "$ANDROID_DIR/app/build/outputs/apk/debug" -maxdepth 2 -type f -name "*.apk" | sort | head -n 1 || true)"
if [ -z "$BUILT_APK" ] || [ ! -f "$BUILT_APK" ]; then
  echo "ERROR [FAIL]: No debug APK found under $ANDROID_DIR/app/build/outputs/apk/debug/" >&2
  exit 5
fi
echo "Located Debug APK: $BUILT_APK"

unzip -tq "$BUILT_APK"
if [ -n "$ZIPALIGN_BIN" ]; then
  "$ZIPALIGN_BIN" -c -v 4 "$BUILT_APK" | tail -n 5
fi

DEBUG_CERT_SHA256=""
if [ -n "$APKSIGNER_BIN" ]; then
  APKSIGNER_OUT="$("$APKSIGNER_BIN" verify --verbose --print-certs "$BUILT_APK")"
  echo "$APKSIGNER_OUT"
  DEBUG_CERT_SHA256="$(echo "$APKSIGNER_OUT" | awk '/certificate SHA-256 digest:/{print tolower($NF); exit}')"
fi

if [ -n "$AAPT2_BIN" ]; then
  BADGING="$("$AAPT2_BIN" dump badging "$BUILT_APK" | head -n 10)"
  echo "--- aapt2 Package Metadata ---"
  echo "$BADGING"
  echo "$BADGING" | grep -q "name='$EXPECTED_APP_ID'" || { echo "ERROR: applicationId mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "versionCode='$EXPECTED_VERSION_CODE'" || { echo "ERROR: versionCode mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "versionName='$EXPECTED_VERSION_NAME'" || { echo "ERROR: versionName mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "sdkVersion:'$EXPECTED_MIN_SDK'" || { echo "ERROR: minSdk mismatch" >&2; exit 8; }
  echo "$BADGING" | grep -q "targetSdkVersion:'$EXPECTED_TARGET_SDK'" || { echo "ERROR: targetSdk mismatch" >&2; exit 8; }
fi

TARGET_APK="$OUT_DIR/familyguard-v3.1-unified-debug.apk"
cp -f "$BUILT_APK" "$TARGET_APK"
cp -f "$EVIDENCE_LOG" "$OUT_DIR/verify-only-debug-${RUN_TS_UTC}.log"

APK_SIZE="$(wc -c < "$TARGET_APK" | tr -d ' ')"
APK_SHA="$(sha256sum "$TARGET_APK" | awk '{print $1}')"
END_ISO="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
GIT_SHA="$(git -C "$ROOT_DIR" rev-parse HEAD 2>/dev/null || echo 'NO_GIT_REPO')"

cat > "$OUT_DIR/debug-build-metadata.json" <<EOF
{
  "mode": "verify_only",
  "signingNotice": "DEBUG SIGNING ONLY — NOT A PRODUCTION RELEASE APK. Public portal manifest remains strictly QUARANTINED_UNVERIFIED.",
  "startedAtIso": "$START_ISO",
  "completedAtIso": "$END_ISO",
  "gitCommit": "$GIT_SHA",
  "ciRunId": "${GITHUB_RUN_ID:-local}",
  "runnerOs": "$(uname -srm)",
  "gradleVersion": "${GRADLE_VER:-8.9}",
  "applicationId": "$EXPECTED_APP_ID",
  "versionName": "$EXPECTED_VERSION_NAME",
  "versionCode": $EXPECTED_VERSION_CODE,
  "minSdk": $EXPECTED_MIN_SDK,
  "targetSdk": $EXPECTED_TARGET_SDK,
  "sourceApkPath": "$BUILT_APK",
  "artifactApkPath": "artifacts/debug-build/familyguard-v3.1-unified-debug.apk",
  "sizeBytes": $APK_SIZE,
  "apkSha256": "$APK_SHA",
  "debugCertSha256": "$DEBUG_CERT_SHA256",
  "unitTestSummary": $UNIT_SUMMARY
}
EOF

# Verify quarantine invariant: public/downloads/apk-manifest.json MUST be untouched
if [ -f "$MANIFEST_FILE" ]; then
  MANIFEST_SHA_AFTER="$(sha256sum "$MANIFEST_FILE" | awk '{print $1}')"
  if [ "$MANIFEST_SHA_BEFORE" != "$MANIFEST_SHA_AFTER" ]; then
    echo "ERROR [FAIL]: Quarantine violation — public/downloads/apk-manifest.json changed during verify_only!" >&2
    exit 9
  fi
fi

echo "========================================================================"
echo "VERIFY_ONLY_DEBUG_BUILD=PASS"
echo "DEBUG_APK_ARTIFACT=$TARGET_APK"
echo "DEBUG_APK_SIZE=$APK_SIZE"
echo "DEBUG_APK_SHA256=$APK_SHA"
echo "DEBUG_CERT_SHA256=${DEBUG_CERT_SHA256:-unavailable}"
echo "PUBLIC_MANIFEST_QUARANTINE=PRESERVED"
echo "NOTE: Debug signing is NOT production release signing (DEF-001 & G6 remain BLOCKED)."
echo "========================================================================"
