# Agent instructions

Dockby is an Android app (`com.ry4nyeo.dockby`) that shows a clock, the next calendar events and the
notifications that need attention while the phone rests on a charger or stand, like iPhone StandBy.
The owner is non-technical and uses a Samsung S25 Ultra on Android 16. Releases are APKs on GitHub;
Google Play is planned (see Status).

## Working with the owner

- Discuss first and show a mock; change the app only when he says "build".
- Answer with the conclusion in plain words, one to three sentences. Explain only when asked.
- Say what was verified and what was not. Nothing here can be tested on his phone: name what he should try.
- Interface text is for non-technical users: short labels, no jargon, errors that say what to do.

## Layout

- `app/src/main/java/com/ry4nyeo/dockby/`
  - `DockListenerService.kt`: notification listener; gathers the facts and opens the screen (`evaluate()`).
  - `OpenRules.kt`: the decision itself as a pure function (`OpenRules.blocked`, unit-tested), and
    `ScreenOffWatch`.
  - `StandbyActivity.kt`: the charging screen (clock, events, cards, pomodoro, touch lock, rotate button).
  - `MainActivity.kt`: setup steps and options; `TestHook` (debug builds only) for the emulator tests.
  - `DockState.kt`: shared state, `DockLog` (logcat tag `Dockby`), `Prefs`.
  - `PomodoroEngine.kt` (pure state machine, unit-tested), `Pomodoro.kt` (storage, alarm, alert).
  - `TimeUtil.kt`: `OrientationClassifier`, `StillnessTracker`, formatting.
  - `AnalogClockView.kt`, `PomodoroRingView.kt`, `SwipeDismissTouchListener.kt`, pickers, `DemoData.kt`.
