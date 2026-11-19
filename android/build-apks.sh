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

PARENT_APK="$SCRIPT_DIR/app-parent/build/outputs/apk/debug/app-parent-debug.apk"
CHILD_APK="$SCRIPT_DIR/app-child/build/outputs/apk/debug/app-child-debug.apk"
mkdir -p "$DOWNLOADS_DIR"

export GRADLE_OPTS="-Xmx48m -Xms32m"
cd "$SCRIPT_DIR"
gradle --no-daemon --max-workers=1 --console=plain :app-parent:assembleDebug
cp -f "$PARENT_APK" "$DOWNLOADS_DIR/familyguard-parent-debug.apk"
rm -rf "$SCRIPT_DIR/app-parent/build/intermediates" "$SCRIPT_DIR/app-parent/build/tmp"

gradle --no-daemon --max-workers=1 --console=plain :app-child:assembleDebug
cp -f "$CHILD_APK" "$DOWNLOADS_DIR/familyguard-child-debug.apk"
rm -rf "$SCRIPT_DIR/app-child/build/intermediates" "$SCRIPT_DIR/app-child/build/tmp"

PARENT_SIZE=$(stat -c%s "$DOWNLOADS_DIR/familyguard-parent-debug.apk")
CHILD_SIZE=$(stat -c%s "$DOWNLOADS_DIR/familyguard-child-debug.apk")
PARENT_SHA=$(sha256sum "$DOWNLOADS_DIR/familyguard-parent-debug.apk" | awk '{print $1}')
CHILD_SHA=$(sha256sum "$DOWNLOADS_DIR/familyguard-child-debug.apk" | awk '{print $1}')
NOW_ISO=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
GRADLE_VER=$(gradle --version | awk '/^Gradle /{print $2; exit}')

cat > "$DOWNLOADS_DIR/apk-manifest.json" <<EOF
{
  "generatedAtIso": "$NOW_ISO",
  "connectivityMode": "Hybrid Cloud (Firebase Firestore) + Offline LAN Wi-Fi & Signed QR",
  "gradleVersion": "${GRADLE_VER:-8.9}",
  "artifacts": [
    {
      "id": "parent",
      "appName": "FamilyGuard Parent",
      "applicationId": "com.familyguard.parent",
      "versionName": "2.0.0-full-hybrid",
      "versionCode": 3,
      "buildType": "Debug (Sideload Ready)",
      "fileName": "familyguard-parent-debug.apk",
      "downloadPath": "/downloads/familyguard-parent-debug.apk",
      "sizeBytes": $PARENT_SIZE,
      "sha256": "$PARENT_SHA",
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
      "versionName": "2.0.0-full-hybrid",
      "versionCode": 3,
      "buildType": "Debug (Sideload Ready)",
      "fileName": "familyguard-child-debug.apk",
      "downloadPath": "/downloads/familyguard-child-debug.apk",
      "sizeBytes": $CHILD_SIZE,
      "sha256": "$CHILD_SHA",
      "builtAtIso": "$NOW_ISO",
      "minSdk": 26,
      "targetSdk": 35,
      "targetPhone": "Phone B (Child)",
      "keyPermissions": ["PACKAGE_USAGE_STATS", "SYSTEM_ALERT_WINDOW", "BIND_VPN_SERVICE", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "QUERY_ALL_PACKAGES", "CAMERA", "POST_NOTIFICATIONS"]
    }
  ]
}
EOF

echo "APK_BUILD_COMPLETE"
ls -lh "$DOWNLOADS_DIR"
