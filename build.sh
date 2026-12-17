#!/bin/bash
# Runs the unit tests, builds the APK and installs it on the phone connected over adb.
#   bash build.sh          debug APK + install
#   bash build.sh test     unit tests only
#   bash build.sh release  release APK (signed with the debug key, for sideloading) + install
#
# Paths come from the environment or from an untracked env.local file next to this script:
#   ANDROID_HOME  Android SDK            (default: ~/Android/Sdk)
#   GRADLE        gradle executable      (default: gradle on PATH)
set -euo pipefail
cd "$(dirname "$0")"
[ -f env.local ] && source env.local
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
GRADLE="${GRADLE:-gradle}"
[ -f local.properties ] || echo "sdk.dir=$ANDROID_HOME" > local.properties
case "${1:-}" in
  test) exec "$GRADLE" -q testDebugUnitTest ;;
  release) TASK=assembleRelease; KIND=release ;;
  *) TASK=assembleDebug; KIND=debug ;;
esac
"$GRADLE" -q testDebugUnitTest "$TASK"
APK="app/build/outputs/apk/$KIND/app-$KIND.apk"
echo "$APK"
if adb get-state >/dev/null 2>&1; then adb install -r "$APK"; fi
