#!/usr/bin/env bash
# Captures the app's screens on a running emulator for the website (pt-BR).
# Usage: scripts/screenshots.sh <apk> <outdir>
set -u
APK="$1"; OUT="$2"; PKG=com.pt2vhf.sattool
mkdir -p "$OUT"
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
# Tap the centre of the first node whose text or content-desc contains $1.
tap_text() {
  local b; b=$(dump | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"[^\"]*$1" | grep -o 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ')
  if [ -z "$b" ]; then echo "not found: $1"; return 1; fi
  set -- $b; adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}

adb root >/dev/null 2>&1; sleep 3
adb shell "setprop persist.sys.locale pt-BR; setprop ctl.restart zygote"; sleep 25
adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done; sleep 5
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell input keyevent 82
adb shell cmd uimode night yes
adb emu geo fix -47.8825 -15.7942 1100   # Brasília
adb install -r -g "$APK"
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
adb shell appops set $PKG SCHEDULE_EXACT_ALARM allow 2>/dev/null

adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
shot 01-splash 1.2
sleep 3
shot 02-indicativo 0
adb shell input text PT2VHF; sleep 1
tap_text "Continuar" || adb shell input keyevent 66
shot 03-passagens 25        # orbital data + transmitters download on first run
tap_text "Satélites" && shot 04-satelites 6
tap_text "ISS" && shot 05-satelite-detalhe 4 && adb shell input keyevent 4
tap_text "Mapa" && shot 06-mapa 10
tap_text "Log" && shot 07-log 3
tap_text "Ajustes" && shot 08-ajustes 3
tap_text "Passagens" && sleep 3
# First pass in the list opens the live tracking screen.
B=$(dump | tr '>' '\n' | grep -E 'clickable="true"' | grep -o 'bounds="\[0,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n 2p | grep -oE '[0-9]+' | tr '\n' ' ')
if [ -n "$B" ]; then set -- $B; adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); shot 09-acompanhamento 5
  tap_text "Apontar" && shot 10-apontamento 5; fi
dump > "$OUT/last-ui.xml"
ls -la "$OUT"
