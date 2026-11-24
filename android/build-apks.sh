#!/usr/bin/env bash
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
if [ -d "/opt/gradle/gradle-8.9/bin" ]; then
  export PATH="/opt/gradle/gradle-8.9/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
fi

BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/34.0.0"
PARENT_APK="$SCRIPT_DIR/app-parent/build/outputs/apk/release/app-parent-release.apk"
CHILD_APK="$SCRIPT_DIR/app-child/build/outputs/apk/release/app-child-release.apk"
mkdir -p "$DOWNLOADS_DIR"

export GRADLE_OPTS="-Xmx48m -Xms32m"
cd "$SCRIPT_DIR"

echo "=== [1/4] Running core-model v2.1 Security Unit Tests ==="
gradle --no-daemon --max-workers=1 --console=plain :core-model:testDebugUnitTest

echo "=== [2/4] Building Release-Signed FamilyGuard Parent v2.1 APK ==="
gradle --no-daemon --max-workers=1 --console=plain :app-parent:assembleRelease
cp -f "$PARENT_APK" "$DOWNLOADS_DIR/familyguard-parent-release.apk"
rm -rf "$SCRIPT_DIR/app-parent/build/intermediates" "$SCRIPT_DIR/app-parent/build/tmp"

echo "=== [3/4] Building Release-Signed FamilyGuard Child v2.1 APK ==="
gradle --no-daemon --max-workers=1 --console=plain :app-child:assembleRelease
cp -f "$CHILD_APK" "$DOWNLOADS_DIR/familyguard-child-release.apk"
rm -rf "$SCRIPT_DIR/app-child/build/intermediates" "$SCRIPT_DIR/app-child/build/tmp"

# Remove stale v2.0 debug APKs so downloads directory only serves v2.1 release builds
rm -f "$DOWNLOADS_DIR/familyguard-parent-debug.apk" "$DOWNLOADS_DIR/familyguard-child-debug.apk"

echo "=== [4/4] Verifying Release APKs & Extracting Certificate Fingerprints ==="
unzip -tq "$DOWNLOADS_DIR/familyguard-parent-release.apk"
unzip -tq "$DOWNLOADS_DIR/familyguard-child-release.apk"
"$BUILD_TOOLS_DIR/zipalign" -c 4 "$DOWNLOADS_DIR/familyguard-parent-release.apk"
"$BUILD_TOOLS_DIR/zipalign" -c 4 "$DOWNLOADS_DIR/familyguard-child-release.apk"
PARENT_CERT_SHA=$("$BUILD_TOOLS_DIR/apksigner" verify --print-certs "$DOWNLOADS_DIR/familyguard-parent-release.apk" | awk '/certificate SHA-256 digest:/{print $NF; exit}')
CHILD_CERT_SHA=$("$BUILD_TOOLS_DIR/apksigner" verify --print-certs "$DOWNLOADS_DIR/familyguard-child-release.apk" | awk '/certificate SHA-256 digest:/{print $NF; exit}')

PARENT_SIZE=$(stat -c%s "$DOWNLOADS_DIR/familyguard-parent-release.apk")
CHILD_SIZE=$(stat -c%s "$DOWNLOADS_DIR/familyguard-child-release.apk")
PARENT_SHA=$(sha256sum "$DOWNLOADS_DIR/familyguard-parent-release.apk" | awk '{print $1}')
CHILD_SHA=$(sha256sum "$DOWNLOADS_DIR/familyguard-child-release.apk" | awk '{print $1}')
NOW_ISO=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
GRADLE_VER=$(gradle --version | awk '/^Gradle /{print $2; exit}')

cat > "$DOWNLOADS_DIR/apk-manifest.json" <<EOF
{
  "generatedAtIso": "$NOW_ISO",
  "connectivityMode": "Secure Hybrid Cloud (Isolated Firestore Auth) + AES-256-GCM LAN & Signed QR",
  "gradleVersion": "${GRADLE_VER:-8.9}",
  "firebaseProjectId": "steam-tine-083d0",
  "signingCertSha256": "$PARENT_CERT_SHA",
  "artifacts": [
    {
      "id": "parent",
      "appName": "FamilyGuard Parent",
      "applicationId": "com.familyguard.parent",
      "versionName": "2.1.0-secure-hybrid",
      "versionCode": 4,
      "buildType": "release-signed",
      "fileName": "familyguard-parent-release.apk",
      "downloadPath": "/downloads/familyguard-parent-release.apk",
      "sizeBytes": $PARENT_SIZE,
      "sha256": "$PARENT_SHA",
      "signingCertSha256": "$PARENT_CERT_SHA",
      "builtAtIso": "$NOW_ISO",
      "minSdk": 26,
      "targetSdk": 35,
      "targetPhone": "Phone A (Parent)",
      "keyPermissions": ["INTERNET", "ACCESS_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE", "POST_NOTIFICATIONS"]
    },
    {
      "id": "child",
      "appName": "FamilyGuard Child",
      "applicationId": "com.familyguard.child",
      "versionName": "2.1.0-secure-hybrid",
      "versionCode": 4,
      "buildType": "release-signed",
      "fileName": "familyguard-child-release.apk",
      "downloadPath": "/downloads/familyguard-child-release.apk",
      "sizeBytes": $CHILD_SIZE,
      "sha256": "$CHILD_SHA",
      "signingCertSha256": "$CHILD_CERT_SHA",
      "builtAtIso": "$NOW_ISO",
      "minSdk": 26,
      "targetSdk": 35,
      "targetPhone": "Phone B (Child)",
      "keyPermissions": ["PACKAGE_USAGE_STATS", "SYSTEM_ALERT_WINDOW", "BIND_VPN_SERVICE", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "QUERY_ALL_PACKAGES", "CAMERA", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED"]
    }
  ]
}
EOF

echo "APK_BUILD_COMPLETE"
echo "PARENT_CERT_SHA=$PARENT_CERT_SHA"
echo "CHILD_CERT_SHA=$CHILD_CERT_SHA"
ls -lh "$DOWNLOADS_DIR"
