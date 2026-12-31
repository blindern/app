# Blindern

App for residents of Blindern Studenterhjem: today's menu and events, reminders,
laundry booking, and a list of who lives here. Native for iPhone and Android.

```
api/      The API the apps use
server/   Test server with that API, made-up residents and the real menu
ios/      Swift and SwiftUI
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

## iPhone

Needs Xcode and `brew install xcodegen`.

```sh
cd ios
xcodegen
open Blindern.xcodeproj
```

Start the test server before you run the app or its UI tests in a simulator.

## Laundry rules

From [the house rules](https://foreningenbs.no/confluence/spaces/statutter/pages/61833907/55.+Instruks+for+vaskeriet),
implemented in `server/src/laundry.ts`:

- Open 06–24. One hour per machine, started within ten past.
- Up to five machines per person per hour, at most a week ahead.
- Those who booked have dryers the hour after.
- Machines not claimed by five past can be taken by others.
