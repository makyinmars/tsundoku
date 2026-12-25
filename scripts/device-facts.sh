#!/bin/sh
# Prints what this app needs to know about a connected Android device.
# Usage: scripts/device-facts.sh [adb serial]
set -eu
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
serial="${1:-$("$adb" devices | awk '$2 == "device" { print $1; exit }')}"
[ -n "$serial" ] || { echo "No device is connected over adb." >&2; exit 1; }
sh() { "$adb" -s "$serial" shell "$@" </dev/null; }
prop() { sh getprop "$1"; }

gles=$(prop ro.opengles.version)
echo "device        $(prop ro.product.manufacturer) $(prop ro.product.model) ($serial)"
echo "android       $(prop ro.build.version.release), API $(prop ro.build.version.sdk)"
echo "build         $(prop ro.build.display.id)"
echo "cpu           $(prop ro.product.cpu.abi), $(prop ro.board.platform) $(prop ro.soc.model)"
echo "opengl es     $((gles >> 16)).$((gles & 65535))"
echo "gpu           $(sh dumpsys SurfaceFlinger | awk -F'GLES: ' '/^GLES: /{ print $2; exit }')"
echo "screen        $(sh wm size | tr -d '\r' | paste -sd, -), $(sh wm density | tr -d '\r' | paste -sd, -)"
# Android 13 doesn't list the rates by themselves as 16 does. Both name them with the screen's modes.
rates=$(sh dumpsys display | grep 'supportedModes \[' | head -1 | grep -o 'fps=[0-9.]*' | sort -t= -k2 -nu | awk -F= '{ printf "%s%g", (NR > 1 ? ", " : ""), $2 }')
echo "refresh       $rates Hz supported, $(sh dumpsys SurfaceFlinger --latency | awk 'NR == 1 { printf "%.2f", 1e9 / $1 }') Hz now"
case "$(sh settings get secure navigation_mode)" in
  2) echo "navigation    gestures" ;;
  *) echo "navigation    buttons" ;;
esac
