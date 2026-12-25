#!/usr/bin/env bash
# Runs the debug build in an emulator, walks through every screen mode and saves
# screenshots, UI text dumps and the crash log to out/emulator.
set -u
PKG=com.ry4nyeo.dockby
OUT=${OUT_DIR:-out/emulator}
export OUT_DIR="$OUT"
mkdir -p "$OUT"

log() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$OUT/steps.txt"; }
# The emulator on a shared CI machine sometimes shows "<app> isn't responding" for system apps.
# Press "Wait" so the dialog does not cover what is being tested.
settle() {
  local i xy
  for i in 1 2 3 4; do
    if xy=$(python3 ci/ui.py center "isn't responding"); then
      log "dismissing a 'not responding' dialog"
      if xy=$(python3 ci/ui.py center "Wait"); then adb shell input tap $xy; fi
      sleep 3
    else
      return 0
    fi
  done
}
shot() { settle; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; python3 ci/ui.py dump "$1" >> "$OUT/steps.txt" 2>&1; log "captured $1"; }
open() {
  log "open: $1"
  adb shell am start -W --activity-clear-task -n $PKG/.MainActivity --es dockby_test "$1" >> "$OUT/steps.txt" 2>&1
  sleep "${2:-6}"
}
focus() { adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -1 | sed 's/^ *//' | tee -a "$OUT/steps.txt"; }
tap_on() {
  local xy
  if xy=$(python3 ci/ui.py center "$1"); then log "tap '$1' at $xy"; adb shell input tap $xy; return 0; fi
  log "could not find '$1' on screen"; return 1
}
tap_exact() {
  local xy
  if xy=$(python3 ci/ui.py exact "$1"); then log "tap '$1' at $xy"; adb shell input tap $xy; return 0; fi
  log "could not find '$1' on screen"; return 1
}
hold_on() {
  local xy
  if xy=$(python3 ci/ui.py center "$1"); then log "hold '$1' at $xy"; adb shell input swipe $xy $xy 1300; return 0; fi
  log "could not find '$1' on screen"; return 1
}
# Scrolls the setup screen down until the text is on screen.
find_scroll() {
  local i
  for i in 1 2 3 4 5 6 7 8 9 10; do
    if python3 ci/ui.py center "$1" > /dev/null; then return 0; fi
    adb shell input swipe 540 1700 540 1000 300
    sleep 1
  done
  log "could not scroll to '$1'"
  return 1
}
on_screen() { if python3 ci/ui.py center "$1" > /dev/null; then echo yes; else echo no; fi; }
count_notifs() { adb shell dumpsys notification --noredact 2>/dev/null | grep -c "NotificationRecord(" || true; }
result() { echo "$1" | tee -a "$OUT/results.txt"; adb shell log -t Dockby "TEST ${1%%:*}" 2>/dev/null; }

# Let the freshly booted system calm down before testing.
sleep 45
adb logcat -c
adb install -r app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee -a "$OUT/steps.txt"
adb shell pm grant $PKG android.permission.READ_CALENDAR
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell settings put system screen_off_timeout 1800000
adb shell settings put secure immersive_mode_confirmations confirmed
# Do not let "<system app> isn't responding" dialogs from the slow CI emulator cover the screen.
adb shell settings put global hide_error_dialogs 1
adb shell settings put system time_12_24 24
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
settle
log "android $(adb shell getprop ro.build.version.release) api $(adb shell getprop ro.build.version.sdk)"

# 0. Before notification access is given, the setup button must first explain what Dockby
# reads and why; declining stays in Dockby and agreeing opens the Android setting.
open "digital,nopomo,nocity,autoapps,focus25"
tap_on "Open notification access" && sleep 2
result "notice_shown: $(on_screen "Dockby and your notifications")"
shot 00_notification_notice
tap_exact "No thanks" && sleep 2
result "notice_decline_stays_in_app: $(focus)"
tap_on "Open notification access" && sleep 2
tap_exact "Agree" && sleep 4
result "notice_agree_opens_setting: $(focus)"
shot 00b_notification_access_setting
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell cmd notification allow_listener $PKG/$PKG.DockListenerService
sleep 2

log "posting sample notifications"
post() { adb shell "cmd notification post -S bigtext -t '$1' $2 '$3'" >> "$OUT/steps.txt" 2>&1; }
post "Jia Hui" n1 "Can you call me back before 5?"
post "Client finance team" n2 "Re: Draft report. Comments attached."
post "Building management" n3 "Lift maintenance notice for Monday"
post "Marcus" n4 "Are we still on for badminton?"
post "Parcel" n5 "Out for delivery today"
sleep 2

