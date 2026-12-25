#!/usr/bin/env python3
"""Checks the emulator walkthrough results. Exits 1 if any behaviour is wrong.

Each line of out/emulator/results.txt is "name: detail". A check passes when the
detail does (or does not) show the charging screen as the top activity.
"""
import re
import sys

OPEN = [
    "auto_open_landscape",
    "reopen_after_settings_change",
    "reopen_second_time",
    "reopen_after_locking_on_preview",
    "reopen_after_unlock",
    "charger_opens_when_uncovered",
    "auto_open_upright",
    "battery_open_when_still",
    "flat_open_on_charger",
    "flat_battery_open_when_still",
]
SHUT = [
    "after_home_screen_closed",
    "stays_off_after_power_button",
    "stays_off_after_charger_drop_out",
    "charger_stays_shut_when_covered",
    "auto_close_on_unplug",
    "auto_close_when_flat",
    "battery_close_when_picked_up",
    "battery_stays_shut_below_20",
    "battery_option_off_stays_shut",
    "flat_battery_needs_flat_option",
]


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else "out/emulator/results.txt"
    try:
        lines = open(path).read().splitlines()
    except OSError:
        print("FAIL no results file")
        return 1
    results = {}
    for line in lines:
        name, _, detail = line.partition(":")
        results[name.strip()] = detail.strip()

    failures = []

    def check(name, ok, why):
        if name not in results:
            failures.append(f"{name}: missing")
        elif not ok(results[name]):
            failures.append(f"{name}: {why} (got: {results[name] or 'nothing'})")

    for name in OPEN:
        check(name, lambda d: "StandbyActivity" in d, "the charging screen should be showing")
    for name in SHUT:
        check(name, lambda d: "StandbyActivity" not in d, "the charging screen should not be showing")
    check("swipe_clear", lambda d: (m := re.search(r"before=(\d+) after=(\d+)", d)) is not None
          and int(m.group(2)) == int(m.group(1)) - 1, "one notification should have been cleared")
    check("pomodoro_background_notification", lambda d: (m := re.search(r"=(\d+)$", d)) is not None
          and int(m.group(1)) >= 1, "a time-up notification should have been posted")
    check("notice_shown", lambda d: d == "yes",
          "the notification notice should appear before the Android setting")
    check("notice_decline_stays_in_app", lambda d: "MainActivity" in d,
          "declining the notice should stay on the setup screen")
    check("notice_agree_opens_setting", lambda d: "com.android.settings" in d,
          "agreeing to the notice should open the notification access setting")
    check("battery_button_opens_settings", lambda d: "com.android.settings" in d,
          "the battery step should open Dockby's page in the phone's settings")
    check("alarm_button_opens_settings", lambda d: "com.android.settings" in d,
          "the timer step should open the alarms and reminders setting")
    check("privacy_link_present", lambda d: d == "yes", "the privacy policy button should be on the setup screen")
    def clear_of_cutout(d):
        if d.startswith("skipped"):
            return True
        m = re.search(r"cutout=(\d+) sideways_left=(\d+) upright_top=(\d+)", d)
        return m is not None and int(m.group(2)) >= int(m.group(1)) and int(m.group(3)) >= int(m.group(1))

    check("cutout_kept_clear", clear_of_cutout, "nothing should be drawn under the camera cut-out")
    check("opened_while_screen_switching_off", lambda d: d == "0",
          "the screen should wait for the phone to finish switching off before it opens")
    check("app_not_responding", lambda d: d == "0", "Dockby should never stop responding")
    check("fatal_exceptions_in_log", lambda d: d == "0", "there should be no crashes")
    check("screens_rendered", lambda d: d == "ok", "every screen should show its clock and cards")

    if failures:
        print("FAIL")
        for f in failures:
            print("  " + f)
        return 1
    print(f"PASS {len(OPEN) + len(SHUT) + 13} checks")
    return 0


if __name__ == "__main__":
    sys.exit(main())
