# Putting Dockby on Google Play

Dockby will be published free, by threeminuteslab (registered with ACRA), through a Google Play
**organisation** account. Organisation accounts do not have to run the 12-testers-for-14-days test
that new personal accounts need.

Everything Google asks for is below: the steps in order, the text to paste, the answers to
Google's forms, and the pictures in [`images/`](images).

## Steps

1. **Get a D-U-N-S number for threeminuteslab.** It is free from Dun & Bradstreet and can take up to
   30 days. The business may already have one: Play Console's sign-up page has a link to look it up.
   The business name and address must match ACRA exactly.
2. **Open a Google Play Console account** at <https://play.google.com/console/signup>. Choose
   *Organisation*, pay US$25 once, and enter the D-U-N-S number.
   Google shows the business's legal name, address, developer email and phone number on the store
   page, so use a business email and phone you are happy to show publicly.
3. **Tell Claude the account is open and say "build".** Claude then gives the app its new name,
   `com.threeminuteslab.dockby`, and publishes a new release. A name can never change once the app is
   on Google Play, this one matches the business, and a new name goes straight into the new account:
   nothing has to be moved out of your limited-distribution account, where the old name
   `com.ry4nyeo.dockby` can stay. Your phone will see it as a different app, so uninstall the old
   Dockby once, install the new one and redo the setup.
   (If you would rather keep the old name: Google says changing plans means a new account and
   transferring the package name to it, and Google Play refuses the app until that is done. I could
   not check the exact buttons.)
4. **Create the app** in Play Console: *Create app*, name `Dockby`, language English (United
   States), *App*, *Free*, tick the two declarations.
5. **Stop at "App signing" and tell Claude.** The first time you upload, Google asks which key signs
   the app. Do not accept the key Google offers to create. Choose to use your own key (*Export and
   upload a key from Java keystore*), download the encryption key file it offers and give it to
   Claude, who will set up a one-off build step that makes the file Google asks for. This keeps the
   GitHub APK and the Google Play copy able to update each other.
6. **Try it on your phone first:** *Test and release > Internal testing*, create a release and
   upload `Google-Play-Dockby.aab` from the latest GitHub release (the one made in step 3 or later). Add yourself as a tester and
   install it from Google Play.
7. **Fill in the store listing and app content** with the text and answers below.
8. **Before sending for review, give Claude the contact email** to add to the privacy policy.
9. **Publish:** *Production*, create a release with the same bundle, choose countries, and send it for
   review. A first review can take a few days to a week, sometimes longer.

Later updates: every GitHub release carries a matching `Google-Play-Dockby.aab`. Upload the newest one
as a new production release. Its version number is always higher, as Google requires.

## Store listing

**App name** (30 characters at most)

```
Dockby
```

**Short description** (80 at most)

```
A big clock, your next events and the messages that need you, while you charge.
```

**Full description** (4000 at most)

```
Put your phone on a charger or stand and Dockby turns it into a clear bedside or desk clock.

When your phone is charging, standing on its side or upright, and locked, Dockby opens by itself and shows:
• A big digital or analog clock, with a second city if you like
• Your next three calendar events
• The messages and emails that need you, from the apps you choose
• A focus timer with short and long breaks

Tap a message to open it, or swipe it away to clear it. Lock touches so a bump does not open anything. Unplug the phone and Dockby gets out of the way.

Private by design
Dockby works entirely on your phone. It has no internet access, so it cannot send anything anywhere. No ads, no tracking, no accounts.

Easy to set up
A short setup list walks you through notification access (to show your messages) and appear on top (so Dockby can open by itself), plus calendar, battery and timer alarms if you want them. Each step says what it is for before it opens the Android setting.

Needs Android 12 or later.
```

**App icon:** [`images/icon-512.png`](images/icon-512.png)
**Feature graphic:** [`images/feature-graphic.png`](images/feature-graphic.png)
**Phone screenshots:** the files in [`images/screenshots`](images/screenshots), in their numbered order.
Tablet screenshots are optional; leave them out.

**Category:** Productivity
**Contact email:** the threeminuteslab email (shown publicly)
**Website:** <https://github.com/therepos/dockby>
**Privacy policy:** <https://github.com/therepos/dockby/blob/main/PRIVACY.md>

## App content answers

| Google asks | Answer |
| --- | --- |
| Privacy policy | <https://github.com/therepos/dockby/blob/main/PRIVACY.md> |
| App access | All functionality is available without any special access |
| Ads | No, my app does not contain ads |
| Content rating | Category: all other app types. Answer **No** to every question. Expected rating: Everyone / 3+ |
| Target audience | 18 and over. Does not appeal to children |
| Data safety | Does your app collect or share any of the required user data types? **No** |
| Advertising ID | No |
| Government app | No |
| Financial features | My app doesn't provide any financial features |
| Health | My app does not have any health features |
| News app | No |

**Why data safety is "No":** Google counts data as collected only when it leaves the phone. Dockby
reads notifications and the calendar only to show them on the screen, and it has no internet access.
The store page will then say "No data collected" and "No data shared with third parties", which
matches [`PRIVACY.md`](../PRIVACY.md).

**Permissions:** none of Dockby's permissions needs one of Google's permission forms. Exact alarms use
the permission the user switches on (setup step 5), not the one Google restricts. There is no
full-screen alert, background service or "see all apps" permission.

## Pictures

`make-images.py` makes the icon and feature graphic from the launcher artwork and the screenshots
from the Android 16 emulator walkthrough. When the charging screen changes, run it again on the
newest screenshots; the instructions are at the top of the script.
