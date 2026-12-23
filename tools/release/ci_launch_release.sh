#!/usr/bin/env bash
# Install a release APK on the running emulator, open it, and fail if the app dies.
# A file of its own because android-emulator-runner gives every script line a new shell, so an `if`
# written in the workflow is cut into pieces.
set -euo pipefail

apk="$1"
adb uninstall com.asoc.crocodyl >/dev/null 2>&1 || true
adb install -r "$apk"
# Android 8 often refuses to clear its log. The app was not installed until now, so older lines hold
# nothing about it.
adb logcat -c || true
adb shell am start -W -n com.asoc.crocodyl/xyz.mdhv.formanalyser.app.MainActivity
sleep 5
adb logcat -d -v brief > /tmp/crocodyl-launch.log
if [ -z "$(adb shell pidof com.asoc.crocodyl)" ] ||
  grep -q 'Process: com.asoc.crocodyl' /tmp/crocodyl-launch.log; then
  echo 'The release build did not stay open.' >&2
  cat /tmp/crocodyl-launch.log >&2
  exit 1
fi
echo 'The release build opened and stayed open.'
