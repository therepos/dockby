# Dockby

A charging screen for Android: a large clock, your next calendar events and the messages and emails that need attention. It opens by itself when the phone is locked and resting on a charger or stand, sideways or upright, and optionally lying flat or without a charger.

## Install

1. Download `Dockby.apk` from the latest release. (`Google-Play-Dockby.aab` is for uploading to Google Play; a phone cannot install it.)
2. On a Samsung phone, turn off Auto Blocker (Settings > Security and privacy) while installing.
3. Open Dockby and work through the setup list: notification access, appear on top, and optionally calendar, battery and exact timer alerts.

If the notification access switch is greyed out, go to Settings > Apps > Dockby, tap the three dots at the top right and choose "Allow restricted settings".

## Build

Every push to `main` builds the app with GitHub Actions, runs the unit tests and lint, and walks through every screen in an emulator. The results, screenshots and the APK go to the `build-output` branch.

If the repo secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` exist, the APK is signed in the workflow and published as a GitHub release named after the version (1.0.<run number>), together with the app bundle for Google Play, signed with the same key. Without them the APK is unsigned and must be signed with the Dockby key before installing.

## Google Play

The steps for publishing on Google Play, the store text, the answers to Google's forms and the store pictures are in [store/GOOGLE-PLAY.md](store/GOOGLE-PLAY.md).

## Privacy

Dockby works entirely on the phone and has no internet access. See [PRIVACY.md](PRIVACY.md).