# 1. Setup screen
open "digital,nopomo,nocity,autoapps,focus25"
shot 01_setup

# 1b. The optional setup steps open the phone's own settings pages rather than a pop-up.
find_scroll "Open Dockby in settings" && tap_on "Open Dockby in settings" && sleep 4
result "battery_button_opens_settings: $(focus)"
shot 01b_battery_app_settings
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Allow alarms and reminders"
shot 01c_setup_timer_step
tap_on "Allow alarms and reminders" && sleep 4
result "alarm_button_opens_settings: $(focus)"
shot 01d_alarms_and_reminders_setting
adb shell input keyevent KEYCODE_BACK
sleep 2
find_scroll "Read the privacy policy"
result "privacy_link_present: $(on_screen "Read the privacy policy")"
shot 01e_setup_privacy

# 2-5. Landscape, sample content
open "digital,nopomo,nocity,landscape,demo,standby"
shot 02_land_digital
open "digital,pomo,city,pomoreset,landscape,demo,standby"
shot 03_land_digital_pomodoro
open "analog,nopomo,city,landscape,demo,standby"
shot 04_land_analog
open "analog,pomo,city,pomostart,landscape,demo,standby"
shot 05_land_analog_pomodoro_running

# 6. Pomodoro gestures on the ring: tap pauses, pill switches session
tap_on "Pomodoro timer" && sleep 2
shot 06_pomodoro_after_tap
tap_on "Short break" && sleep 2
shot 07_pomodoro_short_break_selected

# 8. Touch lock: lock, then a tap on a card must do nothing; hold unlocks
tap_on "Lock touches" && sleep 1
shot 08_locked
tap_on "Jia Hui" ; sleep 2
focus
shot 09_locked_after_tap
hold_on "Touches locked" && sleep 1
shot 10_unlocked

# 11. Swipe a sample card away
if xy=$(python3 ci/ui.py center "Jia Hui"); then
  set -- $xy
  log "swipe card from $1,$2"
  adb shell input swipe "$1" "$2" "$(( $1 + 900 ))" "$2" 200
  sleep 2
fi
shot 11_after_swipe_demo

# 12-14. Portrait
open "digital,nopomo,city,portrait,demo,standby"
shot 12_port_digital
open "digital,pomo,city,pomoreset,portrait,demo,standby"
shot 13_port_digital_pomodoro
open "analog,pomo,city,portrait,demo,standby"
shot 14_port_analog_pomodoro
open "analog,nopomo,nocity,portrait,demo,standby"
shot 15_port_analog

# 16. Real notifications through the listener, then swipe one to clear it from the phone
before=$(count_notifs)
open "digital,nopomo,nocity,shellapps,landscape,standby"
shot 16_real_notifications
if xy=$(python3 ci/ui.py center "Out for delivery today"); then
  set -- $xy
  adb shell input swipe "$1" "$2" "$(( $1 + 900 ))" "$2" 200
  sleep 3
  after=$(count_notifs)
  result "swipe_clear: notifications before=$before after=$after"
else
  result "swipe_clear: card not found (listener did not deliver?)"
fi
shot 17_real_after_swipe

# 18. Pomodoro time-up while the screen is showing (1 minute focus)
open "digital,pomo,nocity,short1,pomostart,landscape,demo,standby" 4
shot 18_pomodoro_one_minute_running
sleep 62
shot 19_pomodoro_after_time_up

# 20. Pomodoro time-up while Dockby is closed: expect a notification
open "short1,pomostart" 2
adb shell input keyevent KEYCODE_HOME
sleep 66
n=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -c "pkg=$PKG" || true)
result "pomodoro_background_notification: records mentioning the app=$n"
open "focus25,nopomo" 2
adb shell input keyevent KEYCODE_HOME

# 21. Opens by itself: plugged in, sideways, screen off
# Nothing in front of the proximity sensor: covered, as in a pocket, keeps Dockby shut.
adb emu sensor set proximity 10 >> "$OUT/steps.txt" 2>&1
adb shell dumpsys battery unplug
sleep 2
adb emu sensor set acceleration 9.8:0:0 >> "$OUT/steps.txt" 2>&1
sleep 2
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "auto_open_landscape: $(focus)"
adb shell dumpsys power | grep -E "mWakefulness=" | head -1 | tee -a "$OUT/steps.txt"
shot 21_auto_open_landscape

