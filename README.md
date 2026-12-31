# Blindern

App for residents of Blindern Studenterhjem: today's menu and events, reminders,
laundry booking, and a list of who lives here. Native for iPhone and Android.

```
api/      The API the apps use
server/   Test server with that API, made-up residents and the real menu
ios/      Swift and SwiftUI
android/  Kotlin and Jetpack Compose
```

The API will be implemented in [intern](https://github.com/blindern/intern).
Until then the apps only work against the test server.

## Test server

Needs Node 26 and pnpm.

```sh
cd server
pnpm install
pnpm start
```

It listens on http://localhost:8787. The menu and events are the real ones,
the residents and bookings are made up and kept in memory.

The server can run on another time than your computer, and the debug build of
the app follows it:

```sh
TEST_TIME=2027-01-06T17:06 pnpm start
curl -d '{"time": "2027-01-06T18:03"}' localhost:8787/test/clock
curl -d '{"time": null, "reset": true}' localhost:8787/test/clock
```

`reset` makes new laundry bookings around the time you set.

The same server runs at https://foreningenbs.no/app-test/ on the real time, so
that phones can reach it. Pushing a change in `server/` deploys it, which logs
everyone out and makes new bookings.

## iPhone

Needs Xcode and `brew install xcodegen`.

```sh
cd ios
xcodegen
open Blindern.xcodeproj
```

Start the test server before you run the app or its UI tests in a simulator.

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

## Laundry rules

From [the house rules](https://foreningenbs.no/confluence/spaces/statutter/pages/61833907/55.+Instruks+for+vaskeriet),
implemented in `server/src/laundry.ts`:

- Open 06–24. One hour per machine, started within ten past.
- Up to five machines per person per hour, at most a week ahead.
- Those who booked have dryers the hour after.
- Machines not claimed by five past can be taken by others.
