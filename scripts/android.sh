#!/bin/sh
# Builds the Android app and installs it. Prints only errors, our own warnings and the result.
#   scripts/android.sh debug|release [adb serial, or none to build only]
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
kind=${1:-debug}
export BLOOD_TOOLCHAIN=0.0.22 EXPO_NO_TELEMETRY=1
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/zulu-17.jdk/Contents/Home}"
export PATH="$HOME/.blood/bin:$ANDROID_HOME/platform-tools:$PATH"
port=8097 # 8081 is often another project's

# app/android is generated, and anew whenever something that goes into it has changed.
cd "$root/app"
if [ ! -d android ] || [ -n "$(find app.json assets ../vendor/blood-native/packages/blood-native/app.plugin.js -newer android/settings.gradle)" ]; then
  EXPO_NO_GIT_STATUS=1 npx expo prebuild --platform android --no-install --clean
fi
# Only a debug build needs the network: it gets its code from the Mac.
mkdir -p android/app/src/release
cat >android/app/src/release/AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
  <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
</manifest>
XML
case "$kind" in debug) task=assembleDebug ;; release) task=assembleRelease ;; *) echo "debug or release?" >&2; exit 2 ;; esac
log=$(mktemp)
if (cd android && ./gradlew ":app:$task" -PreactNativeArchitectures=arm64-v8a -PreactNativeDevServerPort=$port \
  -Dorg.gradle.jvmargs="-Xmx6g -XX:MaxMetaspaceSize=1g" -Dorg.gradle.daemon.idletimeout=600000 --console=plain >"$log" 2>&1); then ok=1; else ok=0; fi
grep -E "^e: |^w: .*app/modules/|error: |What went wrong|FAILURE" "$log" || true
[ "$ok" = 1 ] || { echo "full log: $log" >&2; tail -30 "$log" >&2; exit 1; }
grep "BUILD SUCCESSFUL" "$log"
rm -f "$log"

[ "${2:-}" != none ] || exit 0
serial=${2:-$(adb devices | awk '$2 == "device" { print $1; exit }')}
[ -n "$serial" ] || { echo "Built, but no device is connected."; exit 0; }
adb -s "$serial" install -r "android/app/build/outputs/apk/$kind/app-$kind.apk"
if [ "$kind" = debug ]; then
  adb -s "$serial" reverse tcp:$port tcp:$port >/dev/null
else
  # Android would only do this at night. Until then the first opening runs unoptimised code.
  adb -s "$serial" shell cmd package compile -m speed -f local.tsundoku
fi
