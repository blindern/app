# Blindern Studenterhjem

App for residents of Blindern Studenterhjem: today's menu and events, reminders,
laundry booking, and a list of who lives here. Native for iPhone and Android.

```
api/      The API the apps use
server/   Test server with that API, made-up residents and the real menu.
          Also has the laundry bookings
ios/      Swift and SwiftUI
android/  Kotlin and Jetpack Compose
```

The API is in [intern](https://github.com/blindern/intern), except for laundry,
which is still a trial on the server here. Users log in with their foreningsbruker
in [SimpleSAMLphp](https://github.com/blindern/drift/tree/main/services/simplesamlphp),
and the API is open to those in the groups `beboer` and `admin`.

## Test server

Needs Node 26 and pnpm.

```sh
cd server
pnpm install
pnpm start
```

It listens on http://localhost:8787. The menu and events are the real ones,
the residents and bookings are made up and kept in memory. You log in by picking
one of the residents.

The server can run on another time than your computer, and the debug build of
the app follows it:

```sh
TEST_TIME=2027-01-06T17:06 pnpm start
curl -d '{"time": "2027-01-06T18:03"}' localhost:8787/test/clock
curl -d '{"time": null, "reset": true}' localhost:8787/test/clock
```

`reset` makes new laundry bookings around the time you set.

Access tokens don't expire here by themselves. This makes them all expire, so
that the app has to refresh:

```sh
curl -X POST localhost:8787/test/expire
```

The same server answers for laundry at foreningenbs.no, with `REAL_USERS=1`. It
then asks intern who the user is. The bookings are still made up, and pushing a
change in `server/` deploys it and makes new ones.

## iPhone

Needs Xcode and `brew install xcodegen`.

```sh
cd ios
xcodegen
open Blindern.xcodeproj
```

Start the test server before you run the app or its UI tests in a simulator.

### On your own iPhone

A free Apple ID is enough, but the app then stops working after seven days and
must be installed again.

1. Add your Apple ID in Xcode, under Settings, Accounts.
2. Connect the phone by cable while Xcode is open, and trust the computer. Then
   turn on Developer Mode on the phone, under Settings, Privacy & Security. It
   only shows up there after Xcode has seen the phone.
3. In Xcode, pick your team under Signing & Capabilities for both Blindern and
   Widgets, choose the phone at the top, and press Run.
4. The first time, trust yourself on the phone, under Settings, General, VPN &
   Device Management.

An app ID belongs to the first team that uses it. If Xcode says it isn't
available, change `APP_ID[sdk=iphoneos*]` in `project.yml` and run `xcodegen`.

`xcodegen` forgets the team, unless you set `DEVELOPMENT_TEAM` to its ID first.
The app on the phone uses foreningenbs.no, with the real login and residents.

## Android

Needs JDK 21 and the Android SDK, with `ANDROID_HOME` set. Android Studio brings
both.

```sh
cd android
adb reverse tcp:8787 tcp:8787
./gradlew installDebug
./gradlew testDebugUnitTest connectedDebugAndroidTest
```

`adb reverse` lets the emulator or phone reach the test server on your
computer. The last command runs the UI tests too, and they need Chrome to be
past its welcome screen.

### On your own Android phone

Open the [latest release](https://github.com/blindern/app/releases/latest) on the
phone, download the APK and open it. It uses foreningenbs.no, with the real login
and residents.

To make a new one:

```sh
./gradlew assembleDebug -Phosted
gh release create <name> app/build/outputs/apk/debug/app-debug.apk
```

It is signed with the debug key on your computer. A phone only updates the app
from the same key, so with another one you must remove the app first.

## Laundry rules

From [the house rules](https://foreningenbs.no/confluence/spaces/statutter/pages/61833907/55.+Instruks+for+vaskeriet),
implemented in `server/src/laundry.ts`:

- Open 06–24. One hour per machine, started within ten past.
- Up to five machines per person per hour, at most a week ahead.
- Those who booked have dryers the hour after.
- Machines not claimed by five past can be taken by others.
