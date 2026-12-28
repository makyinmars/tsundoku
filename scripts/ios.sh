#!/bin/sh
# Builds the iPad app and installs it on a simulator. Prints only errors, our own warnings and the result.
#   scripts/ios.sh debug|release <simulator's id>
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
kind=${1:-debug}
sim=${2:?which simulator? xcrun simctl list devices}
export BLOOD_TOOLCHAIN=0.0.22 EXPO_NO_TELEMETRY=1 LANG=en_US.UTF-8
export PATH="$HOME/.blood/bin:$PATH"
port=8097 # 8081 is often another project's
case "$kind" in debug) config=Debug ;; release) config=Release ;; *) echo "debug or release?" >&2; exit 2 ;; esac
log=$(mktemp)
quiet() { "$@" >"$log" 2>&1 || { grep -E "error:|\[!\]" "$log" | sort -u | head -40 >&2; echo "full log: $log" >&2; tail -15 "$log" >&2; exit 1; }; }

# app/ios is generated, and anew whenever something that goes into it has changed. The folder of our Swift changes when a file comes or goes.
cd "$root/app"
module=modules/book
if [ ! -f ios/Podfile.lock ] || [ -n "$(find app.json package.json assets ../vendor/blood-native/packages/blood-native/app.plugin.js ../vendor/blood-native/packages/blood-native/ios/BloodNative.podspec $module/expo-module.config.json $module/ios/Book.podspec -newer ios/Podfile.lock)" ]; then
  quiet env EXPO_NO_GIT_STATUS=1 npx expo prebuild --platform ios --no-install --clean
fi
if [ ! -f ios/Podfile.lock ] || [ -n "$(find $module/ios -name .build -prune -o -type d -newer ios/Podfile.lock -print)" ]; then
  (cd ios && quiet pod install)
  touch ios/Podfile.lock
fi

# A signature without a name on it. The simulator starts the app without one too, but shows black for two seconds instead of its first screen.
quiet xcodebuild -workspace ios/Tsundoku.xcworkspace -scheme Tsundoku -configuration "$config" -destination "id=$sim" -derivedDataPath ios/build/derived \
  -jobs "${JOBS:-8}" ONLY_ACTIVE_ARCH=YES COMPILER_INDEX_STORE_ENABLE=NO CODE_SIGN_IDENTITY=- build
grep -E "app/modules/.*warning: " "$log" | sort -u || true
grep "BUILD SUCCEEDED" "$log"
rm -f "$log"

xcrun simctl install "$sim" "ios/build/derived/Build/Products/$config-iphonesimulator/Tsundoku.app"
# A debug build gets its code from the Mac.
[ "$kind" = release ] || xcrun simctl spawn "$sim" defaults write local.tsundoku RCT_jsLocation "localhost:$port"
