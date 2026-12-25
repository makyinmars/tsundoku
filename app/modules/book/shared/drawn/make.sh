#!/bin/sh
# Draws the pictures in this folder anew. about.txt says when.
#   app/modules/book/shared/drawn/make.sh <the emulator's name in adb devices>
set -eu
cd "$(dirname "$0")"
serial=${1:?which emulator? adb devices}
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
classes=../../android/build/tmp/kotlin-classes
there=/data/local/tmp/drawn
work=$(mktemp -d)
adb() { "$sdk/platform-tools/adb" -s "$serial" "$@"; }
newest() { ls -d "$@" | sort -V | tail -1; }
trap 'rm -rf "$work"; adb shell rm -rf $there' EXIT

find "$classes/debug" "$classes/debugUnitTest/tsundoku/book/gl" -name '*.class' >"$work/list"
newest "$HOME"/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/*/*/kotlin-stdlib-*[0-9].jar >>"$work/list"
"$(newest "$sdk"/build-tools/*)/d8" --min-api 28 --lib "$(newest "$sdk"/platforms/android-*)/android.jar" --output "$work" "@$work/list"
adb push . $there >/dev/null
adb push "$work/classes.dex" $there >/dev/null
adb shell CLASSPATH=$there/classes.dex app_process $there tsundoku.book.gl.DrawnKt $there
adb pull $there/. "$work/new" >/dev/null
cp "$work"/new/*.png "$work/new/moments.json" .