- `app/src/main/res/layout/` and `layout-land/`: `activity_standby.xml` includes `panel_time` and `panel_attention`.
- `ci/`: `emulator-test.sh` (walkthrough), `ui.py` (screen dump helper), `check-results.py` (pass/fail gate).
- `PRIVACY.md`: the privacy policy, linked from the setup screen.
- `store/`: Google Play. `GOOGLE-PLAY.md` (the owner's steps, listing text, form answers), `images/`
  (icon, feature graphic, screenshots) and `make-images.py`, which remakes them from the emulator screenshots.

## Build and release

- Kotlin, plain Views, no androidx or other libraries. minSdk 31, target and compile SDK 36.
- Cloud sessions cannot compile (Google's SDK hosts are unreachable): GitHub Actions builds and tests.
- Every push to `main` runs `build.yml`: build, unit tests, lint, then the emulator walkthrough on Android 14
  and Android 16. It publishes release `v1.0.<run number>` only when both walkthroughs print `PASS`, with
  `Dockby.apk` and `Google-Play-Dockby.aab` (the bundle Google Play takes), both signed with the Dockby key.
  So a push to `main` is a release: put `[skip ci]` in the commit message when the app itself does not change.
- Risky changes: push a branch and run `gh workflow run build.yml --ref <branch>`; a branch never publishes.
  Fast-forward `main` once both walkthroughs pass.
- Results land on the `build-output` branch: `emulator/` (Android 14) and `emulator36/` (Android 16), each with
  `verdict.txt`, `results.txt`, screenshots, screen dumps and `dockby_log.txt` (why the screen opened or not).
  Look at the screenshots, not only the verdict. The top level has the APK, `Google-Play-Dockby.aab`,
  `aab_signature.txt` and `aab_check.txt` (Google's bundletool check and the bundle's manifest).
- `ci-cleanup.yml` deletes branches already merged into `main`; `build-output` is kept.
- Signing key: repo secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` only. Never commit it, never print it.
  The workflow refuses to publish an APK signed with any other key.
- Cloud sessions cannot create releases, set secrets, change repo settings, delete branches or merge pull
  requests, and GraphQL `gh` commands are blocked: use `gh api repos/...` (REST) and leave the rest to CI or the owner.
- Release `v1.0.11` is broken; never point anyone to it.

## Rules

- No internet permission, no ads, no analytics, no third-party code: `PRIVACY.md` promises this. A change to
  permissions or to what the app reads updates `PRIVACY.md` in the same commit.
- Google Play rules already applied, keep them: exact alarms only through the user-granted
  `SCHEDULE_EXACT_ALARM` (setup step 5), never `USE_EXACT_ALARM`; no `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
  (step 4 opens the app's settings page); the notification-access button explains what is read before opening
  the Android setting.
- Opening by itself relies on the appear-on-top permission. Every reason it does not open is logged once as
  `open: not now, <reason>`; add a reason for each new condition in `OpenRules.blocked`, with a unit test.
  Reasons that pass by themselves carry a retry time: `evaluate()` runs again by timer while the phone is held
  awake, as the tilt sensor alone may not report in time.
- Never open while the screen is still switching off. The phone counts as "screen off" the moment the power
  button is pressed, but the screen-off broadcast comes up to a second later; opening in between made that
  broadcast look like the user switching Dockby off, and it stayed shut until the next unlock
  (`ScreenOffWatch`, emulator check `opened_while_screen_switching_off`).
- "Closed by the user" (`dismissed`) ends at every lock, whatever is on the display then; it once survived a
  lock made while the preview was showing. Only `suppressed` outlasts a lock.
- "Switched off with the power button" needs a screen that had been showing for 2 seconds (`settled()`), both
  in `onStop` and on the screen-off broadcast. A screen hidden or dark within moments of opening is closed
  without that mark (`lingerCheck`, `darkCheck`) and tried again.
- Never open during a call (`AudioManager.getMode`): the call screen shows over the lock screen and would be
  covered. If Dockby ever stays shut for no reason, check for an app that leaves a call mode set.
- Covered keeps it shut on a charger too: on a power bank in a pocket or bag the phone counts as charging.
  The owner's phone reads the proximity sensor correctly off the charger; a phone that reads it wrongly would
  not open at all, so look there first if another phone never opens.
- A charger back within 10 seconds of dropping out (wireless pads do this) is not a new plug-in: it does not
  clear `suppressed` or `dismissed`.
- Never open on a phone with a PIN, pattern or password before its lock screen is up: phones that lock a few
  seconds after the screen goes off would be woken unlocked, and this screen keeps them on.
- Never use `onUserLeaveHint`: it fires right after a launch from sleep and closes the screen.
- The screen-off broadcast can arrive after the screen has reopened. "Power button" versus "left for another
  app" is decided in `StandbyActivity.onStop` from `PowerManager.isInteractive`, not from the broadcast.
- Guard launches with `DockState.standbyVisible`, not `standbyAlive`: a screen left alive in the background
  once blocked every later launch.
- From Android 15 the system no longer keeps the window clear of the camera cut-out: the root view pads itself
  from the cut-out insets. Sizes come from `usableSizeDp()`, not `resources.displayMetrics`.
- Back gesture: `OnBackInvokedCallback` on Android 13 and later, `onBackPressed` on Android 12. Keep both.
- The pomodoro end is timed twice: the system alarm (late without step 5) and an in-app timer that is on time
  while the phone is awake. `Pomodoro.sync` alerts once however many of them fire.
- The layout shifts by up to 3 dp every minute against burn-in, so position checks need that tolerance.
- Every text uses the phone's own font (`sans-serif-medium`): the owner found a separate clock font looked odd
  next to the second clock. Space Grotesk in `store/fonts/` is only for the store banner's title.
- The sample content (`DemoData.kt`) uses generic app names (Messages, Mail): it becomes the Google Play
  screenshots, where other companies' app names are not allowed.

## Tests

- Every behaviour change gets a line in `ci/emulator-test.sh` (`result "<name>: ..."`) and a check in
  `ci/check-results.py`; pure logic gets a unit test.
- Drive the app with `am start ... --es dockby_test "<tokens>"` (tokens are listed in `TestHook`).
- Count only Dockby's own crashes: the Android 16 emulator's system UI crashes on its low-battery warning.
- The emulated phone has a 128 px camera cut-out at the top; the emulator's cut-out overlays do not change it.
- Tap dialog buttons with `tap_exact`: `tap_on` matches the first text that contains the words.

## Installing outside Google Play (Singapore)

- The phone must be authorised in the owner's Android Developer Console account (free tier, 20 devices).
- Play Protect blocks the install because the app reads notifications: pause "Scan apps with Play Protect",
  install, switch it back on. Samsung Auto Blocker must be off while installing.

## Status

- Latest release: `v1.0.30` (stays shut during a call, while covered on a charger and after a charger drop-out; 'closed by the user' ends at every lock). The owner has yet to confirm on his phone that it now opens after every lock, and that it still opens on his charger with the proximity rule. Earlier: `v1.0.27` stopped opening while the screen switches off; `v1.0.25` put the clock in the phone's own font; `v1.0.23` added lying flat without a charger; `v1.0.20` was the first with `Google-Play-Dockby.aab`; `v1.0.18` was the first targeting Android 16).
- Lying flat opens without a charger too when both options are on (the owner asked for it).
- By design, not faults: after the power button switches Dockby off it stays shut until the next unlock; off
  the charger it closes after the chosen minutes and then also waits for an unlock; off the charger it only
  watches for 20 seconds after a lock; a stand flatter than about 30 degrees does not count as standing.
- Known limit: on a charger the phone is kept awake to watch the tilt sensor for 10 minutes after the screen
  goes off. After that, standing it up without touching the screen may not open Dockby until the next lock;
  the same goes for a phone set to lock itself 10 minutes or more after its screen goes off.
- Checked only in the emulator, not yet on the owner's phone: lying flat with the
  rotate button, the pomodoro chime and vibration, work-profile notifications, and Samsung's pages for setup
  steps 4 and 5.
- Decided by the owner: the analog hands stay drawn over the date and second-city windows. With the windows on
  top the hands nearly vanish at times like 9:15.
- Google Play: publishing free as threeminuteslab (registered with ACRA) through a US$25 organisation account,
  which needs a D-U-N-S number and avoids the 12-tester rule. The app side is ready (`store/`). Waiting on the
  owner: the D-U-N-S number and the Play Console account. When the account exists and he says "build", rename
  the package to `com.threeminuteslab.dockby` (recommended and explained to him: the name is permanent on Play,
  matches the business, and a new name needs no transfer out of the limited-distribution account; he then
  uninstalls the old app once). Do not rename earlier: until a Google developer account holds the new name his
  phone will not install it. The rename touches `applicationId`, `namespace` and the source folders, `PKG` in
  `ci/emulator-test.sh`, the listener component name there, and the docs. Still to do when he reaches them: Play App Signing with the existing Dockby key
  (a one-off workflow runs Google's PEPK tool on the keystore with the encryption key file Play Console gives, so
  the Play copy and the GitHub APK update each other; never let Google generate the key), and a contact email in
  `PRIVACY.md` before review. Tips or donations inside the app must go through Play billing; a link outside the
  app is allowed.