# 21b. Reported on a real phone: after unlocking, changing options and locking again,
# the screen must open again without unplugging or moving the phone.
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
result "after_home_screen_closed: $(focus)"
open "analog,pomo" 3
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_settings_change: $(focus)"
shot 21b_reopen_after_settings_change
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
open "digital,nopomo" 3
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_second_time: $(focus)"

# 21b2. Leaving Dockby, then locking the phone while the preview from the setup screen shows:
# "closed by the user" must end at that lock, so Dockby opens.
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
open "digital,nopomo,standby" 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_locking_on_preview: $(focus)"

# 21c. Pressing the power button while it shows keeps the screen off, and unlocking re-arms it
adb shell input keyevent KEYCODE_SLEEP
sleep 6
result "stays_off_after_power_button: $(focus) $(adb shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1)"
# A charger that drops out and resumes within moments, as wireless pads do, is not the user
# plugging in again: Dockby stays off.
adb shell dumpsys battery unplug
sleep 3
adb shell dumpsys battery set ac 1
sleep 8
result "stays_off_after_charger_drop_out: $(focus)"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "reopen_after_unlock: $(focus)"

# 21d. Covered, as on a power bank in a pocket or bag: stays shut, and opens once uncovered
adb shell wm dismiss-keyguard
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 2
adb emu sensor set proximity 0 >> "$OUT/steps.txt" 2>&1
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "charger_stays_shut_when_covered: $(focus)"
adb emu sensor set proximity 10 >> "$OUT/steps.txt" 2>&1
sleep 7
result "charger_opens_when_uncovered: $(focus)"

# 22. Unplugging closes it
adb shell dumpsys battery unplug
sleep 4
result "auto_close_on_unplug: $(focus)"

# 23. Opens upright too
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 0:9.8:0 >> "$OUT/steps.txt" 2>&1
sleep 4
adb shell dumpsys battery set ac 1
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "auto_open_upright: $(focus)"
shot 23_auto_open_upright

# 24. Lying flat closes it
adb emu sensor set acceleration 0:0:9.8 >> "$OUT/steps.txt" 2>&1
sleep 6
result "auto_close_when_flat: $(focus)"

wake() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  sleep 1
  adb shell input keyevent KEYCODE_HOME
  sleep 1
}

# 25. Option on: opens without a charger once the phone has stood still, screen off
wake
open "onbattery,noflat,digital,nopomo" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery unplug
adb shell dumpsys battery set level 80
adb emu sensor set proximity 10 >> "$OUT/steps.txt" 2>&1
adb emu sensor set acceleration 9.8:0:0 >> "$OUT/steps.txt" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_open_when_still: $(focus)"
shot 25_on_battery

# 26. Picking the phone up closes it
adb emu sensor set acceleration 2:6:6 >> "$OUT/steps.txt" 2>&1
sleep 4
result "battery_close_when_picked_up: $(focus)"

# 27. Below 20% battery it stays shut
wake
adb shell dumpsys battery set level 15
adb emu sensor set acceleration 9.8:0:0 >> "$OUT/steps.txt" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_stays_shut_below_20: $(focus)"

# 28. Option off: stays shut without a charger
wake
open "nobattery" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery set level 80
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "battery_option_off_stays_shut: $(focus)"

# 29. Flat option on: opens lying flat on a charger, and the rotate button turns the layout
wake
open "flat" 2
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 0:0:9.8 >> "$OUT/steps.txt" 2>&1
adb shell dumpsys battery set ac 1
adb shell dumpsys battery set status 2
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "flat_open_on_charger: $(focus)"
shot 29_flat_on_charger
tap_on "Rotate layout" && sleep 4
shot 30_flat_after_rotate

# 30b. Both options on: opens lying flat without a charger; with the flat option off it stays shut
wake
open "flat,onbattery" 2
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys battery unplug
adb shell dumpsys battery set level 80
adb emu sensor set proximity 10 >> "$OUT/steps.txt" 2>&1
adb emu sensor set acceleration 0:0:9.8 >> "$OUT/steps.txt" 2>&1
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "flat_battery_open_when_still: $(focus)"
shot 30b_flat_on_battery
wake
open "noflat,onbattery" 2
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 10
result "flat_battery_needs_flat_option: $(focus)"
wake

