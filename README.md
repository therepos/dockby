# Dockby

A landscape charging screen for Android: a large clock on the left and the messages and emails that need attention stacked on the right. It opens by itself when the phone is charging, in landscape and locked.

## Install

1. Get the signed `Dockby.apk` onto the phone.
2. On a Samsung phone, turn off Auto Blocker (Settings > Security and privacy) while installing.
3. Open Dockby and work through the setup list: notification access, appear on top, and optionally calendar and battery.

If the notification access switch is greyed out, go to Settings > Apps > Dockby, tap the three dots at the top right and choose "Allow restricted settings".

## Build

Every push to `main` builds a release APK with GitHub Actions and puts it, with the build log, on the `build-output` branch. If the repo secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` exist the APK is signed in the workflow; otherwise it is unsigned and must be signed with the Dockby key before installing.
