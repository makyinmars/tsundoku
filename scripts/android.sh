#!/bin/sh
# Builds the Android app and installs it. Prints only errors, our own warnings and the result.
#   scripts/android.sh debug|release [adb serial]
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
kind=${1:-debug}
export BLOOD_TOOLCHAIN=0.0.22 EXPO_NO_TELEMETRY=1
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/zulu-17.jdk/Contents/Home}"
export PATH="$HOME/.blood/bin:$ANDROID_HOME/platform-tools:$PATH"
port=8097 # 8081 is often another project's

[ -d "$root/app/android" ] || (cd "$root/app" && npx expo prebuild --platform android --no-install)
case "$kind" in debug) task=assembleDebug ;; release) task=assembleRelease ;; *) echo "debug or release?" >&2; exit 2 ;; esac
log=$(mktemp)
if (cd "$root/app/android" && ./gradlew ":app:$task" -PreactNativeArchitectures=arm64-v8a -PreactNativeDevServerPort=$port \
  -Dorg.gradle.jvmargs="-Xmx6g -XX:MaxMetaspaceSize=1g" --console=plain >"$log" 2>&1); then ok=1; else ok=0; fi
grep -E "^e: |^w: .*app/modules/|error: |What went wrong|FAILURE" "$log" || true
[ "$ok" = 1 ] || { echo "full log: $log" >&2; tail -30 "$log" >&2; exit 1; }
grep "BUILD SUCCESSFUL" "$log"
rm -f "$log"

serial=${2:-$(adb devices | awk '$2 == "device" { print $1; exit }')}
[ -n "$serial" ] || { echo "Built, but no device is connected."; exit 0; }
adb -s "$serial" install -r "$root/app/android/app/build/outputs/apk/$kind/app-$kind.apk"
if [ "$kind" = debug ]; then
  adb -s "$serial" reverse tcp:$port tcp:$port >/dev/null
else
  # Android would only do this at night. Until then the first opening runs unoptimised code.
  adb -s "$serial" shell cmd package compile -m speed -f local.tsundoku
fi