# 30c. During a call the call screen shows over the lock screen, so Dockby must not cover it.
# For information only, not part of the verdict: how a call plays out is up to the emulator's
# phone app. The rule itself is unit-tested.
open "noflat,nobattery" 2
adb shell input keyevent KEYCODE_HOME
adb emu sensor set acceleration 9.8:0:0 >> "$OUT/steps.txt" 2>&1
adb shell dumpsys battery set ac 1
sleep 3
adb emu gsm call 5551234 >> "$OUT/steps.txt" 2>&1
sleep 4
adb shell input keyevent KEYCODE_SLEEP
sleep 8
result "info_during_call: $(focus) $(adb shell dumpsys audio 2>/dev/null | grep -m1 -i 'mode (internal)' | tr -d '\r')"
shot 30c_during_call
adb emu gsm cancel 5551234 >> "$OUT/steps.txt" 2>&1
sleep 3
wake
open "noflat,nobattery" 2
adb shell dumpsys battery reset

# 31. Nothing may sit under the camera cut-out. Up to Android 14 the system keeps the window
# clear of it; from Android 15 the app has to. The emulated phone has a cut-out at the top,
# which is on the left when the phone lies sideways.
inset=$(adb shell dumpsys display 2>/dev/null | grep -o -m1 'DisplayCutout{insets=Rect([0-9]*, [0-9]* - [0-9]*, [0-9]*)' | grep -o '[0-9]*' | sort -n | tail -1)
log "camera cut-out depth: ${inset:-unknown} px"
if [ -n "${inset:-}" ] && [ "$inset" -gt 0 ]; then
  set -- $(python3 ci/ui.py edges 02_land_digital); land_left=$1
  set -- $(python3 ci/ui.py edges 12_port_digital); port_top=$2
  result "cutout_kept_clear: cutout=$inset sideways_left=$land_left upright_top=$port_top"
else
  result "cutout_kept_clear: skipped, this emulator has no camera cut-out"
fi

# Every sample-content screen must have rendered its heading and at least one card.
missing=""
for f in 02_land_digital 03_land_digital_pomodoro 04_land_analog 05_land_analog_pomodoro_running 12_port_digital 13_port_digital_pomodoro 14_port_analog_pomodoro 15_port_analog; do
  if ! grep -q "NEEDS ATTENTION" "$OUT/$f.txt" 2>/dev/null || ! grep -q "Client finance team" "$OUT/$f.txt" 2>/dev/null; then
    missing="$missing $f"
  fi
done
if [ -z "$missing" ]; then result "screens_rendered: ok"; else result "screens_rendered: missing$missing"; fi

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null
# Only crashes of Dockby itself count; the emulator's own system apps sometimes crash too
# (for example its low-battery warning), which says nothing about Dockby.
crashes=$(grep -A 1 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -c "Process: $PKG" || true)
others=$(grep -A 1 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep "Process: " | grep -v "Process: $PKG" | sed -E 's/.*Process: ([^,]+),.*/\1/' | sort | uniq -c | tr '\n' ' ')
log "crashes in other apps: ${others:-none}"
result "fatal_exceptions_in_log: $crashes"
result "app_not_responding: $(grep -c "ANR in $PKG" "$OUT/logcat.txt" || true)"
grep -n -A 25 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crashes.txt" || true
grep -E "ActivityTaskManager: (START|Displayed)|Background activity|ANR in" "$OUT/logcat.txt" | grep -E "dockby|ANR in" > "$OUT/activity_starts.txt" || true
grep -n "$PKG" "$OUT/logcat.txt" | grep -E " E | W " | tail -120 > "$OUT/app_warnings.txt" || true
grep -E " Dockby  *: " "$OUT/logcat.txt" | cut -c1-18,32- > "$OUT/dockby_log.txt" || true
# The screen must not open while the phone is still switching its screen off: the "screen went
# off" notice that follows would then look like the user switching Dockby off, and it would stay
# shut until the next unlock. Counts such notices within 3 seconds after an opening, leaving out
# openings made after waiting in vain for the notice.
early=$(awk '
  function secs(s,  a) { sub(/[A-Z]$/, "", s); split(s, a, ":"); return a[1] * 3600 + a[2] * 60 + a[3] }
  BEGIN { last = -1 }
  /open: no screen-off notice came/ { excused = 1 }
  /open: launching/ { last = excused ? -1 : secs($2); excused = 0 }
  /event: SCREEN_OFF/ { t = secs($2); if (last >= 0 && t >= last && t - last < 3) n++ }
  END { print n + 0 }
' "$OUT/dockby_log.txt")
result "opened_while_screen_switching_off: $early"
gzip -9 "$OUT/logcat.txt"
python3 ci/check-results.py "$OUT/results.txt" | tee "$OUT/verdict.txt"
log "done"
exit 0
