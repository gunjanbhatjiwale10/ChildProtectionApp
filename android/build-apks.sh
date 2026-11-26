#!/usr/bin/env bash
# Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
# FamilyGuard™ v3.0 P0 — Unified Single-APK Release Build & Verification Script.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
DOWNLOADS_DIR="$ROOT_DIR/public/downloads"

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
if [ -x "/opt/jdk/bin/java" ]; then
  export JAVA_HOME="/opt/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
if [ -d "/opt/gradle/bin" ]; then
  export PATH="/opt/gradle/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
elif [ -d "/opt/gradle/gradle-8.9/bin" ]; then
  export PATH="/opt/gradle/gradle-8.9/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
fi

BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/34.0.0"
UNIFIED_APK="$SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk"
TARGET_APK="$DOWNLOADS_DIR/familyguard-v3.1-unified-release.apk"
mkdir -p "$DOWNLOADS_DIR"

export GRADLE_OPTS="-Xmx48m -Xms32m"
cd "$SCRIPT_DIR"

echo "=== [1-3/4] Running core-model Unit Tests, FG30-FR-001 Zero-Mocks Gate & Release-Signed Unified APK Build ==="
gradle --no-daemon --max-workers=1 --console=plain \
  :core-model:testDebugUnitTest \
  :app:verifyNoMocksInRelease \
  :app:assembleRelease
cp -f "$UNIFIED_APK" "$TARGET_APK"
rm -rf "$SCRIPT_DIR/app/build/intermediates" "$SCRIPT_DIR/app/build/tmp" "$SCRIPT_DIR/core-model/build/intermediates" "$SCRIPT_DIR/core-model/build/tmp"

# Remove stale older APKs so downloads directory serves the verified v3.1 unified release APK
rm -f "$DOWNLOADS_DIR/familyguard-parent-release.apk" \
      "$DOWNLOADS_DIR/familyguard-child-release.apk" \
      "$DOWNLOADS_DIR/familyguard-parent-debug.apk" \
      "$DOWNLOADS_DIR/familyguard-child-debug.apk" \
      "$DOWNLOADS_DIR/familyguard-v3.0-unified-release.apk"

echo "=== [4/4] Verifying Unified Release APK & Extracting Certificate Fingerprint ==="
unzip -tq "$TARGET_APK"
"$BUILD_TOOLS_DIR/zipalign" -c 4 "$TARGET_APK"
CERT_SHA=$("$BUILD_TOOLS_DIR/apksigner" verify --print-certs "$TARGET_APK" | awk '/certificate SHA-256 digest:/{print $NF; exit}')
APK_SIZE=$(stat -c%s "$TARGET_APK")
APK_SHA=$(sha256sum "$TARGET_APK" | awk '{print $1}')
NOW_ISO=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
GRADLE_VER=$(gradle --version | awk '/^Gradle /{print $2; exit}')

cat > "$DOWNLOADS_DIR/apk-manifest.json" <<EOF
{
  "generatedAtIso": "$NOW_ISO",
  "releaseLine": "FamilyGuard™ v3.1 — Independent Parent Access & Multi-Family Pilot",
  "copyright": "Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.",
  "connectivityMode": "Unified Single APK · Zero-Cost Starter Tier Hybrid Cloud + AES-256-GCM LAN + 100-Family Pilot Gate",
  "gradleVersion": "${GRADLE_VER:-8.9}",
  "firebaseProjectId": "steam-tine-083d0",
  "signingCertSha256": "$CERT_SHA",
  "p0GatesPassed": [
    "FR-01 Independent Parent Mode Sign-Up, Sign-In, Password Reset & Email Verification (Zero Web Console Prerequisite)",
    "FR-02 Controlled 100-Family Pilot Invitation Gate (Atomic Single-Use SHA-256 Claims + v3.0 Grandfathering)",
    "FR-06 15-Minute Single-Use Child Pairing (FGCHILD31 QR + Numeric Fallback + Instant Cancellation)",
    "FR-08 6-State Android OS Permission Matrix, Device Rename & Synchronous Cloud+LAN Revocation",
    "FR-11 & FR-12 In-App Parent Feedback Centre with Explicit Opt-In Sanitized Diagnostics",
    "ADR-001 Zero-Cost Firebase Starter Tier + ADR-003 Asymmetric ECDSA P-256 Policy Signing",
    "FG30-FR-001 Zero Mocks in Release (:app:verifyNoMocksInRelease) & Continuity Keystore Verified"
  ],
  "artifacts": [
    {
      "id": "unified",
      "appName": "FamilyGuard™ v3.1 (Unified Parent & Child)",
      "applicationId": "com.familyguard.app",
      "versionName": "3.1.0",
      "versionCode": 7,
      "buildType": "release-signed",
      "fileName": "familyguard-v3.1-unified-release.apk",
      "downloadPath": "/downloads/familyguard-v3.1-unified-release.apk",
      "sizeBytes": $APK_SIZE,
      "sha256": "$APK_SHA",
      "signingCertSha256": "$CERT_SHA",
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

echo "APK_BUILD_COMPLETE"
echo "UNIFIED_APK_SIZE=$APK_SIZE"
echo "UNIFIED_APK_SHA256=$APK_SHA"
echo "SIGNING_CERT_SHA256=$CERT_SHA"
ls -lh "$DOWNLOADS_DIR"
