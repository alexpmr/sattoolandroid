#!/usr/bin/env bash
# Drives the debug app on the emulator and records the screen (see fgs-video.yml).
set -x
PKG=com.pt2vhf.sattool
mkdir -p out
APK=$(ls app/build/outputs/apk/debug/*.apk | head -1)

# Keep the recording away from the real site registry (no test callsign on www.pt2vhf.com).
adb root; sleep 3
for ip in $(getent ahostsv4 www.pt2vhf.com pt2vhf.com | awk '{print $1}' | sort -u); do
  adb shell iptables -A OUTPUT -d "$ip" -j REJECT
done
adb emu geo fix -47.88 -15.79 1100

adb install -r -g "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell settings put system screen_off_timeout 600000
# The slow emulator shows "isn't responding" dialogs over the app: hide them and let it settle.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure anr_show_background 0
adb shell settings put global anr_debugging_mechanism 0
sleep 45

N=0
dump() {
  adb shell rm -f /sdcard/u.xml
  adb shell uiautomator dump --compressed /sdcard/u.xml 2>&1 | tail -1
  adb pull /sdcard/u.xml /tmp/u.xml >/dev/null 2>&1 || : > /tmp/u.xml
  N=$((N+1)); cp /tmp/u.xml "out/dump-$N.xml" 2>/dev/null
}
# Dismisses "isn't responding" dialogs of the slow emulator (taps Wait).
anr() { dump; if xy=$(center "Wait"); then adb shell input tap $xy; sleep 1; fi; }
center() { # prints "x y" of the first node whose text or content-desc equals $1
  python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try: root = ET.parse('/tmp/u.xml').getroot()
except Exception: sys.exit(1)
for n in root.iter('node'):
    t = sys.argv[1]
    if t in ((n.get('text') or '').strip(), (n.get('content-desc') or '').strip()) or (n.get('class','').endswith('EditText') and t in (n.get('hint') or '') ):
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
        print((a + c) // 2, (b + d) // 2); sys.exit(0)
sys.exit(1)
PY
}
tap_text() { # tap_text TEXT [scroll]
  for i in $(seq 1 12); do
    dump
    if xy=$(center "$1"); then adb shell input tap $xy; return 0; fi
    if xy=$(center "Wait"); then adb shell input tap $xy; sleep 1; continue; fi
    if [ "$2" = scroll ]; then adb shell input swipe 540 1700 540 900 400; fi
    sleep 2
  done
  echo "not found: $1"; adb exec-out screencap -p > "out/missing-$(echo $1 | tr ' ' _).png"; return 1
}

adb shell am start -n $PKG/.MainActivity
sleep 20   # splash
anr
if tap_text "My callsign" || { adb shell input tap 540 1386; true; }; then
  adb shell input text "PY0TEST"
  tap_text "My e-mail"; adb shell input text "test@example.org"
  adb shell input keyevent 111
  sleep 2
  tap_text "Continue" scroll
fi
sleep 25   # first download of orbital elements and SatNOGS frequencies
adb exec-out screencap -p > out/01-home.png
adb shell am start -n $PKG/.MainActivity --ei track_norad 25544
sleep 4
tap_text "Listen with RTL-SDR" scroll || exit 1
sleep 3
tap_text "Demo (simulated signal)" scroll
for i in 1 2 3 4 5 6; do adb shell input swipe 540 700 540 1800 300; done
sleep 1

adb shell screenrecord --bit-rate 6000000 --time-limit 75 /sdcard/fgs.mp4 &
REC=$!
sleep 3
tap_text "Start receiving"
sleep 12                                  # receiving: spectrum, waterfall, Doppler
adb shell input keyevent KEYCODE_HOME     # app goes to the background
sleep 6
adb shell cmd statusbar expand-notifications
sleep 9                                   # notification with the Stop button
adb shell cmd statusbar collapse
sleep 2
adb shell input keyevent KEYCODE_POWER    # screen off, reception continues
sleep 6
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 3
adb shell am start -n $PKG/.MainActivity  # back in the app: still receiving
sleep 10
adb shell cmd statusbar expand-notifications
sleep 3
dump; xy=$(center "Stop") && adb shell input tap $xy   # stop from the notification
sleep 5
adb shell cmd statusbar collapse
sleep 6
wait $REC
adb pull /sdcard/fgs.mp4 out/fgs-raw.mp4
adb exec-out screencap -p > out/99-end.png
adb shell dumpsys activity services $PKG | grep -i "SdrService" > out/services.txt || true
exit 0
