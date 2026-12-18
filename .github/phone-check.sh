#!/bin/sh
# Runs on the build server's emulator (see build.yml). Reports crashes as errors on the run page.
P=com.yogi.map
fail=0
say() { echo "::$1::$2"; }
crashes() {
  adb logcat -d -b crash | grep -v "^---" > crash.txt
  if grep -q "$P" crash.txt; then
    say error "CRASH after: $1"
    grep -E "FATAL|Process:|Exception|Error|at com.yogi|at org.osmdroid" crash.txt | head -14 | while IFS= read -r l; do say error "$l"; done
    fail=1
  fi
  adb logcat -b crash -c
}

# 1. the real (shrunk) app
adb install -r YogiMap.apk || { say error "install failed"; exit 1; }
for x in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS ACTIVITY_RECOGNITION RECORD_AUDIO; do adb shell pm grant $P android.permission.$x; done
adb emu geo fix 86.69 27.42 2000
adb logcat -b crash -c
adb shell am start -W -n $P/.MainActivity | grep -E "Status|TotalTime" | while IFS= read -r l; do say notice "start: $l"; done
sleep 8; crashes "start"
adb push .github/sample.kml /data/local/tmp/sample.kml
adb shell chmod 644 /data/local/tmp/sample.kml
adb shell am start -W -a android.intent.action.VIEW -d file:///data/local/tmp/sample.kml -n $P/.MainActivity
sleep 6; crashes "opening a KML"
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
if grep -q "Points · lines · areas" ui.xml; then say notice "KML opened and its panel is showing"; else say error "KML panel is not showing"; fail=1; fi
adb shell monkey -p $P --pct-syskeys 0 --pct-appswitch 2 --throttle 120 -s 11 1500 > monkey.txt 2>&1
crashes "1500 random taps"
grep -E "ANR|NOT RESPONDING" monkey.txt | head -3 | while IFS= read -r l; do say error "$l"; done
adb shell am force-stop $P
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 6; crashes "second start"
adb uninstall $P

# 1b. HTR Map: starts and survives random taps
H=com.htr.map
adb install -r HTRMap.apk || { say error "HTR install failed"; fail=1; }
for x in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS RECORD_AUDIO; do adb shell pm grant $H android.permission.$x; done
adb shell am start -W -n $H/com.yogi.map.MainActivity | grep -E "Status" | while IFS= read -r l; do say notice "HTR start: $l"; done
sleep 6; P=$H crashes "HTR start"
adb shell monkey -p $H --pct-syskeys 0 --throttle 120 -s 5 600 > /dev/null 2>&1
P=$H crashes "HTR random taps"
adb uninstall $H

# 2. make a real video and shrink it with the app's own code
adb shell screenrecord --time-limit 8 --bit-rate 8000000 /data/local/tmp/t.mp4 &
for i in 1 2 3 4 5 6 7; do adb shell input swipe 500 1500 500 400 300; adb shell input keyevent KEYCODE_HOME; sleep 1; done
wait
adb shell chmod 644 /data/local/tmp/t.mp4
adb shell ls -l /data/local/tmp/t.mp4
gradle connectedYogiDebugAndroidTest --stacktrace > android.txt 2>&1 || {
  say error "video test failed"
  grep -E "^e: |AssertionError|Exception|What went wrong|FAILED" -A2 android.txt | head -24 | while IFS= read -r l; do say error "$l"; done
  fail=1; }
adb logcat -d -s YogiVideo:I | grep YogiVideo | tail -3 | while IFS= read -r l; do say notice "$l"; done
[ $fail = 0 ] && say notice "PHONE CHECK PASSED"
exit $fail
